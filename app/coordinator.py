from datetime import datetime, timedelta, timezone
import re

from .config import DEFAULT_TASK_COUNT, TASK_LEASE_SECONDS
from .models import TaskSpec, new_id, utc_now
from .aggregator import aggregate_round


def seed_tasks(state: dict, count: int = DEFAULT_TASK_COUNT, round_id: str = "round_0001") -> int:
    existing_open = [
        task for task in state["tasks"].values() 
        if task["status"] in {"queued", "assigned"} and task.get("round_id") == round_id
    ]
    if existing_open:
        return 0
    profiles = [
        ("quick", 30_000),
        ("medium", 120_000),
        ("long", 300_000),
    ]
    for index in range(count):
        profile, duration_ms = profiles[index % len(profiles)]
        shard_id = f"shard_{(index % 2) + 1:04d}"
        spec = TaskSpec(
            profile=profile,
            expected_runtime_seconds=max(1, duration_ms // 1000),
            target_duration_ms=duration_ms,
            dataset_shard_id=shard_id,
            payload={
                "target_update_width": 1024,
                "lab_phase": "four-device",
                "profile": profile,
                "target_duration_ms": duration_ms,
            },
        )
        task_id = new_id("task")
        state["tasks"][task_id] = {
            "task_id": task_id,
            "round_id": round_id,
            "status": "queued",
            "created_at": utc_now(),
            "assigned_to": None,
            "assigned_at": None,
            "lease_expires_at": None,
            **spec.to_dict(),
        }
    return count


def assign_next_task(state: dict, device: dict) -> dict | None:
    now = datetime.now(timezone.utc)
    for task in state["tasks"].values():
        if task["status"] == "assigned" and task.get("lease_expires_at"):
            expires_at = datetime.fromisoformat(task["lease_expires_at"])
            if expires_at < now:
                task["status"] = "queued"
                task["assigned_to"] = None
                task["assigned_at"] = None
                task["lease_expires_at"] = None

    queued_tasks = [task for task in state["tasks"].values() if task["status"] == "queued"]
    if not queued_tasks:
        rounds = [task["round_id"] for task in state["tasks"].values() if "round_id" in task]
        if not rounds:
            seed_tasks(state, count=DEFAULT_TASK_COUNT, round_id="round_0001")
        else:
            highest_round_id = max(rounds)
            aggregated_rounds = {agg["round_id"] for agg in state["aggregates"]}
            if highest_round_id not in aggregated_rounds:
                aggregate_round(state, highest_round_id)
                
            match = re.search(r'\d+', highest_round_id)
            if match:
                num = int(match.group())
                next_round_id = f"round_{num + 1:04d}"
            else:
                next_round_id = "round_0001"
                
            seed_tasks(state, count=DEFAULT_TASK_COUNT, round_id=next_round_id)

    device_class = device["profile"].get("device_class", "B0")
    ram_mb = int(device["profile"].get("ram_mb", 0))
    for task in state["tasks"].values():
        if task["status"] != "queued":
            continue
        if task["device_class"] != device_class:
            continue
        if int(task["min_ram_mb"]) > ram_mb:
            continue
        task["status"] = "assigned"
        task["assigned_to"] = device["device_id"]
        task["assigned_at"] = utc_now()
        task["lease_expires_at"] = (now + timedelta(seconds=TASK_LEASE_SECONDS)).isoformat()
        
        # Dynamically load model parameters and dataset shard to inject into payload
        import json
        from pathlib import Path
        
        base_dir = Path(__file__).resolve().parent.parent
        active_model_path = base_dir / "data" / "active_model.json"
        initial_model_path = base_dir / "data" / "initial_model.json"
        
        model_data = {"weights": [], "bias": 0.0}
        if active_model_path.exists():
            with open(active_model_path, "r", encoding="utf-8") as f:
                model_data = json.load(f)
        elif initial_model_path.exists():
            with open(initial_model_path, "r", encoding="utf-8") as f:
                model_data = json.load(f)
                
        shard_id = task["dataset_shard_id"]
        shard_path = base_dir / "data" / "shards" / f"{shard_id}.json"
        shard_data = []
        if shard_path.exists():
            with open(shard_path, "r", encoding="utf-8") as f:
                shard_data = json.load(f)
                
        task["payload"]["weights"] = model_data.get("weights", [])
        task["payload"]["bias"] = model_data.get("bias", 0.0)
        task["payload"]["shard_data"] = shard_data
        
        return task
    return None
