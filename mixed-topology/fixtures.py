#
# Copyright (c) 2026 Yiting Qiang
# SPDX-License-Identifier: BUSL-1.1
#

from __future__ import annotations

import base64
import hashlib
import hmac
import json
import logging
import os
import secrets
import shutil
import socket
import sqlite3
import subprocess
import time
import uuid
import weakref
from pathlib import Path
from typing import Any
from urllib.parse import urlparse

import pytest
import requests
import yaml

REPO_ROOT = Path(__file__).resolve().parents[1]
log = logging.getLogger(__name__)
TOPOLOGY_DIR = REPO_ROOT / "mixed-topology"
RUNTIME_DIR = TOPOLOGY_DIR / "runtime"
LOCAL_ENV = TOPOLOGY_DIR / ".env.local"
PROJECT_NAME = "kailash-mixed-topology"
IMAGE_ENV_KEYS = (
    "KAILASH_APP_IMAGE",
    "KAILASH_AGENT_IMAGE",
    "KAILASH_INIT_IMAGE",
    "POSTGRES_IMAGE",
    "REDIS_IMAGE",
)
PASSWORD_KEYS = (
    "MIXED_ROOT_PASSWORD",
    "MIXED_USER_PASSWORD",
    "MIXED_AGENT_A_PASSWORD",
    "MIXED_AGENT_B_PASSWORD",
    "MIXED_AGENT_PROVIDER_PASSWORD",
    "MIXED_PG_A_PASSWORD",
    "MIXED_PG_B_PASSWORD",
    "MIXED_REDIS_A_PASSWORD",
    "MIXED_REDIS_B_PASSWORD",
)

def read_env(path: Path) -> dict[str, str]:

    values: dict[str, str] = {}
    if not path.is_file():
        return values
    for raw in path.read_text(encoding="utf-8").splitlines():
        line = raw.strip()
        if not line or line.startswith("#") or "=" not in line:
            continue
        key, value = line.split("=", 1)
        values[key.strip()] = value.strip()
    return values

def write_private(path: Path, content: str) -> None:

    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_text(content, encoding="utf-8")
    path.chmod(0o600)

def private_env_text(values: dict[str, str]) -> str:
    return "# generated at test time; never commit\n" + "".join(
        f"{key}={values[key]}\n" for key in sorted(values)
    )

def response_summary(response: requests.Response) -> str:

    try:
        payload: Any = response.json()
    except ValueError:
        return f"HTTP {response.status_code} (non-JSON body omitted)"
    if isinstance(payload, dict):
        payload = dict(payload)
        payload.pop("credentials", None)
        payload.pop("password", None)
    return f"HTTP {response.status_code} {payload}"[:500]

def derived_secret(seed: str, run_id: str, purpose: str) -> str:

    return hmac.new(seed.encode(), f"{run_id}:{purpose}".encode(), hashlib.sha256).hexdigest()

_WS_GUID = "258EAFA5-E914-47DA-95CA-C5AB0DC85B11"

_WS_FRAME_BUFFERS: weakref.WeakKeyDictionary[socket.socket, bytes] = weakref.WeakKeyDictionary()

def _ws_connect(host: str, port: int, path: str, token: str) -> socket.socket:

    connection = socket.create_connection((host, port), timeout=5)
    key = base64.b64encode(secrets.token_bytes(16)).decode("ascii")
    request = (
        f"GET {path} HTTP/1.1\r\n"
        f"Host: {host}:{port}\r\n"
        "Upgrade: websocket\r\n"
        "Connection: Upgrade\r\n"
        f"Sec-WebSocket-Key: {key}\r\n"
        "Sec-WebSocket-Version: 13\r\n"
        f"Authorization: Bearer {token}\r\n"
        "\r\n"
    )
    connection.sendall(request.encode("ascii"))
    raw = b""
    while b"\r\n\r\n" not in raw:
        chunk = connection.recv(4096)
        if not chunk:
            raise AssertionError(f"agent-ws handshake closed early: {raw[:200]!r}")
        raw += chunk
    head, separator, remainder = raw.partition(b"\r\n\r\n")
    if not separator:
        raise AssertionError(f"agent-ws handshake header incomplete: {raw[:200]!r}")
    if b" 101 " not in head.split(b"\r\n", 1)[0]:
        raise AssertionError(f"agent-ws handshake rejected: {head[:300]!r}")
    expected = base64.b64encode(hashlib.sha1(f"{key}{_WS_GUID}".encode("ascii")).digest()).decode()
    if f"Sec-WebSocket-Accept: {expected}".encode("ascii") not in head:
        raise AssertionError(f"agent-ws handshake accept mismatch: {head[:300]!r}")
    if remainder:
        _WS_FRAME_BUFFERS[connection] = remainder
    return connection

