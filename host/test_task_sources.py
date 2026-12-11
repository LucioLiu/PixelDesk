import json
import socket
import sqlite3
import subprocess
import sys
import tempfile
import threading
import unittest
from contextlib import closing
from pathlib import Path

from quota_sources import QuotaSources
from status import Server
from task_sources import TaskSource, read_snapshot


def task(task_id, status, **fields):
    return dict(id=task_id, agent="My Agent", title=task_id, status=status, **fields)


class TaskSourcesTest(unittest.TestCase):
    def setUp(self):
        directory = tempfile.TemporaryDirectory()
        self.addCleanup(directory.cleanup)
        self.directory = Path(directory.name)
        self.snapshot = self.directory / "tasks.json"
        self.database = self.directory / "t3.sqlite"

    def write_snapshot(self, *tasks):
        self.snapshot.write_text(json.dumps({"tasks": tasks}), encoding="utf-8")

    def test_socket_serves_snapshot_without_t3_and_keeps_legacy_fields(self):
        source = TaskSource({"task_snapshot_path": str(self.snapshot), "t3_database_path": str(self.database)})
        self.write_snapshot(
            task("running", "running"),
            task("waiting", "waiting", web_url="https://agent.example/task/2"),
            task("older", "completed", completed_at="2026-01-01T10:00:00+02:00"),
            task("newer", "failed", completed_at="2026-01-01T09:00:00Z"),
        )
        with Server(("127.0.0.1", 0), b"test-key", source, QuotaSources([])) as server:
            worker = threading.Thread(target=server.serve_forever, kwargs={"poll_interval": 0.01})
            worker.start()

            def request(key=b"test-key"):
                with socket.create_connection(server.server_address, timeout=2) as conn:
                    conn.sendall(key + b"\n")
                    with conn.makefile("rb") as handle:
                        return handle.readline()

            try:
                self.assertEqual(request(b"wrong-key"), b"")
                payload = json.loads(request())
                self.assertEqual(payload["state"], "wait")
                self.assertEqual(payload["live"], [["waiting", 1], ["running", 0]])
                self.assertEqual(payload["recent"], [
                    ["newer", "failed", "2026-01-01T09:00:00.000000Z", "newer"],
                    ["older", "completed", "2026-01-01T08:00:00.000000Z", "older"],
                ])
                self.assertEqual(payload["quotas"], [])
                self.assertEqual([row["id"] for row in payload["tasks"]], ["waiting", "running", "newer", "older"])
                self.assertEqual(payload["tasks"][0], task("waiting", "waiting", web_url="https://agent.example/task/2"))

                self.snapshot.write_text("{", encoding="utf-8")
                self.assertEqual(json.loads(request()), {"error": "task_source_unavailable"})
                self.assertEqual(request(b"wrong-key"), b"")
                self.write_snapshot()
                self.assertEqual(json.loads(request()), dict(state="idle", live=[], recent=[], quotas=[], tasks=[], unread=[]))
            finally:
                server.shutdown()
                worker.join()
        self.assertFalse(self.database.exists())

    def test_snapshot_rejects_invalid_rows(self):
        for rows in (
            [task("one", "failed")],
            [task("one", "pending")],
            [task("one", "running"), task("one", "waiting")],
            [task("one", "running", web_url="file:///etc/passwd")],
            [task("one", "running", web_url="https://user@agent.example")],
        ):
            with self.subTest(rows=rows):
                self.write_snapshot(*rows)
                with self.assertRaises(ValueError):
                    read_snapshot(self.snapshot)

    def test_existing_t3_config_keeps_legacy_fields(self):
        with closing(sqlite3.connect(self.database)) as conn:
            conn.executescript("""
                CREATE TABLE orchestration_v2_projection_threads
                    (thread_id, title, archived_at, deleted_at, payload_json);
                CREATE TABLE orchestration_v2_projection_provider_turns
                    (thread_id, provider_turn_id, status, started_at, completed_at);
                CREATE TABLE orchestration_v2_projection_runtime_requests
                    (thread_id, provider_turn_id, status);
                INSERT INTO orchestration_v2_projection_threads VALUES
                    ('active', '等待答复', NULL, NULL, '{}'),
                    ('finished', '已完成', NULL, NULL, '{}'),
                    ('thread:delegated-task:child', '委派任务', NULL, NULL, '{}');
                INSERT INTO orchestration_v2_projection_provider_turns VALUES
                    ('active', 'p1', 'running', '2026-01-01T09:00:00Z', NULL),
                    ('finished', 'p2', 'completed', NULL, '2026-01-01T08:00:00Z'),
                    ('thread:delegated-task:child', 'p3', 'failed', NULL, '2026-01-01T09:00:00Z');
                INSERT INTO orchestration_v2_projection_runtime_requests VALUES ('active', NULL, 'pending');
            """)
        self.database.with_name("environment-id").write_text("test-t3-environment\n")
        payload = TaskSource({"t3_database_path": str(self.database)}).snapshot()
        self.assertEqual(payload["environmentId"], "test-t3-environment")
        self.assertEqual(payload["state"], "wait")
        self.assertEqual(payload["live"], [("等待答复", 1)])
        self.assertEqual(payload["recent"], [("finished", "completed", "2026-01-01T08:00:00Z", "已完成")])
        self.assertEqual(payload["tasks"], [
            dict(id="active", agent="T3", title="等待答复", status="waiting"),
            dict(id="finished", agent="T3", title="已完成", status="completed",
                 completed_at="2026-01-01T08:00:00.000000Z"),
        ])

    def test_non_t3_example_reports_real_exit_codes(self):
        script = Path(__file__).resolve().parents[1] / "examples" / "publish_task.py"
        for exit_code, status in ((0, "completed"), (3, "failed")):
            result = subprocess.run([
                sys.executable, str(script), "--id", "test", "--agent", "CLI", "--title", "Run command",
                str(self.snapshot), "--", sys.executable, "-c", f"raise SystemExit({exit_code})",
            ], check=False)
            self.assertEqual(result.returncode, exit_code)
            self.assertEqual(read_snapshot(self.snapshot)["tasks"][0]["status"], status)
