#
# Copyright (c) 2026 Yiting Qiang
# SPDX-License-Identifier: BUSL-1.1
#

from __future__ import annotations

import re
import secrets
import socket
import stat
import subprocess
import threading
import time
from pathlib import Path
from typing import Any

import requests
import yaml
from fixtures import LOCAL_ENV, RUNTIME_DIR, Topology, read_env, response_summary

from e2e.kailash_e2e.slot_client import (
    assert_error_body,
    pg_payload,
    redis_payload,
    uniq,
)

def assert_placement(slot: dict[str, Any], instance: str, site: str | None, provider: bool) -> None:
    assert slot["instance"]["name"] == instance
    assert slot["instance"]["agentId"]
    assert slot.get("site") == site
    assert slot.get("provider") is provider

def redis_call(connection: socket.socket, reader: Any, *parts: object) -> Any:

    encoded = [str(part).encode("utf-8") for part in parts]
    request = f"*{len(encoded)}\r\n".encode("ascii")
    for value in encoded:
        request += f"${len(value)}\r\n".encode("ascii") + value + b"\r\n"
    connection.sendall(request)
    prefix = reader.read(1)
    if not prefix:
        raise AssertionError("redis connection closed before response")
    line = reader.readline()
    if not line.endswith(b"\r\n"):
        raise AssertionError("malformed redis response")
    payload = line[:-2]
    if prefix == b"+":
        return payload.decode("utf-8")
    if prefix == b"-":
        raise AssertionError(f"redis command rejected: {payload.decode('utf-8')}")
    if prefix == b":":
        return int(payload)
    if prefix == b"$":
        length = int(payload)
        if length == -1:
            return None
        data = reader.read(length)
        assert reader.read(2) == b"\r\n"
        return data
    raise AssertionError("unsupported redis response type")

def assert_redis_round_trip(slot: dict[str, Any]) -> None:

    connection: dict[str, Any] = slot["connection"]
    credentials = slot["credentials"]
    with socket.create_connection((connection["host"], connection["port"]), timeout=5) as sock:
        sock.settimeout(5)
        reader = sock.makefile("rb")
        assert redis_call(sock, reader, "AUTH", credentials["username"], credentials["password"]) == "OK"
        assert redis_call(sock, reader, "SELECT", slot["resourceName"]) == "OK"
        assert redis_call(sock, reader, "SET", "mixed-probe", "direct-ok") == "OK"
        assert redis_call(sock, reader, "GET", "mixed-probe") == b"direct-ok"

def wait_schema_count(topo: Topology, service: str, suffix: str, expected: int, timeout: int = 60) -> None:
    deadline = time.monotonic() + timeout
    while time.monotonic() < deadline:
        if len(topo.pg_schemas(service, suffix)) == expected:
            return
        time.sleep(0.5)
    raise AssertionError(
        f"{service} schemas with suffix {suffix} did not reach count={expected} in {timeout}s"
    )

def wait_log(topo: Topology, service: str, marker: int, text: str, timeout: int = 60) -> str:
    deadline = time.monotonic() + timeout
    while time.monotonic() < deadline:
        logs = topo.logs(service)[marker:]
        if text in logs:
            return logs
        time.sleep(0.5)
    raise AssertionError(f"{service} log did not contain {text!r} in {timeout}s")

def wait_new_proxy_connections(topo: Topology, marker: int, expected: int, timeout: int = 30) -> None:

    deadline = time.monotonic() + timeout
    while time.monotonic() < deadline:
        if topo.proxy_logs()[marker:].count("connection opened") >= expected:
            return
        time.sleep(0.2)
    raise AssertionError(f"proxy did not establish {expected} fresh connections in {timeout}s")

