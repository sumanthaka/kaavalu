#!/usr/bin/env python3
"""Tell the Telegram group when part of Kaavalu stops working, and when it recovers.

Runs on the server host from cron every minute. Each check sends one warning
when it starts failing and one "back to normal" message when it passes again;
a failed send is retried on the next run. The checks:

- detector: detector-data/heartbeat is older than WATCHDOG_STALE_SECONDS (180)
- server: cctv-server's /api/status has not answered for 3 minutes
- NVR: the server could not reach the NVR for any camera
- recording: a camera's newest recording is older than RECORDING_STALE_MINUTES (15)
- disk: less than DISK_MIN_FREE_GB (5) free where the project lives

The bot token is read from .env and never printed.
"""

from __future__ import annotations

import json
import os
import shutil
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


def fetch_status(env: dict[str, str]) -> dict | None:
    host = env.get("SERVER_LISTEN_HOST") or "127.0.0.1"
    url = f"http://{host}:{env.get('API_PORT') or '8080'}/api/status"
    try:
        with urllib.request.urlopen(url, timeout=60) as response:
            return json.load(response)
    except Exception:
        return None


def at(moment: datetime) -> str:
    local = moment.astimezone(TZ)
    day = "" if local.date() == datetime.now(TZ).date() else f" on {local:%-d %b}"
    return f"{local:%-I:%M %p}{day}"


def checks(env: dict[str, str], now: float) -> dict[str, tuple[bool, str, str]]:
    """name -> (healthy, warning text, recovered text)."""
    out: dict[str, tuple[bool, str, str]] = {}

    heartbeat = PROJECT / "detector-data/heartbeat"
    try:
        mtime = heartbeat.stat().st_mtime
        age, since = now - mtime, f" since {at(datetime.fromtimestamp(mtime, TZ))}"
    except OSError:
        age, since = float("inf"), ""
    out["detector"] = (
        age < float(env.get("WATCHDOG_STALE_SECONDS", "180")),
        f"⚠️ Camera alerts have stopped working{since}.\nNVR recording is not affected.",
        "✅ Camera alerts are working again.",
    )

    status = fetch_status(env)
    out["server"] = (
        status is not None,
        "⚠️ The Kaavalu server is not answering, so the app can't show cameras or recordings.",
        "✅ The Kaavalu server is answering again.",
    )
    cameras = (status or {}).get("cameras", {})
    if cameras:
        reached = [c for c in cameras.values() if not c.get("error")]
        out["nvr"] = (
            bool(reached),
            "⚠️ The server can't reach the NVR. Recordings may not be saved.",
            "✅ The server can reach the NVR again.",
        )
        stale_after = float(env.get("RECORDING_STALE_MINUTES", "15")) * 60
        for camera_id, c in cameras.items():
            if c.get("error"):
                continue  # covered by the NVR check, or a one-off failed search
            name = c.get("name") or camera_id
            last = c.get("lastRecording")
            moment = datetime.fromisoformat(last.replace("Z", "+00:00")) if last else None
            healthy = moment is not None and now - moment.timestamp() < stale_after
            since = f" since {at(moment)}" if moment else ""
            out[f"recording:{camera_id}"] = (
                healthy,
                f"⚠️ {name} has not been recording{since}.",
                f"✅ {name} is recording again.",
            )

    free_gb = shutil.disk_usage(PROJECT).free / 1e9
    out["disk"] = (
        free_gb >= float(env.get("DISK_MIN_FREE_GB", "5")),
        f"⚠️ The Kaavalu server's disk is almost full ({free_gb:.1f} GB left).",
        f"✅ The Kaavalu server's disk has space again ({free_gb:.1f} GB free).",
    )
    return out


def main() -> int:
    global TZ
    env = read_env(PROJECT / ".env")
    TZ = ZoneInfo(env.get("ALERT_TIMEZONE") or "UTC")
    token, chat_id = env.get("TELEGRAM_BOT_TOKEN", ""), env.get("TELEGRAM_CHAT_ID", "")
    if not token or not chat_id:
        print("TELEGRAM_BOT_TOKEN or TELEGRAM_CHAT_ID missing in .env")
        return 1
    if uptime_seconds() < 300:
        return 0  # just booted: give everything time to start

    now = time.time()
    state = json.loads(STATE.read_text()) if STATE.exists() else {}
    if not isinstance(state.get("alerted"), dict):  # older state: one detector flag
        state = {"alerted": {"detector": bool(state.get("alerted"))}, "failing": {}}
    alerted, failing = state["alerted"], state.setdefault("failing", {})

    for name, (healthy, warning, recovered) in checks(env, now).items():
        if healthy:
            failing.pop(name, None)
            if alerted.get(name) and send(token, chat_id, recovered):
                alerted.pop(name)
                print(f"{datetime.now(TZ):%F %T} {name}: recovered")
            continue
        first = failing.setdefault(name, now)
        grace = 180 if name == "server" else 0  # a restart takes a few seconds
        if not alerted.get(name) and now - first >= grace and send(token, chat_id, warning):
            alerted[name] = True
            print(f"{datetime.now(TZ):%F %T} {name}: warned")

    STATE.parent.mkdir(parents=True, exist_ok=True)
    STATE.write_text(json.dumps(state))
    return 0


if __name__ == "__main__":
    sys.exit(main())
