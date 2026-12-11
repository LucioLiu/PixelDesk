"""Print a private first-device link for a configured PixelDesk status service."""
import argparse
import json
from pathlib import Path
from urllib.parse import quote, urlencode

parser = argparse.ArgumentParser(description=__doc__)
parser.add_argument("host", help="Address reachable from the phone over Wi-Fi or Tailscale")
parser.add_argument("config", type=Path)
parser.add_argument("--also-host", action="append", default=[], help="Another address of the same status service")
args = parser.parse_args()
config = json.loads(args.config.read_text())
key = Path(config.get("device_key_path", Path(__file__).with_name("device.key"))).expanduser().read_text().strip()
query = [("host", args.host), ("port", config.get("port", 13774))]
query.extend(("alsoHost", address) for address in args.also_host)
print("pixeldesk://pair?" + urlencode(query) + "#" + quote(key, safe=""))