def rebind_events(topo: Topology, client_id: str, new_instance: str) -> list[dict[str, Any]]:
    params: dict[str, str | int] = {"eventType": "AFFINITY_REBIND", "size": 200}
    response = topo.root.get(
        f"{topo.base_url}/api/audit/events",
        params=params,
        timeout=30,
    )
    assert response.status_code == 200, response_summary(response)
    page: Any = response.json()
    assert isinstance(page, dict) and isinstance(page["items"], list)
    matches = [
        item
        for item in page["items"]
        if isinstance(item, dict)
        and isinstance(item.get("detail"), dict)
        and item["detail"].get("clientId") == client_id
        and item["detail"].get("newInstance") == new_instance
    ]
    assert len(matches) == 1, f"expected one REBIND audit for {client_id} -> {new_instance}"
    return [dict(matches[0])]

def agent_snap_files(topo: Topology) -> list[str]:

    result = topo.exec(
        "agent-b", "find", "/tmp/mixed-b-snapshots", "-maxdepth", "1", "-name", "*.snap"
    )
    return [line.strip() for line in result.stdout.splitlines() if line.strip()]

def wait_agent_snap_files(topo: Topology, expected: int, timeout: int = 90) -> list[str]:
    deadline = time.monotonic() + timeout
    files: list[str] = []
    while time.monotonic() < deadline:
        files = agent_snap_files(topo)
        if len(files) == expected:
            return files
        time.sleep(0.5)
    raise AssertionError(
        f"agent-b local .snap files did not reach count={expected} in {timeout}s, got: {files}"
    )

def test_01_b_only_category_and_direct_endpoint(topology: Topology) -> None:

    topology.set_policy(["site-b"], False)
    slot = topology.acquire_ok(redis_payload(300))
    assert_placement(slot, "redis-b", "site-b", False)
    assert_redis_round_trip(slot)
    topology.release(slot)

def test_02_shared_category_site_weight_affinity(topology: Topology) -> None:

    topology.set_policy([], True)
    weighted = topology.acquire_ok(pg_payload(f"w{uniq()}", [], 300))
    assert_placement(weighted, "pg-b", "site-b", False)
    topology.release(weighted)

    client_id = f"mixed-client-{uniq()}"
    topology.set_policy(["site-a", "site-b"], True)
    preferred = topology.acquire_ok(pg_payload(f"s{uniq()}", [], 300), client_id)
    assert_placement(preferred, "pg-a", "site-a", False)

    topology.set_policy([], True)
    affinity = topology.acquire_ok(pg_payload(f"a{uniq()}", [], 300), client_id)
    assert_placement(affinity, "pg-a", "site-a", False)
    assert affinity["slotId"] != preferred["slotId"]
    topology.release(affinity)
    topology.release(preferred)

def test_03_delay_timeout_and_late_acquire_compensation(topology: Topology) -> None:

    topology.set_policy(["site-b"], False)
    suffix = f"late{uniq()}"
    marker = len(topology.logs("control"))
    journal_marker = topology.operation_marker()
    topology.set_response_delay(18)
    started = time.monotonic()
    response = topology.acquire(pg_payload(suffix, [], 300))
    elapsed = time.monotonic() - started
    assert response.status_code == 503, response_summary(response)
    assert_error_body(response, "kailash.agent.operation_timeout")
    assert 10 <= elapsed < 40, f"timeout should come from the 15s operation window, got {elapsed:.1f}s"

    assert topology.acquire_operation_statuses(journal_marker) == ["CANCELLED"]
    assert "wait timed out" in topology.logs("control")[marker:]

    wait_log(topology, "control", marker, "late result recorded", timeout=60)
    wait_log(topology, "control", marker, "compensation created", timeout=30)
    assert topology.acquire_operation_statuses(journal_marker) == ["CANCELLED"]

    schemas = topology.pg_schemas("postgres-b", suffix)
    assert len(schemas) == 1, f"late ACQUIRE should create exactly one schema, got {schemas}"

    topology.recover_proxy()
    wait_schema_count(topology, "postgres-b", suffix, 0, timeout=60)
    assert "compensation created" in topology.logs("control")[marker:]