def _ws_send_frame(connection: socket.socket, payload: bytes) -> None:

    mask = secrets.token_bytes(4)
    frame = bytearray([0x81])
    length = len(payload)
    if length < 126:
        frame.append(0x80 | length)
    elif length < 65536:
        frame.append(0x80 | 126)
        frame += length.to_bytes(2, "big")
    else:
        frame.append(0x80 | 127)
        frame += length.to_bytes(8, "big")
    frame += mask
    frame += bytes(byte ^ mask[index % 4] for index, byte in enumerate(payload))
    connection.sendall(bytes(frame))

def _ws_send_call(
    connection: socket.socket, method: str, params: dict[str, Any], call_id: int
) -> None:

    request: dict[str, Any] = {
        "jsonrpc": "2.0",
        "method": method,
        "params": params,
        "id": call_id,
    }
    _ws_send_frame(connection, json.dumps(request).encode("utf-8"))

def _ws_read_frame(connection: socket.socket, deadline: float) -> tuple[int, bytes] | None:

    buffer = _WS_FRAME_BUFFERS.get(connection, b"")
    while True:
        while len(buffer) >= 2:
            opcode = buffer[0] & 0x0F
            masked = bool(buffer[1] & 0x80)
            length = buffer[1] & 0x7F
            offset = 2
            if length == 126:
                if len(buffer) < offset + 2:
                    break
                length = int.from_bytes(buffer[offset : offset + 2], "big")
                offset += 2
            elif length == 127:
                if len(buffer) < offset + 8:
                    break
                length = int.from_bytes(buffer[offset : offset + 8], "big")
                offset += 8
            mask_key = b""
            if masked:
                if len(buffer) < offset + 4:
                    break
                mask_key = buffer[offset : offset + 4]
                offset += 4
            if len(buffer) < offset + length:
                break
            payload = buffer[offset : offset + length]
            buffer = buffer[offset + length :]
            if mask_key:
                payload = bytes(byte ^ mask_key[index % 4] for index, byte in enumerate(payload))
            if buffer:
                _WS_FRAME_BUFFERS[connection] = buffer
            else:
                _WS_FRAME_BUFFERS.pop(connection, None)
            return opcode, payload
        _WS_FRAME_BUFFERS[connection] = buffer
        remaining = deadline - time.monotonic()
        if remaining <= 0:
            return None
        connection.settimeout(remaining)
        try:
            chunk = connection.recv(4096)
        except TimeoutError:
            return None
        if not chunk:
            raise AssertionError("agent-ws TCP closed without a close frame")
        buffer += chunk

def _ws_receive_response(
    connection: socket.socket, call_id: int, timeout: float
) -> dict[str, Any] | None:

    deadline = time.monotonic() + timeout
    while True:
        frame = _ws_read_frame(connection, deadline)
        if frame is None:
            return None
        opcode, payload = frame
        if opcode == 0x8:
            return None
        if opcode != 0x1:
            continue

        message: Any = json.loads(payload)
        if not isinstance(message, dict):
            raise AssertionError(f"agent-ws response is not a JSON object: {message!r}")
        if "method" in message:

            continue
        if message.get("id") == call_id:
            return dict(message)

