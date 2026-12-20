from datetime import datetime, timedelta, timezone

from person_detection.health import CameraHealth, detector_is_online


def test_detector_heartbeat_times_out_at_three_minutes() -> None:
    now = datetime(2026, 10, 17, 12, 0, tzinfo=timezone.utc)

    assert detector_is_online(now - timedelta(seconds=179), now)
    assert not detector_is_online(now - timedelta(seconds=180), now)
    assert not detector_is_online(None, now)


def test_camera_failure_marks_stream_offline_and_keeps_last_success() -> None:
    now = datetime(2026, 10, 17, 12, 0, tzinfo=timezone.utc)
    health = CameraHealth(stale_after_seconds=15)

    health.record_success(now)
    assert health.snapshot(now)["online"] is True
    health.record_failure()

    status = health.snapshot(now + timedelta(seconds=1))
    assert status["online"] is False
    assert status["last_success_at"] == now.isoformat()


def test_camera_health_expires_if_reads_stop() -> None:
    now = datetime(2026, 10, 17, 12, 0, tzinfo=timezone.utc)
    health = CameraHealth(stale_after_seconds=15)
    health.record_success(now)

    assert health.snapshot(now + timedelta(seconds=14))["online"] is True
    assert health.snapshot(now + timedelta(seconds=15))["online"] is False