def test_04_disconnect_failover_and_b_only_provider_fallback(topology: Topology) -> None:

    topology.set_policy(["site-b", "site-a"], True)
    topology.cut_proxy()
    topology.wait_b_health(False, timeout=20)

    shared = topology.acquire_ok(pg_payload(f"f{uniq()}", [], 300))
    assert_placement(shared, "pg-a", "site-a", False)
    b_only = topology.acquire_ok(redis_payload(300))
    assert_placement(b_only, "redis-provider", None, True)
    topology.release(shared)
    topology.release(b_only)

    topology.recover_proxy()
    topology.wait_b_health(True, timeout=30)

def test_05_disconnect_fails_fast_without_resource(topology: Topology) -> None:

    topology.set_policy(["site-b"], False)
    suffix = f"ff{uniq()}"
    slot = topology.acquire_ok(pg_payload(suffix, [], 300))
    assert_placement(slot, "pg-b", "site-b", False)
    topology.cut_proxy()
    topology.wait_b_health(False, timeout=20)
    journal_marker = topology.operation_marker()
    failed = topology.user.delete(
        f"{topology.base_url}/api/slots/{slot['slotId']}",
        timeout=45,
    )
    assert failed.status_code == 503, response_summary(failed)
    assert_error_body(failed, "kailash.agent.disconnected")

    assert topology.acquire_operation_statuses(journal_marker, op="DEPROVISION") == []
    assert len(topology.pg_schemas("postgres-b", suffix)) == 1
    topology.recover_proxy()
    topology.wait_b_health(True, timeout=30)

    topology.release(slot)
    wait_schema_count(topology, "postgres-b", suffix, 0)

def test_06_provider_quota_and_disabled_rejection(topology: Topology) -> None:

    topology.set_policy(["site-b"], True, quota=1)
    topology.cut_proxy()
    topology.wait_b_health(False, timeout=20)

    first = topology.acquire_ok(redis_payload(300))
    assert_placement(first, "redis-provider", None, True)
    quota = topology.acquire(redis_payload(300))
    assert quota.status_code == 409, response_summary(quota)
    assert_error_body(quota, "kailash.slot.placement_conflict")
    assert "quota exhausted" in quota.text

    topology.set_policy(["site-b"], False, quota=1)
    disabled = topology.acquire(redis_payload(300))
    assert disabled.status_code == 409, response_summary(disabled)
    assert_error_body(disabled, "kailash.slot.placement_conflict")
    assert "provider fallback disabled" in disabled.text
    topology.release(first)
    topology.recover_proxy()
    topology.wait_b_health(True, timeout=30)

def test_07_physical_direction_and_no_control_plane_takeover(topology: Topology) -> None:

    topology.assert_network_shape()
    agent_ip = topology.container_ip("agent-b", "site-b")
    pg_ip = topology.container_ip("postgres-b", "site-b")

    direct_management = topology.exec(
        "control", "curl", "-fsS", "--connect-timeout", "1", "--max-time", "2",
        f"http://{agent_ip}:18081/actuator/health",
    )
    assert direct_management.returncode != 0, "control plane unexpectedly reached agent B management port"
    direct_data = topology.exec(
        "control", "timeout", "3", "bash", "-c", f"</dev/tcp/{pg_ip}/5432"
    )
    assert direct_data.returncode != 0, "control plane unexpectedly reached site-b PostgreSQL"
    assert topology.exec("control", "getent", "hosts", "agent-b").returncode != 0
    assert topology.exec("agent-b", "getent", "hosts", "control").returncode != 0
    via_proxy = topology.exec(
        "agent-b", "curl", "-fsS", "--max-time", "5", "http://proxy:18080/actuator/health"
    )
    assert via_proxy.returncode == 0, via_proxy.stderr[-300:]

    topology.cut_proxy()
    topology.wait_b_health(False, timeout=20)
    cut_probe = topology.exec(
        "control", "curl", "-fsS", "--connect-timeout", "1", "--max-time", "2",
        f"http://{agent_ip}:18081/actuator/health",
    )
    assert cut_probe.returncode != 0
    topology.set_policy(["site-b"], False)
    takeover = topology.acquire(pg_payload(f"iso{uniq()}", [], 300))
    assert takeover.status_code == 409, response_summary(takeover)
    assert_error_body(takeover, "kailash.slot.placement_conflict")
    topology.recover_proxy()
    topology.wait_b_health(True, timeout=30)

