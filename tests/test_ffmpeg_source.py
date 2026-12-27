import sys

import pytest

from main import graphics_chip, make_video_source
from person_detection.ffmpeg_source import FFmpegVideoSource
from person_detection.video_source import OpenCVVideoSource

URL = "rtsp://admin:s3cret%40@192.168.1.50:554/cam/realmonitor?channel=4&subtype=1"

# Stands in for ffmpeg: sends a black and a white 4x2 frame, then stops or hangs.
FAKE = r"""
import sys, time
mode, playlist, out = sys.argv[1], sys.stdin.read(), sys.stdout.buffer
if mode == "fail" or "rtsp://admin" not in playlist:
    sys.exit(1)
out.write(b"YUV4MPEG2 W4 H2 F25:1 Ip A1:1 C420jpeg\n")
for level in (16, 235):
    out.write(b"FRAME\n" + bytes([level]) * 8 + bytes([128]) * 4)
out.flush()
time.sleep(60 if mode == "hang" else 0)
"""


def camera(monkeypatch, mode="ok"):
    monkeypatch.setattr(FFmpegVideoSource, "command", lambda self: [sys.executable, "-c", FAKE, mode])
    return FFmpegVideoSource(URL)


def test_reads_frames_until_the_stream_ends(monkeypatch):
    video = camera(monkeypatch)
    video.open()
    black, white = video.read(), video.read()
    assert black.shape == (2, 4, 3) and black.max() <= 2 and white.min() >= 253
    assert video.read() is None
    video.close()


def test_unreachable_camera_can_be_retried(monkeypatch):
    video = camera(monkeypatch, mode="fail")
    with pytest.raises(RuntimeError):
        video.open()
    assert video.reconnect() is False


def test_a_hung_ffmpeg_is_stopped(monkeypatch):
    monkeypatch.setattr("person_detection.ffmpeg_source.READ_TIMEOUT_SECONDS", 3)
    video = camera(monkeypatch, mode="hang")
    video.open()
    video.read(), video.read()
    assert video.read() is None
    video.close()


def test_login_is_not_on_the_command_line():
    for device in (None, "/dev/dri/renderD128"):
        assert "s3cret" not in " ".join(FFmpegVideoSource(URL, device).command())


def test_picks_the_graphics_chip_if_it_works(monkeypatch, tmp_path):
    chip = tmp_path / "renderD128"
    monkeypatch.setenv("VAAPI_DEVICE", str(chip))
    monkeypatch.delenv("VIDEO_DECODER", raising=False)
    monkeypatch.setattr("main.chip_works", lambda device: True)
    assert graphics_chip() is None
    chip.touch()
    assert graphics_chip() == str(chip)
    monkeypatch.setattr("main.chip_works", lambda device: False)
    assert graphics_chip() is None
    monkeypatch.setattr("main.chip_works", lambda device: True)
    monkeypatch.setenv("VIDEO_DECODER", "cpu")
    assert graphics_chip() is None


def test_ffmpeg_reads_cameras_and_opencv_reads_webcams():
    assert isinstance(make_video_source(URL, None), FFmpegVideoSource)
    assert isinstance(make_video_source(0, None), OpenCVVideoSource)
