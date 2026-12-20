"""Small thread-safe health state for detector and camera monitoring."""

from __future__ import annotations

from datetime import datetime, timezone
from threading import Lock


def detector_is_online(
    last_heartbeat: datetime | None,
    now: datetime | None = None,
    timeout_seconds: float = 180.0,
) -> bool:
    """Return false once the last heartbeat is at least the timeout old."""
    if last_heartbeat is None:
        return False
    current = now or datetime.now(timezone.utc)
    return (current - last_heartbeat).total_seconds() < timeout_seconds


class CameraHealth:
    """Track successful reads and treat stale reads as an unhealthy stream."""

    def __init__(self, stale_after_seconds: float = 15.0) -> None:
        if stale_after_seconds <= 0:
            raise ValueError("stale_after_seconds must be greater than zero")
        self.stale_after_seconds = stale_after_seconds
        self._lock = Lock()
        self._online = False
        self._last_success_at: datetime | None = None

    def record_success(self, at: datetime | None = None) -> None:
        with self._lock:
            self._online = True
            self._last_success_at = at or datetime.now(timezone.utc)

    def record_failure(self) -> None:
        with self._lock:
            self._online = False

    def snapshot(self, now: datetime | None = None) -> dict[str, str | bool | None]:
        current = now or datetime.now(timezone.utc)
        with self._lock:
            last_success_at = self._last_success_at
            online = self._online and last_success_at is not None
        if online and last_success_at is not None:
            online = (current - last_success_at).total_seconds() < self.stale_after_seconds
        return {
            "online": online,
            "last_success_at": last_success_at.isoformat() if last_success_at else None,
        }
