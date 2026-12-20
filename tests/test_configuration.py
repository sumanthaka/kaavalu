from argparse import Namespace

from main import camera_names, configured_sources


def test_default_camera_id_does_not_copy_credentials_from_stream_url(monkeypatch) -> None:
    monkeypatch.setenv(
        "VIDEO_SOURCES",
        "rtsps://user:private-password@192.168.1.34:554/live?channel=1",
    )
    monkeypatch.delenv("CAMERA_IDS", raising=False)
    monkeypatch.delenv("CAMERA_ID", raising=False)

    configured = configured_sources(Namespace(sources=None))

    assert configured[0][0] == "camera-1"
    assert configured[0][0] not in configured[0][1]


def test_configured_camera_ids_must_be_unique_and_safe(monkeypatch) -> None:
    monkeypatch.setenv("VIDEO_SOURCES", "rtsp://camera-1|rtsp://camera-2")
    monkeypatch.setenv("CAMERA_IDS", "gate|gate")

    try:
        configured_sources(Namespace(sources=None))
    except ValueError as error:
        assert "unique" in str(error)
    else:
        raise AssertionError("duplicate camera IDs should be rejected")


def test_cameras_list_builds_nvr_streams(monkeypatch):
    monkeypatch.setenv("CAMERAS", "gate:4:Outside Gate|sitout:3")
    monkeypatch.setenv("NVR_HOST", "192.168.1.50")
    monkeypatch.setenv("NVR_ONVIF_USERNAME", "admin")
    monkeypatch.setenv("NVR_ONVIF_PASSWORD", "p@ss:word")
    monkeypatch.delenv("DETECT_SUBTYPE", raising=False)

    configured = configured_sources(Namespace(sources=None))

    assert configured == [
        ("gate", "rtsp://admin:p%40ss%3Aword@192.168.1.50:554/cam/realmonitor?channel=4&subtype=1"),
        ("sitout", "rtsp://admin:p%40ss%3Aword@192.168.1.50:554/cam/realmonitor?channel=3&subtype=1"),
    ]
    assert camera_names() == {"gate": "Outside Gate", "sitout": "sitout"}