def test_08_proxy_log_has_no_credentials(topology: Topology) -> None:

    logs = topology.proxy_logs()
    assert "connection opened" in logs
    assert "connection closed" in logs
    lowered = logs.lower()
    for forbidden in ("bearer", "token", "password", "authorization", "credential"):
        assert forbidden not in lowered, f"proxy log contains forbidden authentication word: {forbidden}"
    for secret in topology.secret_values():
        assert secret not in logs, "proxy log contains an actual generated credential"

def test_09_credential_governance(topology: Topology) -> None:

    pattern = (
        "(password|passwd|token|secret)[[:space:]]*[:=][[:space:]]*"
        "[\"'][^\"']{4,}[\"']"
    )
    result = subprocess.run(
        ["git", "grep", "--untracked", "-n", "-I", "-E", pattern, "--", "mixed-topology"],
        cwd=Path(__file__).resolve().parents[1],
        capture_output=True,
        text=True,
        timeout=30,
        check=False,
    )
    assert result.returncode in (0, 1), result.stderr
    hardcoded = [line for line in result.stdout.splitlines() if "${" not in line]
    assert not hardcoded, "plaintext credential assignments found:\n" + "\n".join(hardcoded)

    source_result = subprocess.run(
        ["git", "ls-files", "--cached", "--others", "--exclude-standard", "--", "mixed-topology"],
        cwd=Path(__file__).resolve().parents[1],
        capture_output=True,
        text=True,
        timeout=30,
        check=True,
    )
    source_paths = [Path(__file__).resolve().parents[1] / line for line in source_result.stdout.splitlines()]
    assert source_paths
    source_text = "\n".join(path.read_text(encoding="utf-8") for path in source_paths)
    for secret in topology.secret_values():
        assert secret not in source_text, "a generated credential leaked into versionable source"

    secret_files = [LOCAL_ENV, RUNTIME_DIR / ".env.runtime", *(RUNTIME_DIR.glob("agent-*.yml"))]
    for path in secret_files:
        assert stat.S_IMODE(path.stat().st_mode) == 0o600, f"{path} must be mode 600"
    for agent_yml in RUNTIME_DIR.glob("agent-*.yml"):
        document = yaml.safe_load(agent_yml.read_text(encoding="utf-8"))
        agent = document["agent"]
        assert agent["username"].startswith("${MIXED_AGENT_")
        assert agent["password"].startswith("${MIXED_AGENT_")
        for instance in agent["instances"]:
            assert instance["admin-password"].startswith("${MIXED_")
        for secret in topology.secret_values():
            assert secret not in agent_yml.read_text(encoding="utf-8")
    assert read_env(LOCAL_ENV)["MIXED_TOPOLOGY_SECRET_SEED"]

def test_10_affinity_provider_rebind_and_site_recovery(topology: Topology) -> None:

    topology.set_policy(["site-b"], True)
    client_id = f"cross-affinity-{uniq()}"
    original = topology.acquire_ok(pg_payload(f"o{uniq()}", [], 300), client_id)
    assert_placement(original, "pg-b", "site-b", False)

    topology.cut_proxy()
    topology.wait_b_health(False, timeout=20)
    fallback = topology.acquire_ok(pg_payload(f"p{uniq()}", [], 300), client_id)
    assert_placement(fallback, "pg-provider", None, True)
    fallback_events = rebind_events(topology, client_id, "pg-provider")
    assert fallback_events[0]["eventType"] == "AFFINITY_REBIND"

    proxy_marker = len(topology.proxy_logs())
    topology.recover_proxy()
    topology.wait_b_health(True, timeout=30)

    wait_new_proxy_connections(topology, proxy_marker, expected=1)
    recovered = topology.acquire_ok(pg_payload(f"r{uniq()}", [], 300), client_id)
    assert_placement(recovered, "pg-b", "site-b", False)
    recovered_events = rebind_events(topology, client_id, "pg-b")
    assert recovered_events[0]["eventType"] == "AFFINITY_REBIND"
    topology.release(recovered)
    topology.release(fallback)
    topology.release(original)

