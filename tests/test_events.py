from person_detection.detection import ObjectDetection
from person_detection.events import EventHandler


def test_event_handler_applies_per_camera_cooldown() -> None:
    now = [100.0]
    events = []
    handler = EventHandler(10.0, clock=lambda: now[0])

    assert handler.handle("a", 1, events.append)
    assert not handler.handle("a", 1, events.append)
    assert handler.handle("b", 1, events.append)
    now[0] += 10.0
    assert handler.handle("a", 2, events.append)
    assert len(events) == 3
    assert events[-1].vehicle_count == 0


def test_vehicle_only_detection_creates_event() -> None:
    events = []
    handler = EventHandler(10.0, clock=lambda: 100.0)

    assert handler.handle("a", 0, events.append, vehicle_count=2)
    assert events[0].vehicle_count == 2


def test_object_detection_event_obeys_cooldown() -> None:
    now = [100.0]
    events = []
    handler = EventHandler(10.0, clock=lambda: now[0])
    detection = ObjectDetection("car", 0.87, (1, 2, 3, 4))

    assert handler.handle_detection("camera-1", detection, events.append)
    assert not handler.handle_detection("camera-1", detection, events.append)
    assert events[0].camera_id == "camera-1"
    assert events[0].object_class == "car"
    assert events[0].confidence == 0.87