def _ws_expect_close(connection: socket.socket, timeout: float) -> tuple[int, str] | None:

    deadline = time.monotonic() + timeout
    while True:
        frame = _ws_read_frame(connection, deadline)
        if frame is None:
            return None
        opcode, payload = frame
        if opcode == 0x8:
            code = int.from_bytes(payload[:2], "big") if len(payload) >= 2 else 0
            return code, payload[2:].decode("utf-8", errors="replace")

def prepare_environment() -> tuple[dict[str, str], str]:

    local_values = read_env(LOCAL_ENV)
    seed = os.environ.get("MIXED_TOPOLOGY_SECRET_SEED", "") or local_values.get(
        "MIXED_TOPOLOGY_SECRET_SEED", ""
    )
    if not seed:
        seed = secrets.token_urlsafe(48)
    write_private(LOCAL_ENV, private_env_text({"MIXED_TOPOLOGY_SECRET_SEED": seed}))

    run_id = uuid.uuid4().hex[:12]
    values: dict[str, str] = {
        "MIXED_STACK_UID": str(os.getuid()),
        "MIXED_STACK_GID": os.environ.get("MIXED_STACK_GID", str(os.getgid())),
        "MIXED_SITE_A_SUBNET": "172.30.240.0/24",
        "MIXED_SITE_B_SUBNET": "172.30.241.0/24",
        "MIXED_PG_A_HOST": "172.30.240.11",
        "MIXED_PG_B_HOST": "172.30.241.11",
        "MIXED_REDIS_A_HOST": "172.30.240.12",
        "MIXED_REDIS_B_HOST": "172.30.241.12",
        "MIXED_API_PORT": os.environ.get("MIXED_API_PORT", "38080"),
        "MIXED_PROXY_CONTROL_PORT": os.environ.get("MIXED_PROXY_CONTROL_PORT", "39090"),
        "MIXED_PG_ADMIN_USERNAME": f"dba_{run_id}",
        "MIXED_USER_USERNAME": f"mu_{run_id}",
        "MIXED_AGENT_A_USERNAME": f"ma_{run_id}",
        "MIXED_AGENT_B_USERNAME": f"mb_{run_id}",
        "MIXED_AGENT_PROVIDER_USERNAME": f"mp_{run_id}",
    }
    for key in PASSWORD_KEYS:
        values[key] = derived_secret(seed, run_id, key.lower())

    source_values = read_env(REPO_ROOT / "e2e" / "stack" / ".env")
    missing = [key for key in IMAGE_ENV_KEYS if not source_values.get(key)]
    if missing:
        raise RuntimeError(f"e2e/stack/.env is missing image keys: {', '.join(missing)}")

    RUNTIME_DIR.mkdir(parents=True, exist_ok=True)
    write_private(RUNTIME_DIR / ".env.runtime", private_env_text(values))
    write_private(
        RUNTIME_DIR / "images.env",
        private_env_text({key: source_values[key] for key in IMAGE_ENV_KEYS}),
    )
    return values, f"mixed-tenant-{run_id}"

def pg_instance(name: str, host_key: str, password_key: str, site: str | None, weight: float) -> dict[str, Any]:
    endpoint = "jdbc:postgresql://${" + host_key + "}:5432/mixed"
    result: dict[str, Any] = {
        "name": name,
        "category": "postgresql",
        "version": "18",
        "endpoint": endpoint,
        "capacity": 12,
        "weight": weight,
        "admin-username": "${MIXED_PG_ADMIN_USERNAME}",
        "admin-password": "${" + password_key + "}",
    }
    if site is not None:
        result["site"] = site
    return result

def redis_instance(name: str, host_key: str, password_key: str, site: str | None, weight: float) -> dict[str, Any]:
    result: dict[str, Any] = {
        "name": name,
        "category": "redis",
        "version": "8",
        "endpoint": "redis://${" + host_key + "}:6379",
        "capacity": 12,
        "weight": weight,
        "admin-username": "default",
        "admin-password": "${" + password_key + "}",
    }
    if site is not None:
        result["site"] = site
    return result

