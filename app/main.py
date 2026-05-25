from flask import Flask, jsonify, render_template, request

from .aggregator import aggregate_round
from .coordinator import assign_next_task, seed_tasks
from .metrics import dashboard_metrics
from .models import DeviceProfile, new_id, utc_now
from .security import bearer_token, find_device_by_token, issue_token
from .storage import JsonStore
from .validation import validate_result


def create_app() -> Flask:
    app = Flask(__name__)
    store = JsonStore()

    # Initialize active_model.json if not present
    from pathlib import Path
    import shutil
    base_dir = Path(__file__).resolve().parent.parent
    active_path = base_dir / "data" / "active_model.json"
    initial_path = base_dir / "data" / "initial_model.json"
    if not active_path.exists() and initial_path.exists():
        shutil.copy(initial_path, active_path)

    def current_device(state: dict) -> dict | None:
        token = bearer_token(request.headers.get("Authorization"))
        return find_device_by_token(state, token)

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
        return jsonify({"status": "ok", "service": "llmsuite-coordinator"})

    @app.post("/api/admin/seed")
    def admin_seed():
        payload = request.get_json(silent=True) or {}
        count = int(payload.get("count") or 12)
        round_id = payload.get("round_id", "round_0001")

        def mutate(state):
            created = seed_tasks(state, count, round_id)
            return {"created": created, "metrics": dashboard_metrics(state)}

        return jsonify(store.update(mutate))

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
            completed_rounds = len(state.get("aggregates", []))
            progress_val = min(100.0, max(10.0, completed_rounds * 10.0))
            return {"device_id": device_id, "token": token, "profile": profile.__dict__, "goal_progress": progress_val}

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
            completed_rounds = len(state.get("aggregates", []))
            progress_val = min(100.0, max(10.0, completed_rounds * 10.0))
            return {"device_id": device["device_id"], "accepted": True, "goal_progress": progress_val}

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
            completed_rounds = len(state.get("aggregates", []))
            progress_val = min(100.0, max(10.0, completed_rounds * 10.0))
            return {"task": task, "goal_progress": progress_val}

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
            ok, message = validate_result(task, payload)
            result_id = new_id("res")
            result = {
                "result_id": result_id,
                "task_id": task_id,
                "round_id": task["round_id"],
                "device_id": device["device_id"],
                "status": "accepted" if ok else "rejected",
                "message": message,
                "metrics": payload.get("metrics", {}),
                "update": payload.get("update", []),
                "submitted_at": utc_now(),
            }
            state["results"][result_id] = result
            task["status"] = "completed" if ok else "failed"
            completed_rounds = len(state.get("aggregates", []))
            progress_val = min(100.0, max(10.0, completed_rounds * 10.0))
            result_copy = result.copy()
            result_copy["goal_progress"] = progress_val
            return result_copy

        response = store.update(mutate)
        if response.get("auth_error"):
            return jsonify({"error": "unauthorized"}), 401
        if response.get("missing"):
            return jsonify({"error": "task not found"}), 404
        if response.get("forbidden"):
            return jsonify({"error": "task is not assigned to this device"}), 403
        return jsonify(response)

    @app.post("/api/tasks/<task_id>/failed")
    def mark_failed(task_id: str):
        payload = request.get_json(silent=True) or {}

        def mutate(state):
            device = current_device(state)
            if not device:
                return None
            task = state["tasks"].get(task_id)
            if not task:
                return {"missing": True}
            task["status"] = "failed"
            task["failure_reason"] = payload.get("reason", "unknown")
            return {"task_id": task_id, "status": "failed"}

        response = store.update(mutate)
        if response is None:
            return jsonify({"error": "unauthorized"}), 401
        if response.get("missing"):
            return jsonify({"error": "task not found"}), 404
        return jsonify(response)

    @app.post("/api/rounds/<round_id>/aggregate")
    def aggregate(round_id: str):
        def mutate(state):
            return aggregate_round(state, round_id)

        return jsonify(store.update(mutate))

    @app.get("/api/metrics")
    def metrics():
        return jsonify(dashboard_metrics(store.read()))

    return app


if __name__ == "__main__":
    create_app().run(host="0.0.0.0", port=5000, debug=True)
