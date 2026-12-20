"""A thread-safe queue that always retains only the newest item."""

from __future__ import annotations

from collections import deque
from threading import Condition
from typing import Generic, TypeVar

T = TypeVar("T")


class LatestFrameQueue(Generic[T]):
    """A bounded queue with capacity one; putting an item drops older items."""

    def __init__(self) -> None:
        self._items: deque[T] = deque(maxlen=1)
        self._condition = Condition()
        self._closed = False

    def put(self, item: T) -> None:
        with self._condition:
            if self._closed:
                return
            self._items.append(item)
            self._condition.notify()

    def get(self, timeout: float | None = None) -> T | None:
        with self._condition:
            if not self._items and not self._closed:
                self._condition.wait(timeout)
            if self._items:
                return self._items.pop()
            return None

    def close(self) -> None:
        with self._condition:
            self._closed = True
            self._condition.notify_all()

    @property
    def closed(self) -> bool:
        with self._condition:
            return self._closed

    def __len__(self) -> int:
        with self._condition:
            return len(self._items)