def write_agent_configs() -> None:

    agents = {
        "a": {
            "account": "A",
            "url": "http://control:18080",
            "instances": [pg_instance("pg-a", "MIXED_PG_A_HOST", "MIXED_PG_A_PASSWORD", "site-a", 1.0)],
        },
        "b": {
            "account": "B",
            "url": "http://proxy:18080",
            "instances": [
                pg_instance("pg-b", "MIXED_PG_B_HOST", "MIXED_PG_B_PASSWORD", "site-b", 4.0),
                redis_instance("redis-b", "MIXED_REDIS_B_HOST", "MIXED_REDIS_B_PASSWORD", "site-b", 4.0),
            ],
        },
        "provider": {
            "account": "PROVIDER",
            "url": "http://control:18080",
            "instances": [
                pg_instance("pg-provider", "MIXED_PG_A_HOST", "MIXED_PG_A_PASSWORD", None, 1.0),
                redis_instance("redis-provider", "MIXED_REDIS_A_HOST", "MIXED_REDIS_A_PASSWORD", None, 1.0),
            ],
        },
    }
    for label, item in agents.items():
        account = item["account"]
        config = {
            "agent": {
                "control-plane-url": item["url"],
                "username": "${MIXED_AGENT_" + str(account) + "_USERNAME}",
                "password": "${MIXED_AGENT_" + str(account) + "_PASSWORD}",
                "public-base-url": f"http://agent-{label}:18081",

                "heartbeat-interval": "1s",
                "control-plane-timeout": "45s",
                "snapshot": {"dir": f"/tmp/mixed-{label}-snapshots"},
                "instances": item["instances"],
            }
        }
        write_private(
            RUNTIME_DIR / f"agent-{label}.yml",
            yaml.safe_dump(config, sort_keys=False, allow_unicode=True),
        )

