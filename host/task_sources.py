"""Read task sources and build the PixelDesk status payload."""
import json
import sqlite3
from contextlib import closing
from datetime import datetime, timezone
from pathlib import Path
from urllib.parse import urlsplit

from quota_sources import timestamp

ROW_LIMIT = 16
SNAPSHOT_LIMIT = 256 * 1024
ACTIVE_STATES = ("waiting", "running")
FINISHED_STATES = ("completed", "failed")

T3_COUNTS = """
WITH active AS (
 SELECT p.thread_id, p.provider_turn_id, p.status, p.completed_at
 FROM orchestration_v2_projection_provider_turns p
 JOIN orchestration_v2_projection_threads t ON p.thread_id=t.thread_id
 WHERE t.archived_at IS NULL AND t.deleted_at IS NULL
)
SELECT
 (SELECT count(*) FROM orchestration_v2_projection_runtime_requests r
  JOIN active a ON a.provider_turn_id=r.provider_turn_id
  WHERE r.status='pending' AND a.status='running'),
 count(*) FILTER (WHERE status='running'),
 count(*) FILTER (WHERE status='completed' AND julianday(completed_at)>julianday('now','-1 minute'))
FROM active
"""
T3_EVENTS = """
WITH ranked AS (SELECT t.thread_id, p.status, p.completed_at, substr(t.title,1,100) AS title, row_number() OVER (PARTITION BY t.thread_id ORDER BY p.completed_at DESC,p.provider_turn_id DESC) AS rank
FROM orchestration_v2_projection_provider_turns p
JOIN orchestration_v2_projection_threads t USING(thread_id)
WHERE t.deleted_at IS NULL AND t.archived_at IS NULL
 AND p.status IN ('completed','failed') AND p.completed_at IS NOT NULL
 AND coalesce(json_extract(t.payload_json,'$.lineage.relationshipToParent'),'') != 'subagent'
 AND t.thread_id NOT LIKE 'thread:delegated-task:%'
) SELECT thread_id,status,completed_at,title FROM ranked WHERE rank=1 ORDER BY completed_at DESC LIMIT 16
"""
T3_LIVE = """
SELECT substr(t.title,1,100), EXISTS(
  SELECT 1 FROM orchestration_v2_projection_runtime_requests r
  WHERE r.status='pending' AND r.thread_id=p.thread_id
    AND (r.provider_turn_id=p.provider_turn_id OR r.provider_turn_id IS NULL)
), t.thread_id
FROM orchestration_v2_projection_provider_turns p
JOIN orchestration_v2_projection_threads t USING(thread_id)
WHERE p.status='running' AND t.deleted_at IS NULL AND t.archived_at IS NULL
ORDER BY 2 DESC,p.started_at DESC LIMIT 16
"""


# T3 bases its sidebar dot on the latest run and the synchronized thread visit.
T3_UNREAD = """
SELECT t.thread_id, r.status, r.completed_at, substr(t.title,1,100)
FROM orchestration_v2_projection_threads t
JOIN orchestration_v2_projection_runs r ON r.run_id=(
 SELECT latest.run_id FROM orchestration_v2_projection_runs latest
 WHERE latest.thread_id=t.thread_id ORDER BY latest.ordinal DESC LIMIT 1)
WHERE t.archived_at IS NULL AND t.deleted_at IS NULL
 AND coalesce(json_extract(t.payload_json,'$.lineage.relationshipToParent'),'') != 'subagent'
 AND t.thread_id NOT LIKE 'thread:delegated-task:%'
 AND json_extract(t.payload_json,'$.settledAt') IS NULL
 AND r.status IN ('completed','failed')
 AND (julianday(r.completed_at)>julianday(json_extract(t.payload_json,'$.lastVisitedAt'))
 OR (r.status='failed' AND json_extract(t.payload_json,'$.lastVisitedAt') IS NULL))
ORDER BY r.completed_at DESC
"""


def read_t3(path):
    with closing(sqlite3.connect(path.as_uri() + "?mode=ro", uri=True, timeout=1)) as conn:
        conn.execute("BEGIN")
        waiting, running, done = conn.execute(T3_COUNTS).fetchone()
        active = conn.execute(T3_LIVE).fetchall()
        recent = conn.execute(T3_EVENTS).fetchall()
        supports_visits = conn.execute("SELECT 1 FROM sqlite_master WHERE name='orchestration_v2_projection_runs'").fetchone()
        unread = conn.execute(T3_UNREAD).fetchall() if supports_visits else []
    live = [(title, pending) for title, pending, _ in active]
    state = "wait" if waiting or any(pending for _, pending in live) else (
        "busy" if running else "done" if done else "idle"
    )
    tasks = {}
    for title, pending, task_id in active:
        tasks.setdefault(task_id, dict(id=task_id, agent="T3", title=title or "",
                                       status="waiting" if pending else "running"))
    for task_id, status, completed_at, title in recent:
        if task_id in tasks:
            continue
        task = dict(id=task_id, agent="T3", title=title or "", status=status)
        try:
            task["completed_at"] = completion_time(completed_at)
        except (ValueError, OverflowError, OSError):
            pass
        tasks[task_id] = task
    return dict(state=state, live=live, recent=recent, tasks=list(tasks.values()), unread=unread)


