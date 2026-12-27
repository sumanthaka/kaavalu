"""Leaves out parked vehicles, which would otherwise be reported for as long as they stand there."""

from __future__ import annotations

from dataclasses import dataclass

from .detection import VEHICLES, ObjectDetection

Box = tuple[int, int, int, int]


@dataclass
class _Spot:
    box: Box
    first_seen: float
    last_seen: float


def overlap(a: Box, b: Box) -> float:
    """How much two boxes cover the same area, from 0 to 1."""
    width = min(a[2], b[2]) - max(a[0], b[0])
    height = min(a[3], b[3]) - max(a[1], b[1])
    if width <= 0 or height <= 0:
        return 0.0
    area = lambda box: (box[2] - box[0]) * (box[3] - box[1])  # noqa: E731
    return width * height / (area(a) + area(b) - width * height)


class ParkedVehicles:
    """One per camera. The vehicle type is ignored: YOLO may call the same car a truck."""

    PARKED_AFTER = 60.0  # seconds in one place
    FORGET_PARKED = 3600.0
    FORGET_PASSING = 30.0

    def __init__(self) -> None:
        self._spots: list[_Spot] = []

    def remove(self, detections: list[ObjectDetection], now: float) -> list[ObjectDetection]:
        """The detections without parked vehicles."""
        self._spots = [
            spot for spot in self._spots
            if now - spot.last_seen < (self.FORGET_PARKED if self._parked(spot) else self.FORGET_PASSING)
        ]
        kept = []
        for detection in detections:
            if detection.label in VEHICLES and self._is_parked(detection.box, now):
                continue
            kept.append(detection)
        return kept

    def _parked(self, spot: _Spot) -> bool:
        return spot.last_seen - spot.first_seen >= self.PARKED_AFTER

    def _is_parked(self, box: Box, now: float) -> bool:
        spot = max(self._spots, key=lambda spot: overlap(spot.box, box), default=None)
        if spot is None or overlap(spot.box, box) < 0.5:
            self._spots.append(_Spot(box, now, now))
            return False
        spot.last_seen = now
        return self._parked(spot)
