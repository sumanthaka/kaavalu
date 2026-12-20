"""Cooldown-aware aggregate and object detection events."""

from __future__ import annotations

import time
from dataclasses import dataclass
from datetime import datetime, timezone
from typing import Callable

from .detection import ObjectDetection


@dataclass(frozen=True)
class DetectionEvent:
    camera_id: str
    person_count: int
    vehicle_count: int
    timestamp: float


@dataclass(frozen=True)
class ObjectDetectionEvent:
    """One detected object, as stored in the history."""

    camera_id: str
    object_class: str
    confidence: float
    timestamp: str


class EventHandler:
    """Calls a callback only when a camera is outside its event cooldown."""

    def __init__(self, cooldown_seconds: float = 10.0, clock: Callable[[], float] = time.monotonic) -> None:
        if cooldown_seconds < 0:
            raise ValueError("cooldown_seconds cannot be negative")
        self.cooldown_seconds = cooldown_seconds
        self.clock = clock
        self._last_event: dict[str, float] = {}

    def handle_detection(
        self,
        camera_id: str,
        detection: ObjectDetection,
        callback: Callable[[ObjectDetectionEvent], None],
    ) -> bool:
        """Emit the highest-priority detection after applying the camera cooldown."""
        now = self.clock()
        last = self._last_event.get(camera_id)
        if last is not None and now - last < self.cooldown_seconds:
            return False
        self._last_event[camera_id] = now
        event = ObjectDetectionEvent(
            camera_id=camera_id,
            object_class=detection.label,
            confidence=detection.confidence,
            timestamp=datetime.now(timezone.utc).isoformat(),
        )
        callback(event)
        return True

    def handle(
        self,
        camera_id: str,
        person_count: int,
        callback: Callable[[DetectionEvent], None],
        vehicle_count: int = 0,
    ) -> bool:
        if person_count < 0 or vehicle_count < 0:
            raise ValueError("detection counts cannot be negative")
        if person_count == 0 and vehicle_count == 0:
            return False
        now = self.clock()
        last = self._last_event.get(camera_id)
        if last is not None and now - last < self.cooldown_seconds:
            return False
        self._last_event[camera_id] = now
        callback(DetectionEvent(camera_id, person_count, vehicle_count, now))
        return True

