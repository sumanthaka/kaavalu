"""Telegram alerts: detection photos and camera health messages for one family group.

Messages are queued and sent from a background thread so a slow or offline internet
connection never stalls detection. Snapshots are encoded in memory, sent, and dropped;
nothing is written to disk. The bot token is never logged.
"""

from __future__ import annotations

import json
import logging
import queue
import threading
import time
from dataclasses import dataclass, field
from datetime import datetime, timedelta, timezone
from typing import Callable
from urllib.parse import quote

import requests

from .detection import VEHICLES

logger = logging.getLogger(__name__)

LABEL_TEXT = {
    "person": ("🚶", "Person"),
    "car": ("🚗", "Car"),
    "motorcycle": ("🏍️", "Motorcycle"),
    "bicycle": ("🚲", "Bicycle"),
    "bus": ("🚌", "Bus"),
    "truck": ("🚚", "Truck"),
    "bird": ("🐦", "Bird"),
    "cat": ("🐈", "Cat"),
    "dog": ("🐕", "Dog"),
    "horse": ("🐎", "Horse"),
    "sheep": ("🐑", "Sheep"),
    "cow": ("🐄", "Cow"),
    "elephant": ("🐘", "Elephant"),
    "bear": ("🐻", "Bear"),
}


def alert_timezone(name: str) -> timezone:
    try:
        from zoneinfo import ZoneInfo

        return ZoneInfo(name)  # type: ignore[return-value]
    except Exception:
        logger.warning("Time zone %s is unavailable; using UTC+05:30", name)
        return timezone(timedelta(hours=5, minutes=30))


def parse_camera_names(raw: str) -> dict[str, str]:
    """Parse `gate=Outside Gate|sitout=Outside Sitout` into a mapping."""
    names: dict[str, str] = {}
    for item in raw.split("|"):
        if "=" in item:
            camera_id, name = item.split("=", 1)
            if camera_id.strip() and name.strip():
                names[camera_id.strip()] = name.strip()
    return names


def format_time(moment: datetime, tz: timezone) -> str:
    local = moment.astimezone(tz)
    return f"{local:%-I:%M %p} · {local:%a %-d %b}"


def _count(number: int, singular: str, plural: str) -> str:
    return f"{number} {singular if number == 1 else plural}"


@dataclass
class _Visit:
    start_moment: datetime
    started: float
    last_seen: float
    max_people: int
    max_vehicles: int
    vehicle_labels: set[str]
    others: set[str]
    last_moment: datetime | None = None

    def __post_init__(self) -> None:
        if self.last_moment is None:
            self.last_moment = self.start_moment


@dataclass
class _Job:
    method: str
    data: dict[str, str]
    photo: bytes | None = None
    created: float = field(default_factory=time.monotonic)


