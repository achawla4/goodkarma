from datetime import datetime, timedelta, timezone
import re
import random
import hashlib
import json
from pathlib import Path

from .config import DEFAULT_TASK_COUNT, TASK_LEASE_SECONDS
from .models import TaskSpec, new_id, utc_now
from .aggregatorM import aggregate_round

# We use exactly 1M parameters
NUM_PARAMETERS = 1000000

def get_model_path() -> Path:
    base_dir = Path(__file__).resolve().parent.parent
    return base_dir / "data" / "active_modelM.json"

def get_text_path() -> Path:
    base_dir = Path(__file__).resolve().parent.parent
    return base_dir / "data" / "text_corpus.txt"

def load_or_init_model() -> dict:
    path = get_model_path()
    if path.exists():
        try:
            with open(path, "r") as f:
                return json.load(f)
        except Exception:
            pass
    # Initialize with zeros
    model = {
        "weights": [0.0] * NUM_PARAMETERS,
        "bias": 0.0
    }
    save_model(model)
    return model

def save_model(model: dict):
    path = get_model_path()
    path.parent.mkdir(parents=True, exist_ok=True)
    # Atomic write pattern
    tmp_path = path.with_suffix(".tmp")
    with open(tmp_path, "w") as f:
        json.dump(model, f)
    tmp_path.replace(path)

def hash_ngram(ngram: str) -> int:
    return int(hashlib.md5(ngram.encode("utf-8")).hexdigest(), 16) % NUM_PARAMETERS

def generate_sparse_samples(count: int = 1000) -> list:
    text_path = get_text_path()
    if not text_path.exists():
        # Fallback text if not downloaded
        text = "To be, or not to be, that is the question: Whether 'tis nobler in the mind to suffer the slings and arrows of outrageous fortune." * 1000
    else:
        with open(text_path, "r", encoding="utf-8", errors="ignore") as f:
            text = f.read()
    
    if len(text) < count + 10:
        text = text * (count // len(text) + 2)

    start_idx = random.randint(5, len(text) - count - 5)
    samples = []
    
    for i in range(count):
        pos = start_idx + i
        context = text[pos-5:pos]
        target_char = text[pos]
        
        # Features: bigram, trigram, 4-gram
        indices = []
        for n in range(2, 5):
            for j in range(len(context) - n + 1):
                ngram = context[j:j+n]
                indices.append(hash_ngram(ngram))
        
        # Unique features list
        indices = list(set(indices))
        
        # Normalise target char to [-0.5, 0.5]
        val = ord(target_char)
        y = (val - 32.0) / 96.0 - 0.5
        
        samples.append({
            "indices": indices,
            "y": y
        })
        
    return samples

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
        spec = TaskSpec(
            profile=profile,
            expected_runtime_seconds=max(1, duration_ms // 1000),
            target_duration_ms=duration_ms,
            dataset_shard_id=f"sparse_shard_{index:04d}",
            payload={
                "target_update_width": NUM_PARAMETERS,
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
            aggregated_rounds = {agg["round_id"] for agg in state.get("aggregates", [])}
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
        
        # Dynamic sparse sample generation on lease
        samples = generate_sparse_samples(count=1000)
        unique_indices = set()
        for sample in samples:
            unique_indices.update(sample["indices"])
            
        global_model = load_or_init_model()
        weights = {str(idx): global_model["weights"][idx] for idx in unique_indices}
        
        task["payload"]["samples"] = samples
        task["payload"]["weights"] = weights
        task["payload"]["bias"] = global_model["bias"]
        
        return task

    return None
