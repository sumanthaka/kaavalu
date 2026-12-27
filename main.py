"""Run person and vehicle detection on one or more video sources."""

from __future__ import annotations

import argparse
import logging
import os
import re
import signal
import sqlite3
import threading
import time
from datetime import datetime, timezone
from typing import NamedTuple
from urllib.parse import quote

import cv2

from person_detection.detection import PersonDetector, parse_classes
from person_detection.events import DetectionEvent, EventHandler, ObjectDetectionEvent
from person_detection.ffmpeg_source import FFmpegVideoSource, chip_works
from person_detection.frame_queue import LatestFrameQueue
from person_detection.history import DetectionHistory
from person_detection.parked import ParkedVehicles
from person_detection.telegram_alerts import (
    CameraHealthAlerts,
    TelegramAlerts,
    alert_timezone,
    parse_camera_names,
)
from person_detection.video_source import CameraWorker, OpenCVVideoSource, VideoSource


def make_telegram_alerts() -> TelegramAlerts | None:
    token = os.getenv("TELEGRAM_BOT_TOKEN", "").strip()
    chat_id = os.getenv("TELEGRAM_CHAT_ID", "").strip()
    if not token or not chat_id:
        logging.info("Telegram alerts disabled (TELEGRAM_BOT_TOKEN or TELEGRAM_CHAT_ID not set)")
        return None
    logging.info("Telegram alerts enabled")
    return TelegramAlerts(
        token,
        chat_id,
        camera_names=camera_names(),
        group_seconds=float(os.getenv("ALERT_GROUP_SECONDS", "180")),
        tz=alert_timezone(os.getenv("ALERT_TIMEZONE", "UTC")),
        watch_link=os.getenv("ALERT_WATCH_LINK", ""),
    )


def encode_snapshot(frame) -> bytes | None:
    """JPEG-encode a frame in memory for Telegram; it is never written to disk."""
    ok, buffer = cv2.imencode(".jpg", frame, [cv2.IMWRITE_JPEG_QUALITY, 85])
    return buffer.tobytes() if ok else None


def write_heartbeat(path: str) -> None:
    """Touch a heartbeat file so a host watchdog can tell the detector is alive."""
    try:
        with open(path, "w", encoding="utf-8") as handle:
            handle.write(datetime.now(timezone.utc).isoformat(timespec="seconds"))
    except OSError as error:
        logging.warning("Could not write heartbeat file (%s)", type(error).__name__)


def parse_args() -> argparse.Namespace:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument(
        "--source",
        "--camera",
        dest="sources",
        action="append",
        help="webcam index, local video path, or RTSP URL; repeat for multiple cameras",
    )
    parser.add_argument("--model", default=os.getenv("MODEL_PATH", "yolo11n.pt"), help="YOLO11 model path/name")
    parser.add_argument("--confidence", type=float, default=float(os.getenv("CONFIDENCE_THRESHOLD", "0.5")))
    parser.add_argument(
        "--cooldown",
        type=float,
        default=float(os.getenv("COOLDOWN_SECONDS", "10")),
        help="seconds between events per camera",
    )
    parser.add_argument(
        "--headless",
        action="store_true",
        default=os.getenv("HEADLESS", "false").lower() in {"1", "true", "yes"},
        help="run without opening an OpenCV window",
    )
    return parser.parse_args()


def parse_source(value: str) -> int | str:
    return int(value) if value.isdigit() else value


class Camera(NamedTuple):
    id: str
    channel: int
    name: str


def parse_cameras(raw: str) -> list[Camera]:
    """Parse CAMERAS, the one list of cameras shared with the app server.

    Format: `id:channel:name|...`, e.g. `gate:4:Outside Gate|sitout:3:Sitout`.
    The channel is the NVR channel number; the name is what people see.
    """
    cameras = []
    for item in raw.split("|"):
        if not item.strip():
            continue
        parts = [part.strip() for part in item.split(":", 2)]
        if len(parts) < 2 or not parts[1].isdigit():
            raise ValueError(f"CAMERAS entry {item!r} must look like id:channel:name")
        camera_id, channel = parts[0], int(parts[1])
        name = parts[2] if len(parts) == 3 and parts[2] else camera_id
        cameras.append(Camera(camera_id, channel, name))
    return cameras


def camera_names() -> dict[str, str]:
    """Display names for alerts: from CAMERAS, or the older CAMERA_NAMES."""
    cameras = parse_cameras(os.getenv("CAMERAS", ""))
    if cameras:
        return {camera.id: camera.name for camera in cameras}
    return parse_camera_names(os.getenv("CAMERA_NAMES", ""))


def nvr_stream_url(channel: int) -> str:
    """RTSP URL of an NVR channel's stream, built from NVR_HOST and the NVR login."""
    host = os.getenv("NVR_HOST", "").strip()
    user = os.getenv("NVR_ONVIF_USERNAME", "")
    password = os.getenv("NVR_ONVIF_PASSWORD", "")
    if not host or not user or not password:
        raise ValueError("CAMERAS needs NVR_HOST, NVR_ONVIF_USERNAME and NVR_ONVIF_PASSWORD")
    # Sub-stream (720p) by default: lighter on the CPU. DETECT_SUBTYPE=0 for main.
    subtype = os.getenv("DETECT_SUBTYPE", "1").strip() or "1"
    credentials = f"{quote(user, safe='')}:{quote(password, safe='')}"
    return f"rtsp://{credentials}@{host}:554/cam/realmonitor?channel={channel}&subtype={subtype}"


