"""YOLO object detection and frame annotation."""

from __future__ import annotations

from collections.abc import Sequence
from dataclasses import dataclass
from pathlib import Path

import cv2
import numpy as np

VEHICLES = ("bicycle", "car", "motorcycle", "bus", "truck")
DEFAULT_CLASSES = ("person", *VEHICLES)


def parse_classes(raw: str) -> list[str]:
    """Parse DETECT_CLASSES, e.g. `person,car,dog`. Empty means people and vehicles."""
    return [name.strip().lower() for name in raw.split(",") if name.strip()] or list(DEFAULT_CLASSES)


@dataclass(frozen=True)
class ObjectDetection:
    label: str
    confidence: float
    box: tuple[int, int, int, int]


PersonDetection = ObjectDetection  # Backwards-compatible name for callers using the original API.


class PersonDetector:
    """YOLO wrapper that reports only the chosen classes."""

    def __init__(
        self, model_path: str = "yolo11n.pt", confidence: float = 0.5, device: str = "cpu", runtime: str = "openvino",
        classes: Sequence[str] = DEFAULT_CLASSES,
    ) -> None:
        if not 0.0 <= confidence <= 1.0:
            raise ValueError("confidence must be between 0 and 1")
        from ultralytics import YOLO

        self.confidence = confidence
        if runtime == "openvino":
            # Same detections as PyTorch for far less CPU. Converted once, next to the .pt file.
            converted = Path(model_path).with_name(f"{Path(model_path).stem}_openvino_model")
            if not (converted / "metadata.yaml").exists():  # written last
                YOLO(model_path).export(format="openvino", dynamic=True)
            self.model = YOLO(str(converted), task="detect")
        elif runtime == "pytorch":
            # TODO: run on an NVIDIA card (device="cuda"); the Docker image has CPU-only PyTorch.
            self.model = YOLO(model_path)
        else:
            raise ValueError("DETECTION_RUNTIME must be openvino or pytorch")
        self.device = device
        ids = {name: class_id for class_id, name in self.model.names.items()}
        unknown = [name for name in classes if name not in ids]
        if unknown:
            raise ValueError(f"DETECT_CLASSES: the model has no {', '.join(unknown)}; it knows {', '.join(ids)}")
        self.labels = {ids[name]: name for name in classes}

    def detect(self, frame: np.ndarray) -> list[ObjectDetection]:
        results = self.model.predict(
            source=frame,
            conf=self.confidence,
            classes=list(self.labels),
            device=self.device,
            verbose=False,
        )
        detections: list[ObjectDetection] = []
        boxes = results[0].boxes if results else None
        if boxes is None:
            return detections
        for xyxy, confidence, class_id in zip(
            boxes.xyxy.cpu().tolist(), boxes.conf.cpu().tolist(), boxes.cls.cpu().tolist()
        ):
            x1, y1, x2, y2 = (int(value) for value in xyxy)
            detections.append(ObjectDetection(self.labels[int(class_id)], float(confidence), (x1, y1, x2, y2)))
        return detections

    @staticmethod
    def annotate(frame: np.ndarray, detections: list[ObjectDetection]) -> np.ndarray:
        annotated = frame.copy()
        for detection in detections:
            x1, y1, x2, y2 = detection.box
            color = (0, 220, 0) if detection.label == "person" else (0, 165, 255)
            cv2.rectangle(annotated, (x1, y1), (x2, y2), color, 2)
            cv2.putText(
                annotated,
                f"{detection.label} {detection.confidence:.2f}",
                (x1, max(20, y1 - 8)),
                cv2.FONT_HERSHEY_SIMPLEX,
                0.55,
                color,
                2,
            )
        return annotated

