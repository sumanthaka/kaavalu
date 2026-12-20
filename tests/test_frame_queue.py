from person_detection.frame_queue import LatestFrameQueue


def test_queue_keeps_only_latest_item() -> None:
    queue: LatestFrameQueue[int] = LatestFrameQueue()
    queue.put(1)
    queue.put(2)
    assert len(queue) == 1
    assert queue.get() == 2
    assert queue.get(timeout=0.01) is None


def test_closed_queue_discards_items() -> None:
    queue: LatestFrameQueue[int] = LatestFrameQueue()
    queue.close()
    queue.put(1)
    assert queue.get(timeout=0.01) is None

