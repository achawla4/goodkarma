import json
from copy import deepcopy
from pathlib import Path
from threading import Lock
from typing import Any

from .config import STATE_PATH


class JsonStore:
    def __init__(self, path: Path = STATE_PATH) -> None:
        self.path = path
        self._lock = Lock()
        self.path.parent.mkdir(parents=True, exist_ok=True)
        if not self.path.exists():
            self.write(self.empty_state())

    @staticmethod
    def empty_state() -> dict[str, Any]:
        return {
            "devices": {},
            "tasks": {},
            "results": {},
            "rounds": {
                "round_0001": {
                    "round_id": "round_0001",
                    "status": "active",
                    "description": "Initial Lava Play Ultra four-device lab",
                }
            },
            "aggregates": [],
        }

    def read(self) -> dict[str, Any]:
        with self._lock:
            with self.path.open("r", encoding="utf-8") as handle:
                return json.load(handle)

    def write(self, state: dict[str, Any]) -> None:
        with self._lock:
            temp_path = self.path.with_suffix(".tmp")
            with temp_path.open("w", encoding="utf-8") as handle:
                json.dump(state, handle, indent=2, sort_keys=True)
            temp_path.replace(self.path)

    def update(self, mutator):
        with self._lock:
            with self.path.open("r", encoding="utf-8") as handle:
                state = json.load(handle)
            result = mutator(state)
            temp_path = self.path.with_suffix(".tmp")
            with temp_path.open("w", encoding="utf-8") as handle:
                json.dump(state, handle, indent=2, sort_keys=True)
            temp_path.replace(self.path)
            return deepcopy(result)
