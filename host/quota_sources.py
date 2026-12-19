"""Read quota snapshots and expose only display fields to the device."""
import json
import os
import re
import subprocess
import threading
import time
from datetime import datetime, timezone
from decimal import Decimal
from pathlib import Path
from urllib.request import HTTPRedirectHandler, Request, build_opener


def read_json(path):
    return json.loads(Path(path).expanduser().read_text(encoding="utf-8"))


def timestamp(value):
    if type(value) in (int, float):
        return datetime.fromtimestamp(value, timezone.utc)
    date = datetime.fromisoformat(value.replace("Z", "+00:00"))
    if date.tzinfo is None:
        raise ValueError("Observation time must include a time zone")
    return date.astimezone(timezone.utc)


def remaining_windows(windows, label_key, percent_key):
    result = []
    for window in windows:
        label = window.get(label_key)
        used = window.get(percent_key)
        if window.get("usage_known") is False:
            continue
        if isinstance(label, str) and label and type(used) in (int, float) and 0 <= used <= 100:
            row = [label, round(100 - used)]
            reset = window.get("resetsAt") or window.get("reset")
            if reset:
                try:
                    row.append(timestamp(reset).isoformat())
                except (ValueError, TypeError, AttributeError, OverflowError, OSError):
                    pass
            result.append(row)
    return result


def money(value, currency):
    if not re.fullmatch(r"\d{1,12}(?:\.\d{1,2})?", str(value), flags=re.ASCII):
        raise ValueError("Invalid balance amount")
    return f"{currency} {Decimal(str(value)):.2f}"


class NoRedirect(HTTPRedirectHandler):
    def redirect_request(self, *args, **kwargs):
        return None


def deepseek_balance(config):
    if "credential_env" in config:
        secret = os.environ[config["credential_env"]]
    else:
        secret = read_json(config["credential_path"])
        for field in config["credential_fields"]:
            secret = secret[field]
    if not isinstance(secret, str) or not re.fullmatch(r"[A-Za-z0-9_-]+", secret):
        raise ValueError("Invalid credential")
    request = Request(
        "https://api.deepseek.com/user/balance",
        headers={"Authorization": "Bearer " + secret},
    )
    with build_opener(NoRedirect).open(request, timeout=5) as response:
        data = json.loads(response.read(65536))
    balances = [
        money(row["total_balance"], row["currency"])
        for row in data["balance_infos"]
        if row["currency"] in ("CNY", "USD")
    ]
    if not balances:
        raise ValueError("No supported balance currency")
    return datetime.now(timezone.utc), [], " / ".join(balances), False


def command_quota(config):
    command = config["command"]
    if not isinstance(command, list) or not command or not all(
        isinstance(arg, str) and "\x00" not in arg for arg in command
    ) or not command[0].strip():
        raise ValueError("Command must be a nonempty argument array")
    output = subprocess.check_output(
        [os.path.expanduser(arg) for arg in command],
        stdin=subprocess.DEVNULL, stderr=subprocess.DEVNULL, timeout=6,
    )
    if len(output) > 65536:
        raise ValueError("Quota snapshot exceeds 64 KiB")
    data = json.loads(output.decode("utf-8"))
    if not isinstance(data, dict) or ("windows" in data) == ("balance" in data):
        raise ValueError("Expected a quota snapshot with either windows or a balance")

    observed = timestamp(data["observed_at"])
    if (observed - datetime.now(timezone.utc)).total_seconds() > 300:
        raise ValueError("Observation time is in the future")
    stale = data.get("stale", False)
    if type(stale) is not bool:
        raise ValueError("Invalid stale flag")

    if "windows" in data:
        windows = data["windows"]
        if not isinstance(windows, list) or not 1 <= len(windows) <= 16:
            raise ValueError("Expected 1 to 16 quota windows")
        rows = []
        for window in windows:
            label = window["label"]
            percent = window["remaining_percent"]
            if not isinstance(label, str) or not label.strip() or len(label) > 40 or not label.isprintable():
                raise ValueError("Invalid quota window label")
            if type(percent) not in (int, float) or not 0 <= percent <= 100:
                raise ValueError("Invalid remaining percentage")
            row = [label.strip(), round(percent)]
            if "resets_at" in window:
                row.append(timestamp(window["resets_at"]).isoformat())
            rows.append(row)
        return observed, rows, "", stale

    balance = data["balance"]
    currency = balance["currency"]
    if currency not in ("CNY", "USD"):
        raise ValueError("Unsupported balance currency")
    display = money(balance["amount"], currency)
    metadata = {}
    if "expires_at" in balance:
        metadata["expiresAt"] = timestamp(balance["expires_at"]).isoformat()
    return observed, [], display, stale, metadata


def usage_problem(limits):
    # Never forward upstream messages (which may include private identifiers).
    issue = limits.get("unavailable") or {}
    message = issue.get("message") or ""
    if limits.get("needsUsageAccess"):
        return "usage_access"
    if message.startswith("Update Antigravity to "):
        return "update_antigravity"
    if message.startswith("Sign in with Google"):
        return "google_login"
    if issue.get("reason") == "probeFailed":
        return "retry_provider"
    return None