def configured_sources(args: argparse.Namespace) -> list[tuple[str, int | str]]:
    """Read CLI sources, the shared CAMERAS list, or pipe-delimited VIDEO_SOURCES."""
    cameras = parse_cameras(os.getenv("CAMERAS", "")) if not args.sources else []
    if cameras:
        camera_ids = [camera.id for camera in cameras]
        _check_camera_ids(camera_ids)
        return [(camera.id, nvr_stream_url(camera.channel)) for camera in cameras]

    if args.sources:
        raw_sources = args.sources
    else:
        raw_sources = [
            item.strip()
            for item in os.getenv("VIDEO_SOURCES", "").split("|")
            if item.strip()
        ]
        if not raw_sources:
            raw_sources = [os.getenv("VIDEO_SOURCE", "0")]

    configured_ids = [
        item.strip()
        for item in os.getenv("CAMERA_IDS", "").split("|")
        if item.strip()
    ]
    if configured_ids and len(configured_ids) != len(raw_sources):
        raise ValueError("CAMERA_IDS must contain one ID for each VIDEO_SOURCES entry")

    if configured_ids:
        camera_ids = configured_ids
    elif len(raw_sources) == 1:
        default_id = f"source-{raw_sources[0]}" if raw_sources[0].isdigit() else "camera-1"
        camera_ids = [os.getenv("CAMERA_ID", default_id)]
    else:
        camera_ids = [f"camera-{index}" for index in range(1, len(raw_sources) + 1)]

    _check_camera_ids(camera_ids)
    return [(camera_id, parse_source(source)) for camera_id, source in zip(camera_ids, raw_sources)]


def _check_camera_ids(camera_ids: list[str]) -> None:
    if any(not re.fullmatch(r"[a-z0-9][a-z0-9_-]{0,63}", camera_id) for camera_id in camera_ids):
        raise ValueError("Camera IDs must use lowercase letters, numbers, underscores, or hyphens")
    if len(set(camera_ids)) != len(camera_ids):
        raise ValueError("Camera IDs must be unique")


def graphics_chip() -> str | None:
    """The device that decodes video, or None to use the CPU (none found, or VIDEO_DECODER=cpu)."""
    # TODO: VIDEO_DECODER=nvidia, decoding with NVDEC (ffmpeg -hwaccel cuda).
    decoder = os.getenv("VIDEO_DECODER", "").strip().lower() or "auto"
    if decoder not in {"auto", "cpu"}:
        raise ValueError("VIDEO_DECODER must be auto or cpu")
    device = os.getenv("VAAPI_DEVICE", "").strip() or "/dev/dri/renderD128"
    if decoder == "cpu" or not os.path.exists(device):
        return None
    if chip_works(device):
        return device
    logging.warning("The graphics chip can't be used for video; using the CPU")
    return None


def make_video_source(source: int | str, chip: str | None) -> VideoSource:
    """ffmpeg reads cameras; OpenCV reads webcams and video files."""
    if str(source).lower().startswith(("rtsp://", "rtsps://")):
        return FFmpegVideoSource(str(source), vaapi_device=chip)
    return OpenCVVideoSource(source)


def log_event(event: DetectionEvent) -> None:
    logging.info(
        "detection event: camera=%s people=%d vehicles=%d",
        event.camera_id,
        event.person_count,
        event.vehicle_count,
    )


def log_object_event(event: ObjectDetectionEvent) -> None:
    logging.info(
        "detection event: camera=%s class=%s confidence=%.3f timestamp=%s",
        event.camera_id,
        event.object_class,
        event.confidence,
        event.timestamp,
    )


