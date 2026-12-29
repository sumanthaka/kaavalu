#!/usr/bin/env python3
"""Guided setup: asks a few questions, checks the answers, writes .env and starts Kaavalu.

    python3 tools/setup.py

Needs only Python, Docker and Tailscale. Passwords and tokens are never printed.
"""

from __future__ import annotations

import getpass
import json
import os
import re
import shlex
import shutil
import ssl
import subprocess
import sys
import urllib.error
import urllib.parse
import urllib.request
from pathlib import Path
from zoneinfo import ZoneInfo

PROJECT = Path(__file__).resolve().parents[1]
WATCH_LINK = "https://sumanthaka.github.io/kaavalu/open/"
APK_LINK = "https://github.com/sumanthaka/kaavalu/releases/latest/download/kaavalu.apk"
KEYS_LINK = "https://login.tailscale.com/admin/settings/keys"


def ask(question: str, default: str = "") -> str:
    hint = f" [{default}]" if default else ""
    while True:
        answer = input(f"{question}{hint}: ").strip() or default
        if answer:
            return answer


def yes(question: str) -> bool:
    return input(f"{question} [Y/n]: ").strip().lower() in {"", "y", "yes"}


def nvr_get(base: str, user: str, password: str, path: str) -> str:
    passwords = urllib.request.HTTPPasswordMgrWithDefaultRealm()
    passwords.add_password(None, base, user, password)
    digest = urllib.request.HTTPDigestAuthHandler(passwords)
    # urllib tries a rejected password 6 times, enough for an NVR to lock the
    # account. Starting its counter at 5 leaves one try.
    digest.retried = 5
    # NVRs have self-signed certificates.
    context = ssl._create_unverified_context()
    opener = urllib.request.build_opener(
        urllib.request.ProxyHandler({}), urllib.request.HTTPSHandler(context=context), digest
    )
    with opener.open(base + path, timeout=15) as response:
        return response.read(1 << 20).decode("utf-8", "replace")


def parse_channels(body: str) -> list[tuple[int, str]]:
    """(channel, name) from a ChannelTitle answer; the NVR counts from 0, streams from 1."""
    found = re.findall(r"ChannelTitle\[(\d+)\]\.Name=(.*)", body)
    return [(int(index) + 1, name.strip() or f"Camera {int(index) + 1}") for index, name in found]


def pick_channels(answer: str, available: list[int]) -> list[int]:
    if not answer.strip():
        return available
    picked = [int(item) for item in re.split(r"[,\s]+", answer.strip())]
    if any(channel not in available for channel in picked):
        raise ValueError("not in the list")
    return list(dict.fromkeys(picked))


def cameras_value(cameras: list[tuple[int, str]]) -> str:
    entries, used = [], set()
    for channel, name in cameras:
        name = " ".join(name.replace("|", " ").split())
        camera_id = re.sub(r"[^a-z0-9]+", "-", name.lower()).strip("-")[:40] or f"camera-{channel}"
        if camera_id in used:
            camera_id = f"{camera_id}-{channel}"
        used.add(camera_id)
        entries.append(f"{camera_id}:{channel}:{name}")
    return "|".join(entries)


def quote_env(value: str) -> str:
    """Quote a value so Docker Compose reads it back unchanged."""
    if re.fullmatch(r"[A-Za-z0-9_./:@+-]*", value):
        return value
    if "'" not in value and "\\" not in value:
        return f"'{value}'"
    return '"' + re.sub(r'(["\\$])', r"\\\1", value) + '"'


def tailscale_address() -> str:
    if not shutil.which("tailscale"):
        sys.exit("Tailscale is not installed. See https://tailscale.com/download/linux, then run this again.")
    result = subprocess.run(["tailscale", "ip", "-4"], capture_output=True, text=True)
    address = result.stdout.strip().splitlines()
    if result.returncode or not address:
        sys.exit("Tailscale is not connected. Run: sudo tailscale up, then run this again.")
    return address[0]


