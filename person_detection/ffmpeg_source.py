"""Reads a network camera with ffmpeg, on the graphics chip (VA-API) when there is one."""

from __future__ import annotations

import logging
import re
import subprocess
import threading

import cv2
import numpy as np

from .video_source import VideoSource

logger = logging.getLogger(__name__)

READ_TIMEOUT_SECONDS = 20.0


def chip_works(device: str) -> bool:
    """Whether ffmpeg can use this graphics chip. No camera is involved."""
    test = ["ffmpeg", "-nostdin", "-loglevel", "quiet", "-init_hw_device", f"vaapi=chip:{device}",
            "-f", "lavfi", "-i", "nullsrc", "-frames:v", "1", "-f", "null", "-"]
    try:
        return subprocess.run(test, timeout=20).returncode == 0
    except (OSError, subprocess.TimeoutExpired):
        return False


class FFmpegVideoSource(VideoSource):
    """Returns one frame a second, so use it with `sample_interval=0`."""

    reconnectable = True

    def __init__(self, url: str, vaapi_device: str | None = None) -> None:
        self.url = url
        self.vaapi_device = vaapi_device
        self._process: subprocess.Popen[bytes] | None = None
        self._width = self._height = 0

    def command(self) -> list[str]:
        decoder, download = [], ""
        if self.vaapi_device:
            decoder = ["-hwaccel", "vaapi", "-hwaccel_device", self.vaapi_device, "-hwaccel_output_format", "vaapi"]
            download = "hwdownload,format=nv12,"
        one_a_second = "select='isnan(prev_selected_t)+gte(t-prev_selected_t,1)'"
        return [
            "ffmpeg", "-nostdin", "-loglevel", "quiet", *decoder,
            "-f", "concat", "-safe", "0", "-protocol_whitelist", "pipe,file,rtsp,rtp,tcp,udp", "-i", "pipe:0",
            "-map", "0:v:0", "-vf", f"{one_a_second},{download}format=yuv420p", "-fps_mode", "passthrough",
            "-f", "yuv4mpegpipe", "pipe:1",
        ]

    def open(self) -> None:
        self.close()
        self._process = subprocess.Popen(
            self.command(), stdin=subprocess.PIPE, stdout=subprocess.PIPE, stderr=subprocess.DEVNULL
        )
        # The URL holds the NVR login, so it goes in on stdin: command lines are visible to everyone.
        playlist = f"ffconcat version 1.0\nfile '{self.url}'\n"
        if self.url.startswith("rtsp"):
            playlist += "option rtsp_transport tcp\noption timeout 15000000\n"
        try:
            self._process.stdin.write(playlist.encode())
            self._process.stdin.close()
        except OSError:
            pass  # ffmpeg has already stopped; there is no header then
        header = re.match(rb"YUV4MPEG2 W(\d+) H(\d+) ", self._read_with_timeout(lambda out: out.readline()))
        if not header:
            self.close()
            raise RuntimeError("no video from ffmpeg")
        self._width, self._height = int(header[1]), int(header[2])

    def _read_with_timeout(self, read) -> bytes:
        """Stop an ffmpeg that hangs, so a camera can't go silent unnoticed."""
        timer = threading.Timer(READ_TIMEOUT_SECONDS, self._process.kill)
        timer.start()
        try:
            return read(self._process.stdout)
        finally:
            timer.cancel()

    def read(self) -> np.ndarray | None:
        size = len(b"FRAME\n") + self._width * self._height * 3 // 2
        data = self._read_with_timeout(lambda out: out.read(size))
        if len(data) < size:
            return None
        frame = np.frombuffer(data, np.uint8, offset=len(b"FRAME\n"))
        return cv2.cvtColor(frame.reshape(-1, self._width), cv2.COLOR_YUV2BGR_I420)

    def reconnect(self) -> bool:
        try:
            self.open()
        except RuntimeError:
            logger.warning("Could not reconnect video source; retrying")
            return False
        logger.info("Video source reconnected")
        return True

    def close(self) -> None:
        if self._process is None:
            return
        self._process.terminate()  # lets ffmpeg end its NVR session
        try:
            self._process.wait(timeout=2)
        except subprocess.TimeoutExpired:
            self._process.kill()
        self._process = None