def test_11_inflight_disconnect_reconcile_compensates(topology: Topology) -> None:

    topology.set_policy(["site-b"], False)
    suffix = f"rec{uniq()}"
    responses: list[requests.Response] = []
    errors: list[Exception] = []

    def acquire_in_background() -> None:
        try:
            responses.append(
                topology.acquire(pg_payload(suffix, ["SELECT pg_sleep(8)"], 300), timeout=60)
            )
        except Exception as exc:  # noqa: BLE001 - 测试线程须把异常带回主线程断言
            errors.append(exc)

    agent_marker = len(topology.logs("agent-b"))
    journal_marker = topology.operation_marker()
    thread = threading.Thread(target=acquire_in_background, daemon=True)
    thread.start()

    wait_log(topology, "agent-b", agent_marker, "received operation", timeout=30)
    topology.cut_proxy()
    topology.wait_b_health(False, timeout=20)
    thread.join(timeout=30)
    assert not thread.is_alive(), "acquire should fail immediately when the agent link drops in-flight"
    assert not errors, f"background acquire failed unexpectedly: {errors}"
    assert len(responses) == 1
    response = responses[0]
    assert response.status_code == 503, response_summary(response)
    assert_error_body(response, "kailash.agent.disconnected")

    assert topology.acquire_operation_statuses(journal_marker, op="PROVISION") == ["DISCONNECTED"]

    wait_log(topology, "agent-b", agent_marker, " succeeded", timeout=60)
    assert len(topology.pg_schemas("postgres-b", suffix)) == 1

    control_marker = len(topology.logs("control"))
    topology.recover_proxy()

    topology.wait_b_health(True, timeout=30)

    wait_log(topology, "control", control_marker, "reconnect reconcile finished", timeout=60)
    wait_log(topology, "control", control_marker, "compensation created", timeout=30)
    wait_schema_count(topology, "postgres-b", suffix, 0, timeout=60)
    assert topology.acquire_operation_statuses(journal_marker, op="PROVISION") == ["SUCCEEDED"]

def test_12_cross_slot_parallelism(topology: Topology) -> None:

    topology.set_policy(["site-b"], False)

    slots = [topology.acquire_ok(pg_payload(f"par{uniq()}", [], 300)) for _ in range(2)]

    sleep_seconds = 6
    errors: list[Exception] = []

    def provision(slot: dict[str, Any]) -> None:
        try:
            response = topology.user.post(
                f"{topology.base_url}/api/slots/{slot['slotId']}/provision",
                json={
                    "spec": {
                        "category": "postgresql",
                        "seedSql": [f"SELECT pg_sleep({sleep_seconds})"],
                    }
                },
                timeout=60,
            )
            assert response.status_code == 200, response_summary(response)
        except Exception as exc:  # noqa: BLE001 - 测试线程须把异常带回主线程断言
            errors.append(exc)

    started = time.monotonic()
    threads = [
        threading.Thread(target=provision, args=(slot,), daemon=True)
        for slot in slots
    ]
    for thread in threads:
        thread.start()
    for thread in threads:
        thread.join(timeout=60)
    elapsed = time.monotonic() - started
    assert not errors, f"parallel provisions failed: {errors}"

    assert elapsed >= sleep_seconds - 0.5, f"ops finished too fast, expected ~{sleep_seconds}s, got {elapsed:.1f}s"
    assert elapsed < 2 * sleep_seconds - 2, (
        f"two long ops took {elapsed:.1f}s — serialized instead of running in parallel across slots"
    )
    for slot in slots:
        topology.release(slot)