def host_timezone() -> str:
    zone = os.path.realpath("/etc/localtime").partition("zoneinfo/")[2]
    return zone or "UTC"


def ask_timezone() -> str:
    while True:
        zone = ask("Time zone the NVR's clock is set to", host_timezone())
        try:
            ZoneInfo(zone)
            return zone
        except Exception:
            print("  Use a name like Asia/Kolkata or Europe/London.")


def docker_command() -> list[str]:
    """docker, or sudo docker when this user may not talk to Docker directly."""
    if not shutil.which("docker"):
        sys.exit("Docker is not installed. See https://docs.docker.com/engine/install/, then run this again.")
    allowed = subprocess.run(["docker", "info"], capture_output=True).returncode == 0
    return ["docker"] if allowed or not shutil.which("sudo") else ["sudo", "docker"]


def add_watchdog() -> None:
    line = f"* * * * * cd {shlex.quote(str(PROJECT))} && python3 tools/telegram_watchdog.py"
    if not yes("\nAlso send a warning when a camera or the NVR stops working?"):
        return
    try:
        current = subprocess.run(["crontab", "-l"], capture_output=True, text=True).stdout
        if line in current.splitlines():
            return
        if current and not current.endswith("\n"):
            current += "\n"
        subprocess.run(["crontab", "-"], input=f"{current}{line}\n", text=True, check=True)
        print("  Added a check that runs every minute (see it with crontab -l).")
    except (OSError, subprocess.CalledProcessError):
        print(f"  Couldn't add it. Run crontab -e and add this line:\n  {line}")


def ask_nvr() -> tuple[str, str, str, str]:
    """Host, user, password and the NVR's channel names."""
    for _ in range(3):
        host = ask("NVR address on your network, e.g. 192.168.1.50")
        host = host.split("://")[-1].split("/")[0]
        user = ask("NVR user name", "admin")
        password = getpass.getpass("NVR password (not shown): ")
        try:
            path = "/cgi-bin/configManager.cgi?action=getConfig&name=ChannelTitle"
            return host, user, password, nvr_get(f"https://{host}", user, password, path)
        except urllib.error.HTTPError as error:
            if error.code == 401:
                print("  The NVR refused that login. Check it first: NVRs lock after a few wrong tries.\n")
                continue
            print(f"  The NVR answered with HTTP {error.code}, so it may not be a Dahua-style NVR.\n")
        except Exception as error:
            print(f"  No answer from https://{host} ({type(error).__name__}). Is HTTPS on in the NVR's settings?\n")
    sys.exit("Stopping here so the NVR doesn't lock the account. Nothing was saved.")


def ask_cameras(body: str) -> str:
    channels = parse_channels(body)
    if channels:
        print("\nLogged in. The NVR lists these cameras:")
        for channel, name in channels:
            print(f"  {channel}. {name}")
    else:
        print("\nLogged in, but the NVR didn't list its cameras.")
        while not channels:
            count = ask("How many cameras does it have?")
            if count.isdigit() and int(count):
                channels = [(n, f"Camera {n}") for n in range(1, int(count) + 1)]
    while True:
        answer = input("Which ones to use, e.g. 1,2,4 (Enter for all; skip empty channels): ")
        try:
            picked = pick_channels(answer, [channel for channel, _ in channels])
            break
        except ValueError:
            print("  Type numbers from the list, separated by commas.")
    names = dict(channels)
    print("Names to show in the app (Enter keeps the current one):")
    return cameras_value([(channel, ask(f"  {channel}", names[channel])) for channel in picked])


def telegram(token: str, method: str, **fields: str) -> dict:
    data = urllib.parse.urlencode(fields).encode()
    with urllib.request.urlopen(f"https://api.telegram.org/bot{token}/{method}", data, timeout=20) as response:
        return json.load(response)


