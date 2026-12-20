#!/usr/bin/env python3
"""Tell the Telegram group when the detector stops, and when it recovers.

Runs on the server host from cron every minute. The detector touches
detector-data/heartbeat every HEARTBEAT_INTERVAL_SECONDS; if that file is older
than WATCHDOG_STALE_SECONDS, one "stopped" message is sent, then one "working
again" message once it is fresh. A failed send is retried on the next run.
The bot token is read from .env and never printed.
"""

from __future__ import annotations

import json
import os
import sys
import time
import urllib.parse
import urllib.request
from datetime import datetime, tzinfo
from pathlib import Path
from zoneinfo import ZoneInfo

PROJECT = Path(__file__).resolve().parents[1]
STATE = Path.home() / ".local/state/cctv-watchdog.json"
TZ: tzinfo = ZoneInfo("UTC")  # replaced by ALERT_TIMEZONE from .env


def read_env(path: Path) -> dict[str, str]:
    env = {}
    for line in path.read_text().splitlines():
        if "=" in line and not line.lstrip().startswith("#"):
            key, value = line.split("=", 1)
            env[key.strip()] = value.strip()
    return env


def send(token: str, chat_id: str, text: str) -> bool:
    data = urllib.parse.urlencode({"chat_id": chat_id, "text": text}).encode()
    try:
        with urllib.request.urlopen(f"https://api.telegram.org/bot{token}/sendMessage", data, timeout=20) as response:
            return json.load(response).get("ok", False)
    except Exception as error:  # never print the error text: it contains the URL and token
        print(f"{datetime.now(TZ):%F %T} send failed ({type(error).__name__})")
        return False


def uptime_seconds() -> float:
    try:
        return float(Path("/proc/uptime").read_text().split()[0])
    except OSError:
        return 1e9


def main() -> int:
    global TZ
    env = read_env(PROJECT / ".env")
    TZ = ZoneInfo(env.get("ALERT_TIMEZONE") or "UTC")
    token, chat_id = env.get("TELEGRAM_BOT_TOKEN", ""), env.get("TELEGRAM_CHAT_ID", "")
    if not token or not chat_id:
        print("TELEGRAM_BOT_TOKEN or TELEGRAM_CHAT_ID missing in .env")
        return 1
    stale_after = float(env.get("WATCHDOG_STALE_SECONDS", "180"))
    if uptime_seconds() < 300:
        return 0  # just booted: give the detector time to start

    heartbeat = PROJECT / "detector-data/heartbeat"
    try:
        age = time.time() - heartbeat.stat().st_mtime
        last_seen = datetime.fromtimestamp(heartbeat.stat().st_mtime, TZ)
    except OSError:
        age, last_seen = float("inf"), None
    healthy = age < stale_after

    state = json.loads(STATE.read_text()) if STATE.exists() else {"alerted": False}
    if not healthy and not state["alerted"]:
        since = f" since {last_seen:%-I:%M %p}" if last_seen else ""
        if send(token, chat_id, f"⚠️ Camera alerts have stopped working{since}.\nNVR recording is not affected."):
            state["alerted"] = True
            print(f"{datetime.now(TZ):%F %T} sent stopped alert")
    elif healthy and state["alerted"]:
        if send(token, chat_id, "✅ Camera alerts are working again."):
            state["alerted"] = False
            print(f"{datetime.now(TZ):%F %T} sent recovered alert")
    STATE.parent.mkdir(parents=True, exist_ok=True)
    STATE.write_text(json.dumps(state))
    return 0


if __name__ == "__main__":
    sys.exit(main())
