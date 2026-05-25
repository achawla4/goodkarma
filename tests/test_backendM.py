from app.mainM import create_app
from app.storage import JsonStore

def test_device_task_result_flow_1m(tmp_path, monkeypatch):
    state_path = tmp_path / "state.json"
    # Override JsonStore instantiation to use tmp directory
    monkeypatch.setattr("app.mainM.JsonStore", lambda path=None: JsonStore(state_path))
    
    app = create_app()
    client = app.test_client()

    seeded = client.post("/api/admin/seed", json={"count": 1})
    assert seeded.status_code == 200
    assert seeded.get_json()["created"] == 1

    registered = client.post(
        "/api/devices/register",
        json={"name": "Lava Play Ultra 1", "device_class": "B0", "ram_mb": 6144},
    )
    assert registered.status_code == 201
    token = registered.get_json()["token"]
    headers = {"Authorization": f"Bearer {token}"}

    task_response = client.get("/api/tasks/next", headers=headers)
    task_data = task_response.get_json()
    task = task_data["task"]
    assert task["status"] == "assigned"
    assert "samples" in task["payload"]
    assert "weights" in task["payload"]
    assert task_data["goal_progress"] == 10.0

    # Get one of the sparse keys
    first_index_str = next(iter(task["payload"]["weights"].keys()))
    
    result_response = client.post(
        f"/api/tasks/{task['task_id']}/result",
        headers=headers,
        json={
            "metrics": {"loss_before": 1.0, "loss_after": 0.8},
            "update": {
                "weights": {first_index_str: 0.05},
                "bias": 0.1
            }
        },
    )
    assert result_response.status_code == 200
    assert result_response.get_json()["status"] == "accepted"
