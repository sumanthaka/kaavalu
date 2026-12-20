"""Metadata-only SQLite detection history with configurable retention."""

from __future__ import annotations

import sqlite3
from datetime import datetime, time, timedelta, timezone
from pathlib import Path
from threading import Lock
from typing import Any

from .events import ObjectDetectionEvent

VEHICLE_CLASSES = ("bicycle", "car", "motorcycle", "bus", "truck")


def _utc_iso(value: datetime) -> str:
    if value.tzinfo is None:
        value = value.replace(tzinfo=timezone.utc)
    return value.astimezone(timezone.utc).isoformat(timespec="seconds")


class DetectionHistory:
    """Persist only timestamp, camera ID, class, and confidence."""

    def __init__(self, path: str | Path, retention_days: int = 30) -> None:
        if retention_days < 1:
            raise ValueError("retention_days must be at least 1")
        self.path = Path(path)
        self.retention_days = retention_days
        self.path.parent.mkdir(parents=True, exist_ok=True)
        self._lock = Lock()
        self._connection = sqlite3.connect(self.path, timeout=5.0, check_same_thread=False)
        self._connection.execute("PRAGMA busy_timeout = 5000")
        self._connection.execute(
            """CREATE TABLE IF NOT EXISTS detections (
                timestamp TEXT NOT NULL,
                camera_id TEXT NOT NULL,
                object_class TEXT NOT NULL,
                confidence REAL NOT NULL CHECK(confidence >= 0 AND confidence <= 1)
            )"""
        )
        self._connection.execute(
            "CREATE INDEX IF NOT EXISTS idx_detections_timestamp ON detections(timestamp)"
        )
        self._connection.execute(
            "CREATE INDEX IF NOT EXISTS idx_detections_camera_timestamp "
            "ON detections(camera_id, timestamp)"
        )
        self._connection.commit()
        self._healthy = True
        self.prune()

    @property
    def healthy(self) -> bool:
        with self._lock:
            return self._healthy

    def record(self, event: ObjectDetectionEvent) -> None:
        """Insert one event; the event model intentionally has no media fields."""
        try:
            with self._lock, self._connection:
                self._connection.execute(
                    "INSERT INTO detections (timestamp, camera_id, object_class, confidence) "
                    "VALUES (?, ?, ?, ?)",
                    (_utc_iso(datetime.fromisoformat(event.timestamp)), event.camera_id,
                     event.object_class, float(event.confidence)),
                )
                self._healthy = True
        except sqlite3.Error:
            with self._lock:
                self._healthy = False
            raise

    def prune(self, now: datetime | None = None) -> int:
        """Remove records older than the configured rolling retention window."""
        current = now or datetime.now(timezone.utc)
        cutoff = _utc_iso(current - timedelta(days=self.retention_days))
        try:
            with self._lock, self._connection:
                cursor = self._connection.execute(
                    "DELETE FROM detections WHERE timestamp < ?", (cutoff,)
                )
                deleted = cursor.rowcount
                self._healthy = True
                return deleted
        except sqlite3.Error:
            with self._lock:
                self._healthy = False
            raise

    def daily_counts(self, now: datetime | None = None) -> dict[str, int]:
        """Count person and vehicle events since local midnight."""
        local_now = now.astimezone() if now else datetime.now().astimezone()
        local_midnight = datetime.combine(local_now.date(), time.min, tzinfo=local_now.tzinfo)
        start = _utc_iso(local_midnight)
        placeholders = ",".join("?" for _ in VEHICLE_CLASSES)
        query = f"""SELECT
            COALESCE(SUM(CASE WHEN object_class = 'person' THEN 1 ELSE 0 END), 0),
            COALESCE(SUM(CASE WHEN object_class IN ({placeholders}) THEN 1 ELSE 0 END), 0)
            FROM detections WHERE timestamp >= ?"""
        try:
            with self._lock:
                row = self._connection.execute(query, (*VEHICLE_CLASSES, start)).fetchone()
            return {"person": int(row[0]), "vehicle": int(row[1])}
        except sqlite3.Error:
            with self._lock:
                self._healthy = False
            raise

    def latest(self) -> dict[str, Any] | None:
        try:
            with self._lock:
                row = self._connection.execute(
                    "SELECT timestamp, camera_id, object_class, confidence "
                    "FROM detections ORDER BY timestamp DESC LIMIT 1"
                ).fetchone()
            if row is None:
                return None
            return {
                "timestamp": row[0],
                "camera_id": row[1],
                "object_class": row[2],
                "confidence": float(row[3]),
            }
        except sqlite3.Error:
            with self._lock:
                self._healthy = False
            raise

    def recent(self, limit: int = 10) -> list[dict[str, Any]]:
        """Return a bounded list of metadata-only detection events, newest first."""
        limit = max(1, min(int(limit), 20))
        try:
            with self._lock:
                rows = self._connection.execute(
                    "SELECT timestamp, camera_id, object_class, confidence "
                    "FROM detections ORDER BY timestamp DESC LIMIT ?",
                    (limit,),
                ).fetchall()
            return [
                {
                    "timestamp": row[0],
                    "camera_id": row[1],
                    "object_class": row[2],
                    "confidence": float(row[3]),
                }
                for row in rows
            ]
        except sqlite3.Error:
            with self._lock:
                self._healthy = False
            raise

    def close(self) -> None:
        with self._lock:
            self._connection.close()