class TelegramAlerts:
    """Send grouped detection alerts and camera health messages to one chat."""

    def __init__(
        self,
        token: str,
        chat_id: str,
        camera_names: dict[str, str] | None = None,
        group_seconds: float = 180.0,
        tz: timezone | None = None,
        session: requests.Session | None = None,
        clock: Callable[[], float] = time.monotonic,
        max_job_age_seconds: float = 1800.0,
        start_worker: bool = True,
        watch_link: str = "",
    ) -> None:
        if not token or not chat_id:
            raise ValueError("token and chat_id are required")
        self._base = f"https://api.telegram.org/bot{token}/"
        self.chat_id = chat_id
        self.camera_names = camera_names or {}
        self.group_seconds = group_seconds
        self.tz = tz or timezone(timedelta(hours=5, minutes=30))
        self.session = session or requests.Session()
        self.clock = clock
        self.max_job_age_seconds = max_job_age_seconds
        # Base URL of the page that opens the app at a recording (docs/open/ on GitHub Pages).
        # Camera and time go after "#", so they never reach the page's server.
        self.watch_link = watch_link
        self._visits: dict[str, _Visit] = {}
        self._queue: queue.Queue[_Job | None] = queue.Queue(maxsize=50)
        self._worker: threading.Thread | None = None
        if start_worker:
            self._worker = threading.Thread(target=self._run, name="telegram-alerts", daemon=True)
            self._worker.start()

    # ----- public API, called from the detection loop -----

    def camera_name(self, camera_id: str) -> str:
        return self.camera_names.get(camera_id, camera_id.replace("-", " ").replace("_", " ").title())

    def observe(
        self,
        camera_id: str,
        labels: list[str],
        moment: datetime,
        snapshot: Callable[[], bytes | None],
    ) -> None:
        """Feed every frame that had detections. One photo when a visit starts, a summary when it ends.

        A visit lasts while the camera keeps seeing something with gaps shorter than
        `group_seconds`. The first person during a visit also gets a photo, and so does
        each new kind of object other than vehicles.
        """
        people = labels.count("person")
        vehicles = [label for label in labels if label in VEHICLES]
        others = set(labels) - {"person", *VEHICLES}
        now = self.clock()
        visit = self._visits.get(camera_id)
        if visit is None:
            self._visits[camera_id] = _Visit(moment, now, now, people, len(vehicles), set(vehicles), others)
            self._photo(camera_id, people, vehicles, others, moment, snapshot)
            return
        if others - visit.others or (people and not visit.max_people):
            self._photo(camera_id, people, [], others, moment, snapshot)
        visit.others |= others
        visit.last_seen = now
        visit.last_moment = moment
        visit.max_people = max(visit.max_people, people)
        visit.max_vehicles = max(visit.max_vehicles, len(vehicles))
        visit.vehicle_labels.update(vehicles)

    def tick(self) -> None:
        """End visits that have been quiet long enough and send their summaries."""
        now = self.clock()
        for camera_id, visit in list(self._visits.items()):
            if now - visit.last_seen < self.group_seconds:
                continue
            del self._visits[camera_id]
            if visit.last_seen - visit.started < 60:
                continue  # a short visit: the start photo already said it all
            start, end = visit.start_moment.astimezone(self.tz), visit.last_moment.astimezone(self.tz)
            minutes = max(1, round((visit.last_seen - visit.started) / 60))
            details = sorted(visit.others)
            if visit.max_people:
                details.append(f"up to {_count(visit.max_people, 'person', 'people')} at once")
            if visit.vehicle_labels:
                details.append("vehicles: " + ", ".join(sorted(visit.vehicle_labels)))
            self._enqueue(_Job("sendMessage", {
                "chat_id": self.chat_id,
                "text": f"📋 {self.camera_name(camera_id)}: activity {start:%-I:%M} – {end:%-I:%M %p} ({minutes} min)\n"
                + " · ".join(details).capitalize(),
                **self._watch_button(camera_id, visit.start_moment),
            }))

    def _photo(
        self, camera_id: str, people: int, vehicles: list[str], others: set[str], moment: datetime, snapshot
    ) -> None:
        parts = [" ".join(LABEL_TEXT.get(label, ("🔎", label.capitalize()))) for label in sorted(others)]
        if people:
            parts.append(f"🚶 {_count(people, 'person', 'people')}")
        if vehicles:
            if len(vehicles) == 1:
                parts.append(" ".join(LABEL_TEXT[vehicles[0]]))
            else:
                parts.append(f"🚗 {len(vehicles)} vehicles")
        caption = f"{' and '.join(parts)} at {self.camera_name(camera_id)}\n🕓 {format_time(moment, self.tz)}"
        button = self._watch_button(camera_id, moment)
        jpeg = snapshot()
        if jpeg:
            self._enqueue(_Job("sendPhoto", {"chat_id": self.chat_id, "caption": caption, **button}, jpeg))
        else:
            self._enqueue(_Job("sendMessage", {"chat_id": self.chat_id, "text": caption, **button}))

    def _watch_button(self, camera_id: str, moment: datetime) -> dict[str, str]:
        """A "Watch recording" button that opens the app at this camera and moment."""
        if not self.watch_link:
            return {}
        url = f"{self.watch_link}#camera={quote(camera_id)}&t={int(moment.timestamp())}"
        return {"reply_markup": json.dumps({"inline_keyboard": [[{"text": "▶ Watch recording", "url": url}]]})}

    def camera_offline(self, camera_id: str, since: datetime) -> None:
        self.message(
            f"⚠️ {self.camera_name(camera_id)} camera is not sending video since "
            f"{format_time(since, self.tz)}.\nAlerts for this camera are paused. The NVR may still be recording."
        )

    def camera_online(self, camera_id: str) -> None:
        self.message(f"✅ {self.camera_name(camera_id)} camera is back. Alerts are working again.")

    def message(self, text: str) -> None:
        self._enqueue(_Job("sendMessage", {"chat_id": self.chat_id, "text": text}))

    def close(self, timeout: float = 5.0) -> None:
        try:
            self._queue.put_nowait(None)
        except queue.Full:
            pass
        if self._worker is not None:
            self._worker.join(timeout)
        self.session.close()

    # ----- delivery -----

    def _enqueue(self, job: _Job) -> None:
        try:
            self._queue.put_nowait(job)
        except queue.Full:
            logger.error("Telegram queue is full; dropping an alert (is the internet down?)")

    def _run(self) -> None:
        while True:
            job = self._queue.get()
            if job is None:
                return
            self.deliver(job)

    def deliver(self, job: _Job) -> bool:
        """Send one job, retrying with backoff until it succeeds or becomes too old."""
        delay = 2.0
        while True:
            if self.clock() - job.created > self.max_job_age_seconds:
                logger.error("Telegram %s dropped after %d minutes of failures", job.method, self.max_job_age_seconds // 60)
                return False
            try:
                files = {"photo": ("snapshot.jpg", job.photo, "image/jpeg")} if job.photo else None
                response = self.session.post(self._base + job.method, data=job.data, files=files, timeout=20)
                if response.status_code == 429:
                    retry_after = float(response.json().get("parameters", {}).get("retry_after", 5))
                    logger.warning("Telegram rate limit; waiting %.0f seconds", retry_after)
                    time.sleep(retry_after)
                    continue
                if 400 <= response.status_code < 500:
                    # Bad token, removed from the group, etc.: retrying will not help.
                    description = ""
                    try:
                        description = str(response.json().get("description", ""))[:120]
                    except ValueError:
                        pass
                    logger.error("Telegram rejected %s (%d %s)", job.method, response.status_code, description)
                    return False
                response.raise_for_status()
                logger.info("Sent Telegram %s", job.method)
                return True
            except (requests.RequestException, ValueError) as error:
                # Never log the exception text: it contains the URL, which contains the token.
                logger.warning("Telegram %s failed (%s); retrying in %.0f s", job.method, type(error).__name__, delay)
                time.sleep(delay)
                delay = min(delay * 2, 60.0)


class CameraHealthAlerts:
    """Report a camera once after it has been offline for a while, and again when it returns."""

    def __init__(self, alerts: TelegramAlerts, offline_after_seconds: float = 300.0) -> None:
        self.alerts = alerts
        self.offline_after_seconds = offline_after_seconds
        self._offline_since: dict[str, datetime] = {}
        self._alerted: set[str] = set()

    def update(self, camera_id: str, online: bool, now: datetime | None = None) -> None:
        current = now or datetime.now(timezone.utc)
        if online:
            self._offline_since.pop(camera_id, None)
            if camera_id in self._alerted:
                self._alerted.discard(camera_id)
                self.alerts.camera_online(camera_id)
            return
        since = self._offline_since.setdefault(camera_id, current)
        if camera_id not in self._alerted and (current - since).total_seconds() >= self.offline_after_seconds:
            self._alerted.add(camera_id)
            self.alerts.camera_offline(camera_id, since)