def read_source(config):
    kind = config["kind"]
    if kind == "antigravity_auto":
        # Only combine sources explicitly configured for the same account.
        sources = [dict(config, kind="t3", path=config["t3_path"]),
                   dict(config, kind="tokei_antigravity")]
        values = [safe_read(src) for src in sources]
        valid = [v for v in values if v and v[1] and v[0] <= datetime.now(timezone.utc)]
        if valid:
            best = max(valid, key=lambda v: (not v[3], v[0]))
            if best is values[0]:
                labels = {"Gemini Models · Weekly": "Gemini 周", "Gemini Models · 5-hour": "Gemini 5h",
                          "Claude and GPT models · Weekly": "Claude/GPT 周", "Claude and GPT models · 5-hour": "Claude/GPT 5h"}
                for row in best[1]:
                    row[0] = labels.get(row[0], row[0])
            return best
        if values[0] and not values[0][1]:
            return values[0]
        return None
    if kind == "deepseek_balance":
        return deepseek_balance(config)
    if kind == "external_command":
        return command_quota(config)
    if "command" in config:
        command = [os.path.expanduser(arg) for arg in config["command"]]
        data = json.loads(subprocess.check_output(command, stderr=subprocess.DEVNULL, timeout=6))
    else:
        data = read_json(config["path"])

    if kind == "t3":
        limits = data.get("usageLimits") or {}
        reason = usage_problem(limits)
        if data.get("enabled") and reason and not limits.get("windows"):
            return None, [], "暂不可用", False, {"reason": reason}
        if not data.get("enabled") or not limits.get("windows"):
            return None
        windows = remaining_windows(limits["windows"], "label", "usedPercent")
        return timestamp(limits["checkedAt"]), windows, "", bool(limits.get("stale"))
    if kind == "tokei_antigravity":
        quota = data.get("antigravity") or {}
        if not quota.get("available"):
            return None
        windows = remaining_windows(quota["windows"], "title", "used_pct")
        return timestamp(quota["updated"]), windows, "", bool(quota.get("stale"))
    if kind == "balance_snapshot":
        currency = data["currency"]
        if currency not in {"CNY", "USD"}:
            raise ValueError("Unsupported balance currency")
        return timestamp(data["observed_at"]), [], money(data["amount"], currency), False
    if kind == "gogauge_balance":
        source = data.get("source", "credit_grants")
        if source not in {"mac_credit_grants", "credit_grants", "organization_costs"}:
            raise ValueError("Unknown balance provenance")
        label = "估算 USD" if source == "organization_costs" else "USD"
        metadata = {}
        if data.get("expires_at"):
            metadata["expiresAt"] = timestamp(data["expires_at"]).isoformat()
        return timestamp(data["updated"]), [], money(data["amount"], label), bool(data.get("stale")), metadata
    raise ValueError("Unknown quota source type")


def safe_read(config):
    try:
        return read_source(config)
    except (OSError, ValueError, TypeError, KeyError, AttributeError, OverflowError, RecursionError, subprocess.SubprocessError):
        # Do not expose source payloads, command output or credential paths.
        return None


class QuotaSource:
    def __init__(self, config):
        self.config = config
        self.name = config["name"]
        self.stale_after = config["stale_after_seconds"]
        self.poll_interval = config.get("poll_every_seconds", 60)
        self.cached = (None, False)
        self.background = "command" in config or config["kind"] in ("deepseek_balance", "external_command")

    def start(self):
        if self.background:
            threading.Thread(target=self.refresh, daemon=True).start()

    def refresh(self):
        while True:
            result = safe_read(self.config)
            prior, _ = self.cached
            self.cached = (result or prior, result is None)
            time.sleep(self.poll_interval)

    def snapshot(self):
        value, failed = self.cached if self.background else (safe_read(self.config), False)
        if not value:
            if self.config.get("show_unavailable", True):
                return [self.name, "", [], "暂不可用"]
            return None

        observed, windows, display, stale = value[:4]
        if observed is None:
            return [self.name, "", [], display, value[4]]
        age = (datetime.now(timezone.utc) - observed).total_seconds()
        if age < -300:
            return [self.name, "", [], "暂不可用"]
        if not windows and not display:
            return [self.name, "", [], "暂不可用"]
        if stale or failed or age > self.stale_after:
            display = " · ".join(part for part in (display, "数据过期") if part)
        entry = [self.name, observed.isoformat().replace("+00:00", "Z"), windows]
        if display:
            entry.append(display)
        if len(value) > 4 and value[4]:
            entry.append(value[4])
        return entry


class QuotaSources:
    def __init__(self, configs):
        self.sources = [QuotaSource(config) for config in configs]

    def start(self):
        for source in self.sources:
            source.start()

    def snapshot(self):
        return [entry for source in self.sources if (entry := source.snapshot())]