def test_13_late_result_on_live_connection_compensates(topology: Topology) -> None:

    topology.set_policy(["site-b"], False)
    suffix = f"slow{uniq()}"
    marker = len(topology.logs("control"))
    journal_marker = topology.operation_marker()
    started = time.monotonic()
    response = topology.acquire(pg_payload(suffix, ["SELECT pg_sleep(20)"], 300), timeout=90)
    elapsed = time.monotonic() - started
    assert response.status_code == 503, response_summary(response)
    assert_error_body(response, "kailash.agent.operation_timeout")
    assert 13 <= elapsed < 30, f"timeout should come from the 15s operation window, got {elapsed:.1f}s"
    assert topology.acquire_operation_statuses(journal_marker, op="PROVISION") == ["CANCELLED"]
    assert "wait timed out" in topology.logs("control")[marker:]

    wait_log(topology, "control", marker, "late result recorded", timeout=60)
    wait_log(topology, "control", marker, "compensation created", timeout=30)
    wait_schema_count(topology, "postgres-b", suffix, 0, timeout=60)

    assert topology.acquire_operation_statuses(journal_marker, op="PROVISION") == ["CANCELLED"]

def test_14_snapshot_delete_push_cleans_agent_local(topology: Topology) -> None:

    topology.set_policy(["site-b"], False)
    slot = topology.acquire_ok(redis_payload(300))
    created = topology.user.post(
        f"{topology.base_url}/api/slots/{slot['slotId']}/snapshot", json={}, timeout=60
    )
    assert created.status_code == 200, response_summary(created)
    snapshot = created.json()
    assert isinstance(snapshot, dict) and snapshot.get("snapshotId")

    wait_agent_snap_files(topology, 1)

    time.sleep(65)
    deleted = topology.user.delete(
        f"{topology.base_url}/api/snapshots/{snapshot['snapshotId']}", timeout=30
    )
    assert deleted.status_code == 200, response_summary(deleted)

    wait_agent_snap_files(topology, 0)
    topology.release(slot)

