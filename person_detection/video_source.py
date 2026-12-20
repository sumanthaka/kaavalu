"""Video-source abstractions and the webcam/RTSP-ready capture worker."""

from __future__ import annotations

import logging
import threading
import time
from abc import ABC, abstractmethod

import cv2
import numpy as np

from .frame_queue import LatestFrameQueue
from .health import CameraHealth

logger = logging.getLogger(__name__)


class VideoSource(ABC):
    """Interface implemented by webcam, file, and future stream sources."""

    @abstractmethod
    def open(self) -> None: ...

    @abstractmethod
    def read(self) -> np.ndarray | None: ...

    @abstractmethod
    def close(self) -> None: ...

    @property
    @abstractmethod
    def reconnectable(self) -> bool: ...

    @abstractmethod
    def reconnect(self) -> bool: ...


class OpenCVVideoSource(VideoSource):
    """OpenCV source accepting a webcam index, file path, or RTSP URL."""

    def __init__(self, source: int | str = 0) -> None:
        self.source = source
        self._capture: cv2.VideoCapture | None = None
        self._file_frame_delay = 0.0
        self._next_file_frame = 0.0

    @property
    def reconnectable(self) -> bool:
        return isinstance(self.source, int) or str(self.source).lower().startswith(("rtsp://", "rtsps://"))

    def open(self) -> None:
        self._capture = cv2.VideoCapture(self.source)
        if not self._capture.isOpened():
            self.close()
            raise RuntimeError("Could not open video source")
        if not self.reconnectable:
            fps = self._capture.get(cv2.CAP_PROP_FPS)
            self._file_frame_delay = 1.0 / fps if fps and fps > 0 else 0.0
            self._next_file_frame = 0.0

    def read(self) -> np.ndarray | None:
        if self._capture is None:
            raise RuntimeError("Video source is not open")
        if self._file_frame_delay:
            delay = self._next_file_frame - time.monotonic()
            if delay > 0:
                time.sleep(delay)
        ok, frame = self._capture.read()
        if ok and self._file_frame_delay:
            self._next_file_frame = time.monotonic() + self._file_frame_delay
        return frame if ok else None

    def reconnect(self) -> bool:
        if not self.reconnectable:
            return False
        self.close()
        try:
            self.open()
        except Exception:
            logger.warning("Could not reconnect video source; retrying")
            return False
        logger.info("Video source reconnected")
        return True

    def close(self) -> None:
        if self._capture is not None:
            self._capture.release()
            self._capture = None


class CameraWorker:
    """Continuously reads a source and publishes at most one frame per second."""

    def __init__(
        self,
        camera_id: str,
        source: VideoSource,
        frames: LatestFrameQueue[np.ndarray],
        sample_interval: float = 1.0,
        health_stale_after_seconds: float = 15.0,
    ) -> None:
        self.camera_id = camera_id
        self.source = source
        self.frames = frames
        self.sample_interval = sample_interval
        self.health = CameraHealth(health_stale_after_seconds)
        self._stop = threading.Event()
        self._thread: threading.Thread | None = None

    def start(self) -> None:
        self._thread = threading.Thread(target=self._run, name=f"camera-{self.camera_id}", daemon=True)
        self._thread.start()

    def stop(self) -> None:
        self._stop.set()
        if self._thread is not None:
            self._thread.join(timeout=3)
        self.source.close()
        self.frames.close()

    def _run(self) -> None:
        next_sample = 0.0
        try:
            while not self._stop.is_set():
                try:
                    self.source.open()
                    logger.info("Opened video source for camera %s", self.camera_id)
                    break
                except Exception as error:
                    self.health.record_failure()
                    if not self.source.reconnectable:
                        logger.error(
                            "Could not open camera %s (%s); check its local stream configuration",
                            self.camera_id,
                            type(error).__name__,
                        )
                        return
                    logger.warning(
                        "Could not open camera %s (%s); retrying in 2 seconds",
                        self.camera_id,
                        type(error).__name__,
                    )
                    self._stop.wait(2.0)
            while not self._stop.is_set():
                try:
                    frame = self.source.read()
                except Exception as error:
                    logger.warning(
                        "Camera %s read failed (%s); reconnecting",
                        self.camera_id,
                        type(error).__name__,
                    )
                    frame = None
                if frame is None:
                    self.health.record_failure()
                    if not self.source.reconnectable:
                        logger.info("Video source for camera %s reached its end", self.camera_id)
                        break
                    logger.warning("Lost video source for camera %s; reconnecting", self.camera_id)
                    while not self._stop.is_set():
                        self._stop.wait(2.0)
                        if self._stop.is_set() or self.source.reconnect():
                            if not self._stop.is_set():
                                logger.info("Reconnected camera %s", self.camera_id)
                            break
                    continue
                self.health.record_success()
                now = time.monotonic()
                if now >= next_sample:
                    self.frames.put(frame)
                    next_sample = now + self.sample_interval
        except Exception as error:
            self.health.record_failure()
            logger.error(
                "Camera worker %s stopped (%s); check stream reachability and restart the detector if needed",
                self.camera_id,
                type(error).__name__,
            )
        finally:
            self.source.close()
            self.frames.close()

