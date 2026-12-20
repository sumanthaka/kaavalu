import sqlite3
from datetime import datetime, timedelta, timezone

from person_detection.detection import ObjectDetection
from person_detection.events import EventHandler, ObjectDetectionEvent
from person_detection.history import DetectionHistory


def make_event(camera_id: str, object_class: str, timestamp: datetime) -> ObjectDetectionEvent:
    return ObjectDetectionEvent(camera_id, object_class, 0.91, timestamp.isoformat())


def test_storage_contains_only_detection_metadata(tmp_path) -> None:
    history = DetectionHistory(tmp_path / "detections.sqlite3")
    now = datetime.now(timezone.utc).replace(microsecond=0)
    history.record(make_event("gate", "person", now))

    with sqlite3.connect(history.path) as connection:
        columns = [row[1] for row in connection.execute("PRAGMA table_info(detections)")]
        row = connection.execute("SELECT * FROM detections").fetchone()

    assert columns == ["timestamp", "camera_id", "object_class", "confidence"]
    assert row == (now.isoformat(), "gate", "person", 0.91)
    assert history.latest() == {
        "timestamp": now.isoformat(),
        "camera_id": "gate",
        "object_class": "person",
        "confidence": 0.91,
    }
    history.close()


def test_daily_counts_group_person_and_vehicle_events(tmp_path) -> None:
    history = DetectionHistory(tmp_path / "detections.sqlite3")
    now = datetime.now().astimezone().replace(microsecond=0)
    history.record(make_event("gate", "person", now - timedelta(minutes=2)))
    history.record(make_event("backroad", "car", now - timedelta(minutes=1)))
    history.record(make_event("sitout", "truck", now - timedelta(days=1)))

    assert history.daily_counts(now) == {"person": 1, "vehicle": 1}
    history.close()


def test_retention_removes_records_older_than_configured_days(tmp_path) -> None:
    history = DetectionHistory(tmp_path / "detections.sqlite3", retention_days=30)
    now = datetime(2026, 10, 17, 12, 0, tzinfo=timezone.utc)
    history.record(make_event("gate", "person", now - timedelta(days=31)))
    history.record(make_event("gate", "car", now - timedelta(days=29)))

    assert history.prune(now) == 1
    assert history.latest()["object_class"] == "car"
    history.close()


def test_per_camera_cooldown_deduplicates_stored_events(tmp_path) -> None:
    history = DetectionHistory(tmp_path / "detections.sqlite3")
    now = [100.0]
    handler = EventHandler(cooldown_seconds=10, clock=lambda: now[0])
    detection = ObjectDetection("person", 0.9, (0, 0, 1, 1))
    stored = []

    def record(event: ObjectDetectionEvent) -> None:
        history.record(event)
        stored.append(event)

    assert handler.handle_detection("gate", detection, record)
    assert not handler.handle_detection("gate", detection, record)
    assert handler.handle_detection("backroad", detection, record)
    assert len(stored) == 2
    history.close()


def test_retention_must_be_positive(tmp_path) -> None:
    try:
        DetectionHistory(tmp_path / "detections.sqlite3", retention_days=0)
    except ValueError as error:
        assert "at least 1" in str(error)
    else:
        raise AssertionError("zero retention should be rejected")
