import importlib.util
import threading
import urllib.error
from http.server import BaseHTTPRequestHandler, HTTPServer
from pathlib import Path

import pytest

from main import parse_cameras

spec = importlib.util.spec_from_file_location("kaavalu_setup", Path(__file__).parents[1] / "tools/setup.py")
setup = importlib.util.module_from_spec(spec)
spec.loader.exec_module(setup)


@pytest.fixture
def nvr():
    """Asks for a digest login with a new nonce each time; accepts only the user "good"."""
    logins = []

    class Handler(BaseHTTPRequestHandler):
        def do_GET(self) -> None:
            login = self.headers.get("Authorization")
            if login:
                logins.append(login)
            if login and 'username="good"' in login:
                self.send_response(200)
                self.end_headers()
                self.wfile.write(b"table.ChannelTitle[0].Name=Front Gate\r\ntable.ChannelTitle[1].Name=\r\n")
                return
            self.send_response(401)
            self.send_header("WWW-Authenticate", f'Digest realm="nvr", qop="auth", nonce="{len(logins)}"')
            self.end_headers()

        def log_message(self, *args) -> None:
            pass

    server = HTTPServer(("127.0.0.1", 0), Handler)
    threading.Thread(target=server.serve_forever, daemon=True).start()
    yield f"http://127.0.0.1:{server.server_port}", logins
    server.shutdown()
    server.server_close()


def test_reads_camera_names_from_the_nvr(nvr) -> None:
    base, _ = nvr
    assert setup.parse_channels(setup.nvr_get(base, "good", "x", "/titles")) == [(1, "Front Gate"), (2, "Camera 2")]


def test_wrong_password_is_tried_only_once(nvr) -> None:
    base, logins = nvr
    with pytest.raises(urllib.error.HTTPError) as error:
        setup.nvr_get(base, "bad", "x", "/titles")
    assert error.value.code == 401
    assert len(logins) == 1


def test_camera_list_is_readable_by_the_detector() -> None:
    value = setup.cameras_value([(1, "Front Gate"), (3, "Front  gate"), (4, "ಗೇಟ್"), (5, "A|B: back")])
    cameras = parse_cameras(value)
    assert [camera.id for camera in cameras] == ["front-gate", "front-gate-3", "camera-4", "a-b-back"]
    assert [camera.channel for camera in cameras] == [1, 3, 4, 5]
    assert cameras[3].name == "A B: back"


def test_pick_channels() -> None:
    assert setup.pick_channels("", [1, 2]) == [1, 2]
    assert setup.pick_channels("2, 1 2", [1, 2]) == [2, 1]
    with pytest.raises(ValueError):
        setup.pick_channels("9", [1, 2])


def test_find_chat_prefers_the_group() -> None:
    updates = [
        {"my_chat_member": {"chat": {"id": -5, "type": "group", "title": "Home"}}},
        {"message": {"chat": {"id": 7, "type": "private", "first_name": "A"}}},
    ]
    assert setup.find_chat(updates)["id"] == -5
    assert setup.find_chat([]) is None