def find_chat(updates: list[dict]) -> dict | None:
    """The chat that most recently wrote to the bot or added it, preferring groups."""
    chats = [
        update[kind]["chat"] for update in reversed(updates) for kind in ("message", "my_chat_member") if kind in update
    ]
    groups = [chat for chat in chats if chat["type"] in {"group", "supergroup"}]
    return next(iter(groups or chats), None)


def ask_telegram() -> dict[str, str]:
    print("\nTelegram alerts send a photo when a person or vehicle shows up.")
    if not yes("Set them up now?"):
        return {}
    print("  1. In Telegram, message @BotFather, send /newbot and follow the steps.")
    token = getpass.getpass("  2. Paste the token it gives you (not shown): ").strip()
    print("  3. Add the bot to your family group (or open a chat with it) and send /start there.")
    while True:
        input("     Press Enter when done: ")
        try:
            chat = find_chat(telegram(token, "getUpdates")["result"])
            if chat:
                name = chat.get("title") or chat.get("first_name") or "that chat"
                if yes(f"  Send alerts to {name}?"):
                    telegram(token, "sendMessage", chat_id=str(chat["id"]), text="Kaavalu will send alerts here.")
                    print("  Each alert's Watch recording button opens through a page on sumanthaka.github.io.")
                    print("  The camera and time stay on your phone. To host that page yourself, see docs/settings.md.")
                    return {
                        "TELEGRAM_BOT_TOKEN": token,
                        "TELEGRAM_CHAT_ID": str(chat["id"]),
                        "ALERT_WATCH_LINK": WATCH_LINK,
                    }
            else:
                print("  The bot has no messages yet.")
        except Exception as error:  # never print the error text: it can contain the token
            print(f"  Telegram didn't accept that ({type(error).__name__}).")
        if not yes("  Try again?"):
            print("  Skipped. You can add Telegram to .env later.")
            return {}
        token = getpass.getpass("  Token (Enter keeps the same one): ").strip() or token


def write_env(path: Path, values: dict[str, str]) -> None:
    text = "# Written by tools/setup.py. Every other setting is in .env.example.\n"
    text += "".join(f"{key}={quote_env(value)}\n" for key, value in values.items())
    descriptor = os.open(path, os.O_WRONLY | os.O_CREAT | os.O_EXCL, 0o600)
    with os.fdopen(descriptor, "w", encoding="utf-8", newline="\n") as file:
        file.write(text)


def main() -> int:
    env_file = PROJECT / ".env"
    if env_file.exists():
        sys.exit(".env already exists. Edit it, or rename it and run this again to start over.")
    docker = docker_command()
    address = tailscale_address()

    host, user, password, body = ask_nvr()
    cameras = ask_cameras(body)
    zone = ask_timezone()
    values = {
        "CAMERAS": cameras,
        "NVR_HOST": host,
        "NVR_ONVIF_USERNAME": user,
        "NVR_ONVIF_PASSWORD": password,
        "NVR_TIMEZONE": zone,
        "ALERT_TIMEZONE": zone,
        "SERVER_LISTEN_HOST": address,
        **ask_telegram(),
    }
    write_env(env_file, values)
    print("\nSaved your answers to .env.")

    print("Downloading and starting Kaavalu. The first time can take a while.\n")
    start = [*docker, "compose", "up", "-d"]
    if subprocess.run(start, cwd=PROJECT).returncode:
        print(f"\nDocker reported a problem (see above). Once it's fixed, run this in {PROJECT}:")
        print(f"  {' '.join(start)}")
        return 1
    if "TELEGRAM_BOT_TOKEN" in values:
        add_watchdog()

    print("\nKaavalu is starting. On each Android phone:")
    print(f"  1. Install the app: {APK_LINK}")
    print(f"  2. Server address:  {address}")
    print(f"  3. Setup key:       create an auth key at {KEYS_LINK}")
    print("\nBefore giving the app to other people, read the Security section of the README.")
    return 0


if __name__ == "__main__":
    try:
        sys.exit(main())
    except (KeyboardInterrupt, EOFError):
        sys.exit("\nStopped.")
