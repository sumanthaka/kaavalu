import json
import logging
from datetime import datetime, timedelta, timezone

import requests

from person_detection.telegram_alerts import (
    CameraHealthAlerts,
    TelegramAlerts,
    _Job,
    format_time,
    parse_camera_names,
)

LOCAL = timezone(timedelta(hours=5, minutes=30))
SECRET = "123456:SECRET-TOKEN"


class FakeClock:
    def __init__(self) -> None:
        self.now = 1000.0

    def __call__(self) -> float:
        return self.now


class FakeResponse:
    def __init__(self, status: int, payload: dict | None = None) -> None:
        self.status_code = status
        self._payload = payload or {"ok": status == 200}

    def json(self) -> dict:
        return self._payload

    def raise_for_status(self) -> None:
        if self.status_code >= 400:
            raise requests.HTTPError(f"error for url https://api.telegram.org/bot{SECRET}/x")


class FakeSession:
    def __init__(self, responses: list) -> None:
        self.responses = responses
        self.calls: list[tuple[str, dict, dict | None]] = []

    def post(self, url, data=None, files=None, timeout=None):
        self.calls.append((url, data, files))
        response = self.responses.pop(0)
        if isinstance(response, Exception):
            raise response
        return response

    def close(self) -> None:
        pass


def make_alerts(session=None, clock=None) -> TelegramAlerts:
    return TelegramAlerts(
        SECRET,
        "-100",
        camera_names={"gate": "Outside Gate"},
        group_seconds=180,
        tz=LOCAL,
        session=session or FakeSession([]),
        clock=clock or FakeClock(),
        start_worker=False,
    )


def queued(alerts: TelegramAlerts) -> list[_Job]:
    jobs = []
    while not alerts._queue.empty():
        jobs.append(alerts._queue.get_nowait())
    return jobs


def test_parse_camera_names() -> None:
    assert parse_camera_names("gate=Outside Gate| sitout = Sitout |bad|=x") == {
        "gate": "Outside Gate",
        "sitout": "Sitout",
    }


def test_format_time_uses_local_time() -> None:
    moment = datetime(2026, 12, 20, 11, 2, tzinfo=timezone.utc)
    assert format_time(moment, LOCAL) == "4:32 PM · Sun 20 Dec"


def test_visit_sends_one_photo_then_a_summary() -> None:
    clock = FakeClock()
    alerts = make_alerts(clock=clock)
    t = datetime(2026, 12, 20, 2, 35, tzinfo=timezone.utc)  # 8:05 AM LOCAL
    alerts.observe("gate", ["person", "person", "person"], t, lambda: b"jpeg")
    for minute in range(1, 35):  # people keep arriving for 34 minutes
        clock.now += 60
        alerts.observe("gate", ["person"] * 6 + ["car"], t + timedelta(minutes=minute), lambda: b"x")
        alerts.tick()
    (photo,) = queued(alerts)
    assert photo.method == "sendPhoto"
    assert photo.data["caption"].startswith("🚶 3 people at Outside Gate")
    clock.now += 181
    alerts.tick()
    (summary,) = queued(alerts)
    assert summary.data["text"] == (
        "📋 Outside Gate: activity 8:05 – 8:39 AM (34 min)\nUp to 6 people at once · vehicles: car"
    )


def test_short_visit_has_no_summary_and_new_visit_gets_new_photo() -> None:
    clock = FakeClock()
    alerts = make_alerts(clock=clock)
    t = datetime(2026, 12, 20, 2, 35, tzinfo=timezone.utc)
    alerts.observe("gate", ["car"], t, lambda: None)
    clock.now += 10
    alerts.observe("gate", ["person"], t, lambda: None)  # first person in a vehicle-only visit
    clock.now += 200
    alerts.tick()
    clock.now += 10
    alerts.observe("gate", ["person"], t, lambda: None)
    texts = [job.data["text"] for job in queued(alerts)]
    assert [text.split(" at ")[0] for text in texts] == ["🚗 Car", "🚶 1 person", "🚶 1 person"]


