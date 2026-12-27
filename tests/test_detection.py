import sys
import types
from pathlib import Path

import pytest

from person_detection.detection import PersonDetector


def test_model_is_converted_for_openvino_once(monkeypatch, tmp_path):
    exports = []

    class YOLO:
        def __init__(self, path, task=None):
            self.path = Path(path)

        def export(self, **options):
            exports.append(options["format"])
            folder = self.path.with_name("yolo11n_openvino_model")
            folder.mkdir()
            (folder / "metadata.yaml").touch()

    monkeypatch.setitem(sys.modules, "ultralytics", types.SimpleNamespace(YOLO=YOLO))
    model = str(tmp_path / "yolo11n.pt")

    for _ in range(2):
        assert PersonDetector(model).model.path.name == "yolo11n_openvino_model"
    assert exports == ["openvino"]
    assert PersonDetector(model, runtime="pytorch").model.path.name == "yolo11n.pt"
    with pytest.raises(ValueError):
        PersonDetector(model, runtime="gpu")