def completion_time(value):
    if not isinstance(value, str) and type(value) not in (int, float):
        raise ValueError("Invalid task completed_at")
    return timestamp(value).isoformat(timespec="microseconds").replace("+00:00", "Z")


def required_text(row, field, limit):
    value = row.get(field)
    if not isinstance(value, str) or not value.strip() or not value.isprintable() or len(value) > limit:
        raise ValueError(f"Invalid task {field}")
    return value


def web_url(value):
    if not isinstance(value, str) or len(value) > 2048 or not value.isprintable() or any(
        ch.isspace() or ch == "\\" for ch in value
    ):
        raise ValueError("Invalid task web_url")
    parsed = urlsplit(value)
    if parsed.scheme not in ("https", "http") or not parsed.hostname or parsed.username is not None:
        raise ValueError("Task web_url must be an HTTP(S) URL without credentials")
    if parsed.port == 0:
        raise ValueError("Invalid task web_url port")
    return value


def snapshot_task(row):
    if not isinstance(row, dict):
        raise ValueError("Each task must be an object")
    task = dict(
        id=required_text(row, "id", 200),
        agent=required_text(row, "agent", 80),
        title=required_text(row, "title", 100),
        status=required_text(row, "status", 20),
    )
    status = task["status"]
    if status in FINISHED_STATES:
        task["completed_at"] = completion_time(row.get("completed_at"))
    elif status not in ACTIVE_STATES:
        raise ValueError("Unknown task status")
    if "unread" in row:
        if type(row["unread"]) is not bool:
            raise ValueError("Task unread must be boolean")
        task["unread"] = row["unread"]
    if row.get("web_url") is not None:
        task["web_url"] = web_url(row["web_url"])
    return task


def read_snapshot(path):
    with path.open("rb") as handle:
        raw = handle.read(SNAPSHOT_LIMIT + 1)
    if len(raw) > SNAPSHOT_LIMIT:
        raise ValueError("Task snapshot exceeds 256 KiB")
    snapshot = json.loads(raw.decode("utf-8"))
    if not isinstance(snapshot, dict) or not isinstance(snapshot.get("tasks"), list):
        raise ValueError("Task snapshot must contain a tasks array")
    tasks = [snapshot_task(row) for row in snapshot["tasks"]]
    if len({task["id"] for task in tasks}) != len(tasks):
        raise ValueError("Task IDs must be unique within a snapshot")

    waiting = [task for task in tasks if task["status"] == "waiting"]
    running = [task for task in tasks if task["status"] == "running"]
    finished = sorted(
        (task for task in tasks if task["status"] in FINISHED_STATES),
        key=lambda task: task["completed_at"],
        reverse=True,
    )[:ROW_LIMIT]
    active = (waiting + running)[:ROW_LIMIT]
    now = datetime.now(timezone.utc)
    done = any(
        task["status"] == "completed"
        and 0 <= (now - timestamp(task["completed_at"])).total_seconds() < 60
        for task in finished
    )
    state = "wait" if waiting else "busy" if running else "done" if done else "idle"
    return dict(
        state=state,
        live=[[task["title"], int(task["status"] == "waiting")] for task in active],
        recent=[[task["id"], task["status"], task["completed_at"], task["title"]] for task in finished],
        tasks=active + finished,
        unread=[[t["id"], t["status"], t.get("completed_at", ""), t["title"]]
                for t in tasks if t.get("unread")],
    )


class TaskSource:
    def __init__(self, config):
        snapshot = config.get("task_snapshot_path")
        if snapshot is not None:
            self.path = Path(snapshot).expanduser()
            self.read = read_snapshot
        else:
            self.path = Path(config.get("t3_database_path", "~/.t3/userdata/statev2.sqlite")).expanduser().resolve()
            self.read = read_t3

    def snapshot(self):
        payload = self.read(self.path)
        if self.read is read_t3:
            try:
                identity = self.path.with_name("environment-id").read_text().strip()
            except (OSError, UnicodeError):
                return payload
            if identity:
                payload["environmentId"] = identity
        return payload
