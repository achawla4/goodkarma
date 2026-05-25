from .config import MAX_RESULT_UPDATE_VALUES


def validate_result(task: dict, payload: dict) -> tuple[bool, str]:
    if task["status"] != "assigned":
        return False, "task is not assigned"
    metrics = payload.get("metrics")
    if not isinstance(metrics, dict):
        return False, "metrics object is required"
    update = payload.get("update")
    if not isinstance(update, list):
        return False, "update list is required"
    if len(update) > MAX_RESULT_UPDATE_VALUES:
        return False, "update is too large for prototype limits"
    for value in update:
        if not isinstance(value, (int, float)):
            return False, "update values must be numeric"
        if abs(float(value)) > 10.0:
            return False, "update value exceeds clipping threshold"
    if float(metrics.get("loss_after", 9999)) > float(metrics.get("loss_before", 9999)) * 3:
        return False, "loss_after is suspiciously worse than loss_before"
    return True, "accepted"
