"""Run one local command and publish its lifecycle for PixelDesk."""
import argparse
import json
import subprocess
import sys
from datetime import datetime, timezone
from pathlib import Path
from tempfile import NamedTemporaryFile


def publish(path, task):
    # Write beside the destination so replacement is atomic.
    handle = NamedTemporaryFile(
        mode="w", encoding="utf-8", dir=path.parent, prefix=f".{path.name}.", delete=False
    )
    temporary = Path(handle.name)
    try:
        with handle:
            json.dump({"tasks": [task]}, handle, ensure_ascii=False)
        temporary.replace(path)
    finally:
        temporary.unlink(missing_ok=True)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--id", required=True)
    parser.add_argument("--agent", required=True)
    parser.add_argument("--title", required=True)
    parser.add_argument("--web-url")
    parser.add_argument("snapshot", type=Path)
    parser.add_argument("command", nargs=argparse.REMAINDER)
    args = parser.parse_args()
    command = args.command
    if not command:
        parser.error("Provide the command to run after the snapshot path")

    task = dict(id=args.id, agent=args.agent, title=args.title, status="running")
    if args.web_url:
        task["web_url"] = args.web_url
    path = args.snapshot.expanduser()
    publish(path, task)
    try:
        result = subprocess.run(command, check=False).returncode
    except OSError as error:
        print(error, file=sys.stderr)
        result = 127
    except KeyboardInterrupt:
        result = 130
    task["status"] = "completed" if result == 0 else "failed"
    task["completed_at"] = datetime.now(timezone.utc).isoformat()
    publish(path, task)
    return result if result >= 0 else 128 - result


if __name__ == "__main__":
    raise SystemExit(main())
