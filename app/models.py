from dataclasses import dataclass, field
from datetime import datetime, timezone
from typing import Any
from uuid import uuid4


def utc_now() -> str:
    return datetime.now(timezone.utc).isoformat()


def new_id(prefix: str) -> str:
    return f"{prefix}_{uuid4().hex[:12]}"


@dataclass
class DeviceProfile:
    name: str
    device_class: str = "B0"
    ram_mb: int = 6144
    battery_mah: int = 5000
    thermal_profile: str = "stable"
    runtime: str = "android-placeholder"
    app_version: str = "0.1.0"
    wifi_only: bool = True
    charging_only: bool = True

    @classmethod
    def from_payload(cls, payload: dict[str, Any]) -> "DeviceProfile":
        return cls(
            name=str(payload.get("name") or "Lava Play Ultra"),
            device_class=str(payload.get("device_class") or "B0"),
            ram_mb=int(payload.get("ram_mb") or 6144),
            battery_mah=int(payload.get("battery_mah") or 5000),
            thermal_profile=str(payload.get("thermal_profile") or "stable"),
            runtime=str(payload.get("runtime") or "android-placeholder"),
            app_version=str(payload.get("app_version") or "0.1.0"),
            wifi_only=bool(payload.get("wifi_only", True)),
            charging_only=bool(payload.get("charging_only", True)),
        )


@dataclass
class TaskSpec:
    task_type: str = "adapter_simulation"
    profile: str = "quick"
    device_class: str = "B0"
    expected_runtime_seconds: int = 120
    target_duration_ms: int = 30_000
    min_ram_mb: int = 1024
    max_steps: int = 100_000_000
    batch_size: int = 4
    learning_rate: float = 0.0001
    artifact_id: str = "toy_adapter_v1"
    dataset_shard_id: str = "shard_demo"
    payload: dict[str, Any] = field(default_factory=dict)

    def to_dict(self) -> dict[str, Any]:
        return {
            "task_type": self.task_type,
            "profile": self.profile,
            "device_class": self.device_class,
            "expected_runtime_seconds": self.expected_runtime_seconds,
            "target_duration_ms": self.target_duration_ms,
            "min_ram_mb": self.min_ram_mb,
            "max_steps": self.max_steps,
            "batch_size": self.batch_size,
            "learning_rate": self.learning_rate,
            "artifact_id": self.artifact_id,
            "dataset_shard_id": self.dataset_shard_id,
            "payload": self.payload,
        }