class Topology:

    def __init__(self, values: dict[str, str], tenant_id: str) -> None:
        self.values = values
        self.tenant_id = tenant_id
        self.base_url = f"http://127.0.0.1:{values['MIXED_API_PORT']}"
        self.proxy_url = f"http://127.0.0.1:{values['MIXED_PROXY_CONTROL_PORT']}"
        self.root: requests.Session
        self.user: requests.Session
        self.proxy_session = requests.Session()
        self.proxy_session.trust_env = False
        self.slot_ids: list[str] = []

    def _session(self, username: str, password: str) -> requests.Session:

        session = requests.Session()
        session.trust_env = False
        session.headers["Accept"] = "application/json"
        response = session.post(
            f"{self.base_url}/api/auth/login",
            json={"username": username, "password": password},
            timeout=30,
        )
        if response.status_code != 200:
            raise RuntimeError(
                f"login for Bearer token failed (HTTP {response.status_code}): "
                f"{response.text[:200]}"
            )
        token = response.json().get("token")
        if not isinstance(token, str) or not token:
            raise RuntimeError(f"login response missing token: {response.text[:200]}")
        session.headers["Authorization"] = f"Bearer {token}"
        return session

    def compose(
        self, *args: str, check: bool = True, timeout: int = 180
    ) -> subprocess.CompletedProcess[str]:
        cmd = [
            "docker",
            "compose",
            "--project-name",
            PROJECT_NAME,
            "--file",
            str(TOPOLOGY_DIR / "docker-compose.yml"),
            "--env-file",
            str(RUNTIME_DIR / "images.env"),
            "--env-file",
            str(RUNTIME_DIR / ".env.runtime"),
            *args,
        ]
        result = subprocess.run(
            cmd, cwd=TOPOLOGY_DIR, capture_output=True, text=True, timeout=timeout, check=False
        )
        if check and result.returncode != 0:
            raise RuntimeError(
                f"docker compose {' '.join(args)} failed (exit={result.returncode}): "
                f"{result.stderr[-2000:]}"
            )
        return result

    def start(self) -> None:
        self.compose("down", "--remove-orphans", "--volumes", check=False)
        if (RUNTIME_DIR / "data").exists():
            shutil.rmtree(RUNTIME_DIR / "data")
        (RUNTIME_DIR / "data").mkdir(parents=True)
        self.compose(
            "up",
            "-d",
            "postgres-a",
            "postgres-b",
            "redis-a",
            "redis-b",
            "control",
            "proxy",
            timeout=300,
        )
        self._wait_http_health()
        self.root = self._session("root", self.values["MIXED_ROOT_PASSWORD"])
        self._create_tenant_and_accounts()
        self.user = self._session(
            self.values["MIXED_USER_USERNAME"], self.values["MIXED_USER_PASSWORD"]
        )
        self.compose("up", "-d", "agent-a", "agent-b", "agent-provider", timeout=180)
        for category, name in (
            ("postgresql", "pg-a"),
            ("postgresql", "pg-b"),
            ("postgresql", "pg-provider"),
            ("redis", "redis-b"),
            ("redis", "redis-provider"),
        ):
            self.wait_instance(category, name, True, timeout=90)
        self.assert_network_shape()

    def stop(self) -> None:

        try:
            proxy_log = self.compose("logs", "--no-color", "proxy", check=False).stdout
            log_path = REPO_ROOT / "logs" / "test-mixed-topology.proxy.log"
            log_path.parent.mkdir(parents=True, exist_ok=True)
            log_path.write_text(proxy_log, encoding="utf-8")
            for service in ("control", "agent-a", "agent-b", "agent-provider"):
                service_log = self.compose("logs", "--no-color", service, check=False).stdout
                (REPO_ROOT / "logs" / f"test-mixed-topology.{service}.log").write_text(
                    service_log, encoding="utf-8"
                )
        except OSError:
            log.warning("mixed topology proxy log save failed", exc_info=True)
        result = self.compose("down", "--remove-orphans", "--volumes", check=False)
        if result.returncode != 0:
            log.warning("mixed topology compose down failed: %s", result.stderr[-500:])
        try:
            shutil.rmtree(RUNTIME_DIR)
        except OSError:
            log.warning("mixed topology runtime cleanup failed", exc_info=True)

    def _wait_http_health(self) -> None:
        deadline = time.monotonic() + 180
        probe = requests.Session()
        probe.trust_env = False
        while time.monotonic() < deadline:
            try:
                response = probe.get(f"{self.base_url}/actuator/health", timeout=3)
                if response.status_code == 200 and response.json().get("status") == "UP":
                    return
            except (requests.RequestException, ValueError):
                pass
            time.sleep(1)
        raise AssertionError("mixed topology control plane did not become healthy in 180s")

    def _create_tenant_and_accounts(self) -> None:
        response = self.root.post(
            f"{self.base_url}/api/tenants",
            json={
                "tenantId": self.tenant_id,
                "sitePriority": [],
                "providerFallback": True,
                "providerSlotQuota": 8,
            },
            timeout=30,
        )
        assert response.status_code == 200, response_summary(response)
        for prefix, role, pool in (
            ("MIXED_USER", "USER", None),
            ("MIXED_AGENT_A", "AGENT", "TENANT"),
            ("MIXED_AGENT_B", "AGENT", "TENANT"),
            ("MIXED_AGENT_PROVIDER", "AGENT", "PROVIDER"),
        ):
            body: dict[str, Any] = {
                "username": self.values[f"{prefix}_USERNAME"],
                "nickName": self.values[f"{prefix}_USERNAME"],
                "password": self.values[f"{prefix}_PASSWORD"],
                "role": role,
            }
            if role == "AGENT":
                body["agentPool"] = pool
            if pool != "PROVIDER":
                body["tenantId"] = self.tenant_id
            created = self.root.post(f"{self.base_url}/api/users", json=body, timeout=30)
            assert created.status_code == 200, response_summary(created)

    def set_policy(self, sites: list[str], fallback: bool, quota: int = 8) -> None:
        response = self.root.put(
            f"{self.base_url}/api/tenants/{self.tenant_id}",
            json={"sitePriority": sites, "providerFallback": fallback, "providerSlotQuota": quota},
            timeout=30,
        )
        assert response.status_code == 200, response_summary(response)

    def acquire(self, payload: dict[str, Any], client_id: str | None = None, timeout: int = 90) -> requests.Response:
        body = dict(payload)
        if client_id is not None:
            body["clientId"] = client_id
        return self.user.post(f"{self.base_url}/api/slots", json=body, timeout=timeout)

    def acquire_ok(self, payload: dict[str, Any], client_id: str | None = None) -> dict[str, Any]:
        response = self.acquire(payload, client_id)
        assert response.status_code == 200, response_summary(response)
        slot = response.json()
        assert isinstance(slot, dict) and slot.get("slotId")
        self.slot_ids.append(slot["slotId"])
        return slot

    def release(self, slot: dict[str, Any]) -> None:
        response = self.user.delete(
            f"{self.base_url}/api/slots/{slot['slotId']}", timeout=45
        )
        assert response.status_code == 200, response_summary(response)
        self.slot_ids.remove(slot["slotId"])

    def release_all(self) -> None:
        for slot_id in list(self.slot_ids):
            try:
                response = self.user.delete(
                    f"{self.base_url}/api/slots/{slot_id}", timeout=45
                )
                if response.status_code in (200, 404):
                    self.slot_ids.remove(slot_id)
                else:
                    log.warning("mixed slot cleanup failed: HTTP %s", response.status_code)
            except requests.RequestException:
                log.warning("mixed slot cleanup request failed", exc_info=True)

    def agent_register(
        self,
        token: str,
        instances: list[dict[str, Any]],
        agent_version: str = "0.0.1",
    ) -> dict[str, Any]:

        parsed_url = urlparse(self.base_url)
        connection = _ws_connect(
            parsed_url.hostname or "127.0.0.1",
            parsed_url.port or 80,
            "/api/internal/dataplane/agent-ws",
            token,
        )
        try:
            _ws_send_call(
                connection,
                "agent.register",
                {"agentVersion": agent_version, "instances": instances},
                call_id=1,
            )
            response = _ws_receive_response(connection, call_id=1, timeout=15)
            assert response is not None, "agent.register timed out or peer closed without a response"
            if "error" in response:
                closed = _ws_expect_close(connection, timeout=15)
                assert closed == (1008, "register rejected"), (
                    f"rejected agent.register must close with 1008/register rejected, got {closed!r}"
                )
            return response
        finally:
            connection.close()

    def instance(self, category: str, name: str) -> dict[str, Any]:
        response = self.root.get(f"{self.base_url}/api/categories/{category}/instances", timeout=30)
        assert response.status_code == 200, response_summary(response)
        payload: Any = response.json()
        assert isinstance(payload, list)
        matches = [
            item for item in payload if isinstance(item, dict) and item.get("name") == name
        ]
        assert len(matches) == 1, f"instance {category}/{name} missing"
        return dict(matches[0])

    def wait_instance(self, category: str, name: str, healthy: bool, timeout: int = 45) -> None:
        deadline = time.monotonic() + timeout
        while time.monotonic() < deadline:
            try:
                if self.instance(category, name).get("healthy") is healthy:
                    return
            except AssertionError:

                pass
            time.sleep(0.5)
        raise AssertionError(f"instance {category}/{name} did not become healthy={healthy} in {timeout}s")

    def wait_b_health(self, healthy: bool, timeout: int = 45) -> None:
        self.wait_instance("postgresql", "pg-b", healthy, timeout)
        self.wait_instance("redis", "redis-b", healthy, timeout)

    def proxy_control(self, delay: float, cut: bool, draining: bool) -> None:
        response = self.proxy_session.post(
            f"{self.proxy_url}/control",
            json={"responseDelaySeconds": delay, "draining": draining, "cut": cut},
            timeout=10,
        )
        assert response.status_code == 200, response_summary(response)

    def cut_proxy(self) -> None:

        self.proxy_control(0, True, True)
        deadline = time.monotonic() + 10
        while time.monotonic() < deadline:
            response = self.proxy_session.get(f"{self.proxy_url}/state", timeout=3)
            state: Any = response.json()
            if (
                response.status_code == 200
                and isinstance(state, dict)
                and state.get("cut") is True
                and state.get("activeConnections") == 0
            ):
                return
            time.sleep(0.1)
        raise AssertionError("proxy did not abort all active management connections in 10s")

    def recover_proxy(self) -> None:
        self.proxy_control(0, False, False)

    def set_response_delay(self, seconds: float) -> None:
        self.proxy_control(seconds, False, False)

    def logs(self, service: str) -> str:
        return self.compose("logs", "--no-color", service).stdout

    def proxy_logs(self) -> str:
        return self.logs("proxy")

    def pg_schemas(self, service: str, suffix: str) -> list[str]:
        assert suffix.isalnum(), "schema suffix must be alphanumeric"
        result = self.compose(
            "exec",
            "-T",
            service,
            "psql",
            "-U",
            self.values["MIXED_PG_ADMIN_USERNAME"],
            "-d",
            "mixed",
            "-tAc",
            f"SELECT schema_name FROM information_schema.schemata WHERE schema_name LIKE '%{suffix}' ORDER BY schema_name",
        )
        return [line.strip() for line in result.stdout.splitlines() if line.strip()]

    def operation_marker(self) -> int:

        database = RUNTIME_DIR / "data" / "kailash.db"
        with sqlite3.connect(f"file:{database}?mode=ro", uri=True) as connection:
            row = connection.execute("SELECT COALESCE(MAX(rowid), 0) FROM ka_operation").fetchone()
        assert row is not None
        return int(row[0])

    def acquire_operation_statuses(self, after_rowid: int, op: str = "ACQUIRE") -> list[str]:

        database = RUNTIME_DIR / "data" / "kailash.db"
        with sqlite3.connect(f"file:{database}?mode=ro", uri=True) as connection:
            rows = connection.execute(
                "SELECT status FROM ka_operation WHERE op = ? AND rowid > ? ORDER BY rowid",
                (op, after_rowid),
            ).fetchall()
        return [str(row[0]) for row in rows]

    def container_id(self, service: str) -> str:
        return self.compose("ps", "-q", service).stdout.strip()

    def container_inspect(self, service: str) -> dict[str, Any]:
        result = subprocess.run(
            ["docker", "inspect", self.container_id(service)],
            capture_output=True,
            text=True,
            timeout=30,
            check=True,
        )
        payload: Any = json.loads(result.stdout)
        assert isinstance(payload, list) and len(payload) == 1 and isinstance(payload[0], dict)
        return dict(payload[0])

    def networks(self, service: str) -> set[str]:
        return set(self.container_inspect(service)["NetworkSettings"]["Networks"])

    def container_ip(self, service: str, network_suffix: str) -> str:
        networks = self.container_inspect(service)["NetworkSettings"]["Networks"]
        for name, settings in networks.items():
            if name.endswith(network_suffix):
                address = settings["IPAddress"]
                assert isinstance(address, str)
                return address
        raise AssertionError(f"{service} has no network ending {network_suffix}")

    def assert_network_shape(self) -> None:
        assert all(name.endswith("site-a") for name in self.networks("control"))
        assert all(name.endswith("site-b") for name in self.networks("agent-b"))
        assert any(name.endswith("site-a") for name in self.networks("proxy"))
        assert any(name.endswith("site-b") for name in self.networks("proxy"))

    def exec(self, service: str, *args: str) -> subprocess.CompletedProcess[str]:
        return self.compose("exec", "-T", service, *args, check=False, timeout=15)

    def secret_values(self) -> list[str]:
        return [self.values[key] for key in PASSWORD_KEYS]

@pytest.fixture(scope="session")
def topology() -> Any:

    values, tenant_id = prepare_environment()
    write_agent_configs()
    topo = Topology(values, tenant_id)
    try:
        topo.start()
        yield topo
    finally:
        if os.environ.get("MIXED_KEEP_STACK") != "1":
            topo.stop()
