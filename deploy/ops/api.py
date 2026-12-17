#
# Copyright (c) 2026 Yiting Qiang
# SPDX-License-Identifier: BUSL-1.1
#

from __future__ import annotations

import base64
import json
import secrets
import urllib.error
import urllib.request

HTTP_TIMEOUT_SECONDS: int = 15

class _NoRedirectHandler(urllib.request.HTTPRedirectHandler):

    def redirect_request(
        self,
        req: urllib.request.Request,
        fp: object,
        code: int,
        msg: str,
        headers: object,
        newurl: str,
    ) -> None:
        return None

_NO_PROXY_OPENER: urllib.request.OpenerDirector = urllib.request.build_opener(
    urllib.request.ProxyHandler({}), _NoRedirectHandler()
)

class ApiError(RuntimeError):

    def __init__(
        self, message: str, *, status: int, code: str | None = None, body: str = ""
    ) -> None:
        super().__init__(message)
        self.status: int = status
        self.code: str | None = code
        self.body: str = body

def basic_authorization(username: str, password: str) -> str:
    token = base64.b64encode(f"{username}:{password}".encode()).decode("ascii")
    return f"Basic {token}"

def parse_response(status: int, body: bytes) -> object:

    text = body.decode("utf-8", errors="replace")
    payload: object = None
    if text.strip():
        try:
            payload = json.loads(text)
        except json.JSONDecodeError as exc:
            if 200 <= status < 300:
                raise ApiError(
                    f"HTTP {status} 响应不是合法 JSON",
                    status=status,
                    body=text[:500],
                ) from exc
    if 200 <= status < 300:
        return payload
    code: str | None = None
    if isinstance(payload, dict):
        raw_code = payload.get("code")
        if isinstance(raw_code, str):
            code = raw_code
    raise ApiError(
        f"HTTP {status}" + (f" {code}" if code else ""),
        status=status,
        code=code,
        body=text[:500],
    )

def request_json(
    base_url: str,
    path: str,
    *,
    method: str = "GET",
    body: dict[str, object] | None = None,
    authorization: str | None = None,
) -> object:

    url = f"{base_url.rstrip('/')}{path}"
    data = None if body is None else json.dumps(body).encode("utf-8")
    headers: dict[str, str] = {"Content-Type": "application/json"}
    if authorization is not None:
        headers["Authorization"] = authorization
    request = urllib.request.Request(url, data=data, headers=headers, method=method)
    try:
        with _NO_PROXY_OPENER.open(request, timeout=HTTP_TIMEOUT_SECONDS) as response:
            return parse_response(response.status, response.read())
    except urllib.error.HTTPError as exc:
        return parse_response(exc.code, exc.read())
    except urllib.error.URLError as exc:
        raise ApiError(f"{method} {url} 连接失败: {exc.reason}", status=0) from exc
    except TimeoutError as exc:
        raise ApiError(
            f"{method} {url} 超时（{HTTP_TIMEOUT_SECONDS}s）", status=0
        ) from exc

def login(base_url: str, username: str, password: str) -> str:
    payload = request_json(
        base_url, "/api/auth/login", method="POST", body={"username": username, "password": password}
    )
    token = payload.get("token") if isinstance(payload, dict) else None
    if not isinstance(token, str):
        raise ApiError("login 响应缺 token", status=0)
    return token

def list_categories(base_url: str, authorization: str) -> dict[str, dict[str, object]]:

    payload = request_json(base_url, "/api/categories", authorization=authorization)
    if not isinstance(payload, list):
        raise ApiError("categories 响应非数组", status=0)
    result: dict[str, dict[str, object]] = {}
    for item in payload:
        if not isinstance(item, dict):
            raise ApiError("categories 响应元素非对象", status=0)
        category = item.get("category")
        if not isinstance(category, str):
            raise ApiError("categories 响应元素缺 category", status=0)
        result[category] = item
    return result

def list_instances(base_url: str, authorization: str, category: str) -> list[dict[str, object]]:
    payload = request_json(
        base_url, f"/api/categories/{category}/instances", authorization=authorization
    )
    if not isinstance(payload, list):
        raise ApiError(f"{category} instances 响应非数组", status=0)
    instances: list[dict[str, object]] = []
    for item in payload:
        if not isinstance(item, dict):
            raise ApiError(f"{category} instances 响应元素非对象", status=0)
        instances.append(item)
    return instances

def list_users(base_url: str, token: str) -> list[dict[str, object]]:
    payload = request_json(base_url, "/api/users", authorization=f"Bearer {token}")
    if not isinstance(payload, list):
        raise ApiError("users 响应非数组", status=0)
    users: list[dict[str, object]] = []
    for item in payload:
        if not isinstance(item, dict):
            raise ApiError("users 响应元素非对象", status=0)
        users.append(item)
    return users

def create_user(base_url: str, token: str, username: str, password: str) -> bool:

    try:
        request_json(
            base_url,
            "/api/users",
            method="POST",
            body={
                "username": username,
                "nickName": username,
                "password": password,
                "role": "USER",
            },
            authorization=f"Bearer {token}",
        )
        return True
    except ApiError as exc:
        if exc.status == 409 and exc.code == "AUTH-1006":
            return False
        raise

def delete_user(base_url: str, token: str, user_id: str) -> None:
    request_json(base_url, f"/api/users/{user_id}", method="DELETE", authorization=f"Bearer {token}")

def change_password(base_url: str, token: str, user_id: str, new_password: str) -> None:
    request_json(
        base_url,
        f"/api/users/{user_id}/password",
        method="PATCH",
        body={"newPassword": new_password},
        authorization=f"Bearer {token}",
    )

def _spec_payload(category: str, caller_app: str, caller_run: str, timeout_seconds: int) -> dict[str, object]:

    spec: dict[str, object] = {
        "category": category,
        "callerApp": caller_app,
        "callerRun": caller_run,
        "timeoutSeconds": timeout_seconds,
    }
    if category == "postgresql":

        spec["schemaSuffix"] = f"smoke{secrets.token_hex(3)}"
    elif category == "minio":

        spec["bucket"] = f"smoke-{secrets.token_hex(3)}"
    return spec

def acquire_slot(
    base_url: str,
    authorization: str,
    category: str,
    caller_app: str,
    caller_run: str,
    timeout_seconds: int = 60,
) -> dict[str, object]:

    payload = request_json(
        base_url,
        "/api/slots",
        method="POST",
        body={"spec": _spec_payload(category, caller_app, caller_run, timeout_seconds)},
        authorization=authorization,
    )
    if not isinstance(payload, dict):
        raise ApiError("acquire 响应非对象", status=0)
    slot_id = payload.get("slotId")
    if not isinstance(slot_id, str):
        raise ApiError("acquire 响应缺 slotId", status=0)
    return payload

def slot_health(base_url: str, authorization: str, slot_id: str) -> dict[str, object]:
    payload = request_json(
        base_url, f"/api/slots/{slot_id}/health", authorization=authorization
    )
    if not isinstance(payload, dict):
        raise ApiError("slot health 响应非对象", status=0)
    return payload

def release_slot(base_url: str, authorization: str, slot_id: str) -> None:
    request_json(
        base_url,
        f"/api/slots/{slot_id}",
        method="DELETE",
        authorization=authorization,
    )
