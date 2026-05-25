from app.main import create_app
from app.storage import JsonStore


def test_device_task_result_flow(tmp_path, monkeypatch):
    state_path = tmp_path / "state.json"
    monkeypatch.setattr("app.main.JsonStore", lambda: JsonStore(state_path))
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
    task = task_response.get_json()["task"]
    assert task["status"] == "assigned"

    result_response = client.post(
        f"/api/tasks/{task['task_id']}/result",
        headers=headers,
        json={"metrics": {"loss_before": 1.0, "loss_after": 0.8}, "update": [0.1, 0.2]},
    )
    assert result_response.status_code == 200
    assert result_response.get_json()["status"] == "accepted"

    aggregate = client.post("/api/rounds/round_0001/aggregate")
    assert aggregate.status_code == 200
    assert aggregate.get_json()["accepted_results"] == 1


def test_automatic_seeding_and_round_transition(tmp_path, monkeypatch):
    state_path = tmp_path / "state.json"
    monkeypatch.setattr("app.main.JsonStore", lambda: JsonStore(state_path))
    app = create_app()
    client = app.test_client()

    # 1. Register device
    registered = client.post(
        "/api/devices/register",
        json={"name": "Lava Play Ultra 1", "device_class": "B0", "ram_mb": 6144},
    )
    token = registered.get_json()["token"]
    headers = {"Authorization": f"Bearer {token}"}

    # 2. Get task. Since state is completely empty, it should automatically seed round_0001
    task_response = client.get("/api/tasks/next", headers=headers)
    assert task_response.status_code == 200
    task_data = task_response.get_json()
    assert "task" in task_data
    task = task_data["task"]
    assert task is not None
    assert task["round_id"] == "round_0001"
    assert task_data["goal_progress"] == 10.0