def test_15_agent_register_routing_categories_and_validation_surface(topology: Topology) -> None:

    username = f"mr{uniq()}"
    password = secrets.token_urlsafe(24)
    created = topology.root.post(
        f"{topology.base_url}/api/users",
        json={
            "username": username,
            "nickName": username,
            "password": password,
            "role": "AGENT",
            "agentPool": "PROVIDER",
        },
        timeout=30,
    )
    assert created.status_code == 200, response_summary(created)

    with topology._session(username, password) as agent_session:
        authorization = agent_session.headers["Authorization"]
    assert authorization.startswith("Bearer ")
    token = authorization.removeprefix("Bearer ")

    accepted_specs = [
        {
            "name": "pinned-agent-accepted",
            "category": "redis-pinned",
            "version": None,
            "endpoint": "redis://172.30.240.12:6379",
            "managementUrl": None,
            "capacity": 12,
        },
        {
            "name": "ns-agent-accepted",
            "category": "redis-ns",
            "version": None,
            "endpoint": "redis://172.30.240.12:6379",
            "managementUrl": None,
            "capacity": 12,
        },
    ]
    accepted = topology.agent_register(token, accepted_specs)
    assert isinstance(accepted, dict) and "result" in accepted and "error" not in accepted, accepted
    result = accepted["result"]
    assert isinstance(result, dict), result
    assert isinstance(result.get("engineVersion"), str), result
    assert re.fullmatch(r"\d+\.\d+\.\d+", result["engineVersion"]), result
    heartbeat_interval = result.get("heartbeatIntervalSeconds")
    assert isinstance(heartbeat_interval, int) and not isinstance(heartbeat_interval, bool), result
    assert heartbeat_interval > 0, result
    for category, name in (
        ("redis-pinned", "pinned-agent-accepted"),
        ("redis-ns", "ns-agent-accepted"),
    ):
        topology.instance(category, name)

    invalid_spec = {
        "name": "pinned-agent-badversion",
        "category": "redis-pinned",
        "version": "9.9",
        "endpoint": "redis://172.30.240.12:6379",
        "managementUrl": None,
        "capacity": 12,
    }
    rejected = topology.agent_register(token, [invalid_spec])
    assert isinstance(rejected, dict) and "error" in rejected and "result" not in rejected, rejected
    error = rejected["error"]
    assert isinstance(error, dict) and error.get("code") == -32000, rejected
    error_data = error.get("data")
    assert isinstance(error_data, dict) and error_data.get("httpStatus") == 400, rejected
    listed = topology.root.get(
        f"{topology.base_url}/api/categories/redis-pinned/instances", timeout=30
    )
    assert listed.status_code == 200, response_summary(listed)
    names = {item["name"] for item in listed.json()}
    assert "pinned-agent-badversion" not in names, "rejected declaration must not persist"

    newer_spec = dict(invalid_spec, name="pinned-agent-newer", version="8")
    incompatible = topology.agent_register(token, [newer_spec], agent_version="999999999.0.0")
    assert isinstance(incompatible, dict) and "error" in incompatible, incompatible
    error = incompatible["error"]
    assert isinstance(error, dict) and error.get("code") == -32000, incompatible
    error_data = error.get("data")
    assert isinstance(error_data, dict), incompatible
    assert error_data.get("httpStatus") == 409, incompatible
    assert error_data.get("messageKey") == "kailash.agent.version_incompatible", incompatible
    listed = topology.root.get(
        f"{topology.base_url}/api/categories/redis-pinned/instances", timeout=30
    )
    assert listed.status_code == 200, response_summary(listed)
    names = {item["name"] for item in listed.json()}
    assert "pinned-agent-newer" not in names, "version-incompatible declaration must not persist"

    assert topology.instance("postgresql", "pg-provider")["healthy"] is True
    assert topology.instance("redis", "redis-provider")["healthy"] is True

def test_16_bad_seed_cleans_real_schema_before_abort(topology: Topology) -> None:

    topology.set_policy(["site-b"], False)
    suffix = f"badseed{uniq()}"

    def slot_roles() -> set[str]:
        result = topology.compose(
            "exec",
            "-T",
            "postgres-b",
            "psql",
            "-U",
            topology.values["MIXED_PG_ADMIN_USERNAME"],
            "-d",
            "mixed",
            "-tAc",
            "SELECT rolname FROM pg_roles WHERE rolname LIKE 'ku_%' ORDER BY rolname",
        )
        return {line.strip() for line in result.stdout.splitlines() if line.strip()}

    roles_before = slot_roles()
    agent_marker = len(topology.logs("agent-b"))
    control_marker = len(topology.logs("control"))
    response = topology.acquire(
        pg_payload(suffix, ["SELECT 1", "THIS IS NOT VALID SQL"], 300)
    )

    assert response.status_code == 500, response_summary(response)
    assert_error_body(response, "kailash.slot.provision_failed")

    wait_log(topology, "control", control_marker, "acquire failed", timeout=60)
    wait_schema_count(topology, "postgres-b", suffix, 0, timeout=60)
    assert slot_roles() == roles_before

    wait_log(topology, "agent-b", agent_marker, "deprovision ok", timeout=60)
    control_logs = topology.logs("control")[control_marker:]
    agent_logs = topology.logs("agent-b")[agent_marker:]
    assert "deprovision skipped" not in agent_logs
    assert "httpStatus=400" not in agent_logs
    assert not re.search(r"operation deprovision on slot[^\n]*failed", agent_logs)
    assert "acquire abort deprovision failed" not in control_logs
