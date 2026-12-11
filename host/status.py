import hmac
import json
import os
import selectors
import socketserver
import sqlite3
import sys
from contextlib import ExitStack
from pathlib import Path
from time import monotonic, sleep

from quota_sources import QuotaSources, read_json
from task_sources import TaskSource


class Handler(socketserver.StreamRequestHandler):
    def handle(self):
        self.request.settimeout(2)
        try:
            if not hmac.compare_digest(self.rfile.readline(100).strip(), self.server.key):
                return
            try:
                payload = self.server.task_source.snapshot()
            except (OSError, sqlite3.Error, ValueError, OverflowError, RecursionError):
                # Only paired clients should learn that the host is up and its task source is down.
                payload = {"error": "task_source_unavailable"}
            if "error" not in payload:
                payload["quotas"] = self.server.quota_sources.snapshot()
            self.wfile.write((json.dumps(payload) + "\n").encode("utf-8"))
        except (OSError, sqlite3.Error, ValueError, OverflowError, RecursionError):
            return


class Server(socketserver.ThreadingTCPServer):
    allow_reuse_address = True
    daemon_threads = True
    timeout = 0

    def __init__(self, address, key, task_source, quota_sources):
        self.key = key
        self.task_source = task_source
        self.quota_sources = quota_sources
        super().__init__(address, Handler)


def serve(addresses, port, key, task_source, quotas):
    pending = dict.fromkeys(addresses)
    errors = {}
    probe_at = 0
    with ExitStack() as stack:
        selector = stack.enter_context(selectors.DefaultSelector())
        while True:
            if pending and monotonic() >= probe_at:
                for address in list(pending):
                    try:
                        server = Server((address, port), key, task_source, quotas)
                    except OSError as error:
                        if address not in errors or errors[address] != error.errno:
                            print(f"Cannot listen on {address}:{port}: {error}; retrying", file=sys.stderr, flush=True)
                            errors[address] = error.errno
                        continue
                    stack.enter_context(server)
                    selector.register(server, selectors.EVENT_READ, server)
                    del pending[address]
                probe_at = monotonic() + 5
            timeout = max(0, probe_at - monotonic()) if pending else None
            if not selector.get_map():
                sleep(timeout)
                continue
            for event, _ in selector.select(timeout):
                event.data.handle_request()


def main(addresses):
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
    source = TaskSource(config)
    quota_sources.start()
    serve(addresses, int(config.get("port", 13774)), key, source, quota_sources)


if __name__ == "__main__":
    if len(sys.argv) < 2:
        sys.exit("Usage: status.py ADDRESS [ADDRESS ...]")
    main(sys.argv[1:])
