def dashboard_metrics(state: dict) -> dict:
    tasks = list(state["tasks"].values())
    results = list(state["results"].values())
    devices = list(state["devices"].values())
    return {
        "device_count": len(devices),
        "queued_tasks": sum(1 for task in tasks if task.get("status", "queued") == "queued"),
        "assigned_tasks": sum(1 for task in tasks if task.get("status", "queued") == "assigned"),
        "completed_tasks": sum(1 for task in tasks if task.get("status", "queued") == "completed"),
        "failed_tasks": sum(1 for task in tasks if task.get("status", "queued") == "failed"),
        "accepted_results": sum(1 for result in results if result.get("status", "accepted") == "accepted"),
        "rejected_results": sum(1 for result in results if result.get("status", "accepted") == "rejected"),
        "aggregate_count": len(state["aggregates"]),
    }
