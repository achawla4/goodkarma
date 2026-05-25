import secrets


def issue_token() -> str:
    return secrets.token_urlsafe(32)


def bearer_token(auth_header: str | None) -> str | None:
    if not auth_header:
        return None
    scheme, _, token = auth_header.partition(" ")
    if scheme.lower() != "bearer" or not token:
        return None
    return token


def find_device_by_token(state: dict, token: str | None) -> dict | None:
    if not token:
        return None
    for device in state["devices"].values():
        if device.get("token") == token:
            return device
    return None
