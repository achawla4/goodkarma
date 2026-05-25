from flask import Flask, jsonify, render_template, request
from pathlib import Path

from .aggregatorM import aggregate_round
from .coordinatorM import assign_next_task, seed_tasks
from .metrics import dashboard_metrics
from .models import DeviceProfile, new_id, utc_now
from .security import bearer_token, find_device_by_token, issue_token
from .storage import JsonStore

def create_app() -> Flask:
    app = Flask(__name__)
    # We use a separate state file for the 1M pipeline
    store = JsonStore(Path(__file__).resolve().parent.parent / "data" / "stateM.json")

    def current_device(state: dict) -> dict | None:
        token = bearer_token(request.headers.get("Authorization"))
        return find_device_by_token(state, token)

    def validate_resultM(task: dict, payload: dict) -> tuple[bool, str]:
        if task["status"] != "assigned":
            return False, "task is not assigned"
        metrics = payload.get("metrics")
        if not isinstance(metrics, dict):
            return False, "metrics object is required"
        update = payload.get("update")
        if not isinstance(update, dict):
            return False, "update dictionary is required"
        weights = update.get("weights")
        if not isinstance(weights, dict):
            return False, "weights dictionary is required"
        bias = update.get("bias")
        if not isinstance(bias, (int, float)):
            return False, "bias must be numeric"
            
        for k, v in weights.items():
            if not isinstance(v, (int, float)):
                return False, "weight values must be numeric"
            if abs(float(v)) > 10.0:
                return False, "weight value exceeds clipping threshold"
                
        if float(metrics.get("loss_after", 9999)) > float(metrics.get("loss_before", 9999)) * 3:
            return False, "loss_after is suspiciously worse than loss_before"
        return True, "accepted"

    @app.get("/")
    def dashboard():
        def prune_mutate(state):
            from datetime import datetime, timedelta, timezone
            now = datetime.now(timezone.utc)
            
            # 1. Identify active devices (activity in the last 5 minutes)
            active_device_ids = set()
            for dev_id, dev in state.get("devices", {}).items():
                active = False
                for time_key in ["last_heartbeat_at", "registered_at"]:
                    t_str = dev.get(time_key)
                    if t_str:
                        try:
                            # Handle timezone suffix
                            t_time = datetime.fromisoformat(t_str.replace("Z", "+00:00"))
                            if now - t_time < timedelta(minutes=5):
                                active = True
                                break
                        except Exception:
                            pass
                if active:
                    active_device_ids.add(dev_id)

            # Find active round
            rounds = [t.get("round_id") for t in state.get("tasks", {}).values() if t.get("round_id")]
            active_round = max(rounds) if rounds else "round_0001"

            # 2. Prune tasks not in the active round
            active_tasks = {}
            for t_id, task in state.get("tasks", {}).items():
                if task.get("round_id") == active_round:
                    if task.get("status") == "assigned" and task.get("assigned_to") not in active_device_ids:
                        task["status"] = "queued"
                        task["assigned_to"] = None
                        task["assigned_at"] = None
                        task["lease_expires_at"] = None
                    active_tasks[t_id] = task
            state["tasks"] = active_tasks

            # 3. Prune results not in the active round
            active_results = {}
            for r_id, res in state.get("results", {}).items():
                if res.get("round_id") == active_round:
                    active_results[r_id] = res
            state["results"] = active_results
            
            return None
            
        store.update(prune_mutate)
        state = store.read()
        return render_template(
            "dashboard.html",
            metrics=dashboard_metrics(state),
            devices=state["devices"].values(),
            tasks=state["tasks"].values(),
            results=list(state["results"].values())[-10:],
            aggregates=state.get("aggregates", [])[-5:],
        )

    @app.get("/api/health")
    def health():
        return jsonify({"status": "ok", "service": "llmsuite-coordinatorM"})

    @app.post("/api/admin/seed")
    def admin_seed():
        payload = request.get_json(silent=True) or {}
        count = int(payload.get("count") or 12)
        round_id = payload.get("round_id", "round_0001")

        def mutate(state):
            created = seed_tasks(state, count, round_id)
            return {"created": created, "metrics": dashboard_metrics(state)}

        return jsonify(store.update(mutate))

    def get_system_stats(state: dict) -> dict:
        completed_rounds = len(state.get("aggregates", []))
        progress_val = min(100.0, max(10.0, completed_rounds * 10.0))
        device_count = len(state.get("devices", {}))
        tasks = state.get("tasks", {}).values()
        completed_tasks = sum(1 for task in tasks if task.get("status") == "completed")
        total_samples = 0
        for res in state.get("results", {}).values():
            if res.get("status") == "accepted":
                total_samples += res.get("metrics", {}).get("samples_processed", 100)
        return {
            "goal_progress": progress_val,
            "device_count": device_count,
            "completed_tasks": completed_tasks,
            "total_samples": total_samples
        }

    @app.post("/api/devices/register")
    def register_device():
        payload = request.get_json(silent=True) or {}
        profile = DeviceProfile.from_payload(payload)
        device_id = new_id("dev")
        token = issue_token()

        def mutate(state):
            state["devices"][device_id] = {
                "device_id": device_id,
                "token": token,
                "profile": profile.__dict__,
                "registered_at": utc_now(),
                "last_heartbeat_at": utc_now(),
                "last_status": {},
                "reliability_score": 1.0,
            }
            res = {"device_id": device_id, "token": token, "profile": profile.__dict__}
            res.update(get_system_stats(state))
            return res

        return jsonify(store.update(mutate)), 201

    @app.post("/api/devices/heartbeat")
    def heartbeat():
        payload = request.get_json(silent=True) or {}

        def mutate(state):
            device = current_device(state)
            if not device:
                return None
            device["last_heartbeat_at"] = utc_now()
            device["last_status"] = payload
            res = {"device_id": device["device_id"], "accepted": True}
            res.update(get_system_stats(state))
            return res

        response = store.update(mutate)
        if response is None:
            return jsonify({"error": "unauthorized"}), 401
        return jsonify(response)

    @app.get("/api/tasks/next")
    def next_task():
        def mutate(state):
            device = current_device(state)
            if not device:
                return None
            task = assign_next_task(state, device)
            res = {"task": task}
            res.update(get_system_stats(state))
            return res

        response = store.update(mutate)
        if response is None:
            return jsonify({"error": "unauthorized"}), 401
        return jsonify(response)

    @app.post("/api/tasks/<task_id>/result")
    def submit_result(task_id: str):
        payload = request.get_json(silent=True) or {}

        def mutate(state):
            device = current_device(state)
            if not device:
                return {"auth_error": True}
            task = state["tasks"].get(task_id)
            if not task:
                return {"missing": True}
            if task.get("assigned_to") != device["device_id"]:
                return {"forbidden": True}
            ok, message = validate_resultM(task, payload)
            result_id = new_id("res")
            result = {
                "result_id": result_id,
                "task_id": task_id,
                "round_id": task["round_id"],
                "device_id": device["device_id"],
                "status": "accepted" if ok else "rejected",
                "message": message,
                "metrics": payload.get("metrics", {}),
                "update": payload.get("update", {}),
                "submitted_at": utc_now(),
            }
            state["results"][result_id] = result
            task["status"] = "completed" if ok else "failed"
            result_copy = result.copy()
            result_copy.update(get_system_stats(state))
            return result_copy

        response = store.update(mutate)
        if response.get("auth_error"):
            return jsonify({"error": "unauthorized"}), 401
        if response.get("missing"):
            return jsonify({"error": "task not found"}), 404
        if response.get("forbidden"):
            return jsonify({"error": "task is not assigned to this device"}), 403
        return jsonify(response)

    return app

if __name__ == "__main__":
    app = create_app()
    app.run(host="0.0.0.0", port=5001, debug=True)