def main() -> int:
    args = parse_args()
    logging.basicConfig(level=logging.INFO, format="%(asctime)s %(levelname)s %(message)s")
    stop = threading.Event()
    signal.signal(signal.SIGINT, lambda *_: stop.set())
    signal.signal(signal.SIGTERM, lambda *_: stop.set())

    try:
        chip = graphics_chip()
        source_configs = [
            (camera_id, make_video_source(source, chip)) for camera_id, source in configured_sources(args)
        ]
    except ValueError as error:
        logging.error("Invalid camera configuration: %s", error)
        return 2

    try:
        history = DetectionHistory(
            os.getenv("DETECTION_DB_PATH", "/data/detections.sqlite3"),
            retention_days=int(os.getenv("DETECTION_RETENTION_DAYS", "30")),
        )
    except (OSError, sqlite3.Error, ValueError) as error:
        logging.error(
            "Could not initialize metadata history (%s); check the detector data volume and retention setting",
            type(error).__name__,
        )
        return 1

    health_stale_after_seconds = float(os.getenv("CAMERA_HEALTH_TIMEOUT_SECONDS", "15"))
    cameras = []
    for camera_id, source in source_configs:
        frames: LatestFrameQueue = LatestFrameQueue()
        worker = CameraWorker(
            camera_id,
            source,
            frames,
            # ffmpeg already sends one frame a second; limiting it again would drop some.
            sample_interval=0.0 if isinstance(source, FFmpegVideoSource) else 1.0,
            health_stale_after_seconds=health_stale_after_seconds,
        )
        cameras.append((camera_id, worker, frames))
    events = EventHandler(args.cooldown)
    telegram = make_telegram_alerts()
    camera_health_alerts = CameraHealthAlerts(
        telegram, offline_after_seconds=float(os.getenv("CAMERA_OFFLINE_ALERT_SECONDS", "300"))
    ) if telegram is not None else None
    heartbeat_file = os.getenv("HEARTBEAT_FILE", "/data/heartbeat")
    classes = parse_classes(os.getenv("DETECT_CLASSES", ""))
    try:
        detector = PersonDetector(
            args.model,
            args.confidence,
            device="cpu",
            runtime=os.getenv("DETECTION_RUNTIME", "openvino"),
            classes=classes,
        )
        for camera_id, worker, _ in cameras:
            worker.start()
            logging.info("Started camera %s", camera_id)
        logging.info(
            "Running %d camera(s) in %s mode. Press Ctrl+C to stop.",
            len(cameras),
            "headless" if args.headless else "preview",
        )
        parked = {camera_id: ParkedVehicles() for camera_id, _, _ in cameras}
        processed_counts = {camera_id: 0 for camera_id, _, _ in cameras}
        status_interval = 24 * 60 * 60.0
        next_status = time.monotonic() + status_interval
        heartbeat_interval = max(1.0, float(os.getenv("HEARTBEAT_INTERVAL_SECONDS", "60")))
        next_heartbeat = 0.0
        next_retention_cleanup = time.monotonic() + 24 * 60 * 60.0
        next_health_check = time.monotonic() + 30.0
        while not stop.is_set():
            had_frame = False
            for camera_id, _, frames in cameras:
                frame = frames.get(timeout=0)
                if frame is None:
                    continue
                had_frame = True
                detections = parked[camera_id].remove(detector.detect(frame), time.monotonic())
                processed_counts[camera_id] += 1
                if detections:
                    # One event per frame: the class listed first in DETECT_CLASSES wins.
                    detection = min(detections, key=lambda item: (classes.index(item.label), -item.confidence))
                    if telegram is not None:
                        telegram.observe(
                            camera_id,
                            [item.label for item in detections],
                            datetime.now(timezone.utc),
                            lambda frame=frame, detections=detections: encode_snapshot(
                                detector.annotate(frame, detections)
                            ),
                        )
                    def deliver(event: ObjectDetectionEvent) -> None:
                        log_object_event(event)
                        try:
                            history.record(event)
                        except (OSError, sqlite3.Error, ValueError) as error:
                            logging.error(
                                "Could not persist detection metadata (%s); continuing",
                                type(error).__name__,
                            )

                    callback = deliver
                    events.handle_detection(camera_id, detection, callback)
                if not args.headless:
                    cv2.imshow(f"person detection: {camera_id}", detector.annotate(frame, detections))
            if all(frames.closed and len(frames) == 0 for _, _, frames in cameras):
                stop.set()
            elif not had_frame:
                stop.wait(0.01)
            now = time.monotonic()
            if now >= next_heartbeat:
                write_heartbeat(heartbeat_file)
                next_heartbeat = time.monotonic() + heartbeat_interval
            if telegram is not None:
                telegram.tick()
            if camera_health_alerts is not None and now >= next_health_check:
                for camera_id, worker, _ in cameras:
                    camera_health_alerts.update(camera_id, bool(worker.health.snapshot()["online"]))
                next_health_check = now + 10.0
            if now >= next_retention_cleanup:
                try:
                    history.prune()
                except sqlite3.Error:
                    logging.error("Detection history retention cleanup failed; check available disk space")
                next_retention_cleanup = time.monotonic() + 24 * 60 * 60.0
            if now >= next_status:
                for camera_id, count in processed_counts.items():
                    logging.info("analysis status: camera=%s frames_processed_last_24h=%d", camera_id, count)
                processed_counts = {camera_id: 0 for camera_id, _, _ in cameras}
                next_status = now + status_interval
            if not args.headless:
                # waitKeyEx is more reliable across OpenCV backends; q/Q and Esc stop the preview.
                key = cv2.waitKeyEx(10) & 0xFF
                if key in (ord("q"), ord("Q"), 27):
                    stop.set()
    except KeyboardInterrupt:
        stop.set()
    finally:
        for _, worker, _ in cameras:
            try:
                worker.stop()
            except Exception as error:
                logging.warning("Could not stop camera worker cleanly (%s)", type(error).__name__)
        if telegram is not None:
            telegram.close()
        history.close()
        if not args.headless:
            cv2.destroyAllWindows()
    return 0


if __name__ == "__main__":
    raise SystemExit(main())

