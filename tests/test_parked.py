from person_detection.detection import ObjectDetection
from person_detection.parked import ParkedVehicles

SPOT = (100, 100, 300, 200)


def see(parked, second, label="car", box=SPOT):
    return len(parked.remove([ObjectDetection(label, 0.6, box)], second))


def test_vehicle_counts_until_it_has_parked():
    parked = ParkedVehicles()
    seen = [see(parked, second, "car" if second % 2 else "motorcycle") for second in range(0, 100, 5)]
    assert seen == [1] * 12 + [0] * 8
    assert see(parked, 2000) == 0  # YOLO lost sight of it for half an hour
    assert see(parked, 2000, "person") == 1
    assert see(parked, 2001, box=(400, 100, 600, 200)) == 1  # another car
    assert see(parked, 9000) == 1  # long gone


def test_vehicles_passing_the_same_place_are_not_parked():
    parked = ParkedVehicles()
    assert [see(parked, second) for second in (0, 1, 60, 61, 120, 121)] == [1] * 6
