import hmac
import json
import os
import socketserver
import sqlite3
import sys
from pathlib import Path

from quota_sources import QuotaSources, read_json
from task_sources import TaskSource


class Handler(socketserver.StreamRequestHandler):
    def handle(self):
        self.request.settimeout(2)
        try:
            if not hmac.compare_digest(self.rfile.readline(100).strip(), self.server.key):
                return
            payload = self.server.task_source.snapshot()
            payload["quotas"] = self.server.quota_sources.snapshot()
            self.wfile.write((json.dumps(payload) + "\n").encode("utf-8"))
        except (OSError, sqlite3.Error, ValueError, OverflowError, RecursionError):
            return


class Server(socketserver.ThreadingTCPServer):
    allow_reuse_address = True
    daemon_threads = True

    def __init__(self, address, key, task_source, quota_sources):
        self.key = key
        self.task_source = task_source
        self.quota_sources = quota_sources
        super().__init__(address, Handler)


def main(bind_address):
    root = Path(__file__).resolve().parent
    config_path = os.environ.get("MI9_STATUS_CONFIG", root / "status.config.json")
    try:
        config = read_json(config_path)
    except FileNotFoundError:
        if "MI9_STATUS_CONFIG" in os.environ:
            raise
        config = {}

    key = Path(config.get("device_key_path", root / "device.key")).expanduser().read_bytes().strip()
    quota_sources = QuotaSources(config.get("quota_sources", []))
    with Server((bind_address, int(config.get("port", 13774))), key, TaskSource(config), quota_sources) as server:
        quota_sources.start()
        server.serve_forever()


if __name__ == "__main__":
    main(sys.argv[1])