def test_delivery_retries_network_errors_without_logging_the_token(caplog, monkeypatch) -> None:
    monkeypatch.setattr("person_detection.telegram_alerts.time.sleep", lambda _s: None)
    session = FakeSession([requests.ConnectionError(f"https://api.telegram.org/bot{SECRET}/x"), FakeResponse(200)])
    alerts = make_alerts(session=session)
    with caplog.at_level(logging.INFO):
        assert alerts.deliver(_Job("sendMessage", {"chat_id": "-100", "text": "hi"}, created=alerts.clock()))
    assert len(session.calls) == 2
    assert SECRET not in caplog.text


def test_delivery_gives_up_on_client_errors(caplog) -> None:
    session = FakeSession([FakeResponse(403, {"ok": False, "description": "bot was kicked"})])
    alerts = make_alerts(session=session)
    with caplog.at_level(logging.ERROR):
        assert not alerts.deliver(_Job("sendMessage", {"chat_id": "-100", "text": "hi"}, created=alerts.clock()))
    assert "bot was kicked" in caplog.text
    assert SECRET not in caplog.text


def test_delivery_waits_on_rate_limit(monkeypatch) -> None:
    sleeps = []
    monkeypatch.setattr("person_detection.telegram_alerts.time.sleep", sleeps.append)
    session = FakeSession([FakeResponse(429, {"parameters": {"retry_after": 7}}), FakeResponse(200)])
    alerts = make_alerts(session=session)
    assert alerts.deliver(_Job("sendMessage", {"chat_id": "-100", "text": "hi"}, created=alerts.clock()))
    assert sleeps == [7.0]


def test_stale_jobs_are_dropped() -> None:
    clock = FakeClock()
    alerts = make_alerts(clock=clock)
    job = _Job("sendMessage", {"chat_id": "-100", "text": "hi"}, created=clock.now - 1801)
    assert not alerts.deliver(job)


def test_camera_health_alerts_once_after_delay_and_on_recovery() -> None:
    alerts = make_alerts()
    health = CameraHealthAlerts(alerts, offline_after_seconds=300)
    start = datetime(2026, 12, 20, 11, 0, tzinfo=timezone.utc)
    health.update("gate", False, start)
    health.update("gate", False, start + timedelta(seconds=299))
    assert queued(alerts) == []
    health.update("gate", False, start + timedelta(seconds=300))
    health.update("gate", False, start + timedelta(seconds=900))
    (offline,) = queued(alerts)
    assert "Outside Gate camera is not sending video since 4:30 PM" in offline.data["text"]
    health.update("gate", True, start + timedelta(seconds=960))
    (online,) = queued(alerts)
    assert "Outside Gate camera is back" in online.data["text"]


def test_short_outages_are_silent() -> None:
    alerts = make_alerts()
    health = CameraHealthAlerts(alerts, offline_after_seconds=300)
    start = datetime(2026, 12, 20, 11, 0, tzinfo=timezone.utc)
    health.update("gate", False, start)
    health.update("gate", True, start + timedelta(seconds=60))
    assert queued(alerts) == []


def test_alerts_link_to_the_recording_when_a_watch_link_is_set() -> None:
    alerts = make_alerts()
    alerts.watch_link = "https://example.org/open/"
    t = datetime(2026, 12, 20, 2, 35, tzinfo=timezone.utc)
    alerts.observe("gate", ["person"], t, lambda: b"jpeg")
    (photo,) = queued(alerts)
    button = json.loads(photo.data["reply_markup"])["inline_keyboard"][0][0]
    assert button["url"] == f"https://example.org/open/#camera=gate&t={int(t.timestamp())}"


def test_a_new_kind_of_object_gets_a_photo_during_a_visit(monkeypatch) -> None:
    monkeypatch.setattr("person_detection.telegram_alerts.format_time", lambda *_: "now")
    alerts = make_alerts()
    moment = datetime(2026, 12, 20, 2, 35, tzinfo=timezone.utc)
    for labels in (["person"], ["person", "elephant"], ["elephant", "elephant"], ["person", "car"]):
        alerts.observe("gate", labels, moment, lambda: b"jpeg")

    assert [job.data["caption"] for job in queued(alerts)] == [
        "🚶 1 person at Outside Gate\n🕓 now",
        "🐘 Elephant and 🚶 1 person at Outside Gate\n🕓 now",
    ]
