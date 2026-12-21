#
# Copyright (c) 2026 Yiting Qiang
# SPDX-License-Identifier: BUSL-1.1
#

from __future__ import annotations

import json
import logging
import os
import subprocess
import sys
import time
import urllib.error
import urllib.request
from pathlib import Path
from types import ModuleType, SimpleNamespace, TracebackType
from typing import Any

import probe_loopback as pl
import pytest
import requests

@pytest.fixture()
def cfg(tmp_path: Path) -> pl.ProbeConfig:

    cli = tmp_path / "src-cli"
    chisel = tmp_path / "src-chisel"
    cli.write_bytes(b"fake-cli")
    chisel.write_bytes(b"fake-chisel")
    return pl.ProbeConfig(
        cli=cli,
        chisel=chisel,
        server="srv:49100",
        api_base="http://api:48080",
        socks_port=11081,
        user="tester",
        password="pw",
        timeout_s=1.0,
        work_dir=tmp_path / "work",
        keep_work_dir=False,
        extra_target_ip=None,
    )

def test_make_marker_has_prefix_and_is_random() -> None:
    marker: str = pl._make_marker("loopback")
    assert marker.startswith("tunnel-probe-loopback-")
    assert pl._make_marker("loopback") != marker

def _status_json(**overrides: Any) -> str:
    base: dict[str, Any] = {
        "schemaVersion": 1,
        "configState": "valid",
        "serviceState": "running",
        "connectionState": "connected",
        "server": "tunnel.example.com:49100",
        "socksPort": 11081,
        "runId": "1734013200123456789-a1b2c3",
        "deniedDials": 0,
        "restartPending": False,
        "lastError": "",
        "clientVersion": "probe",
        "chiselVersion": "1.12.0-wx.2",
        "stateChangedAt": "2026-12-12T08:00:00Z",
    }
    base.update(overrides)
    return json.dumps(base)

def test_parse_status_output_maps_fields() -> None:
    status = pl.parse_status_output(_status_json() + "\n")
    assert status.config_state == "valid"
    assert status.service_state == "running"
    assert status.connection_state == "connected"
    assert status.denied_dials == 0
    assert status.run_id == "1734013200123456789-a1b2c3"
    assert status.restart_pending is False
    assert status.socks_port == 11081
    assert status.server == "tunnel.example.com:49100"

def test_parse_status_output_picks_json_line_from_mixed_output() -> None:

    mixed = f"some diagnostic line\n{_status_json()}\n"
    assert pl.parse_status_output(mixed).connection_state == "connected"

def test_parse_status_output_rejects_newer_schema() -> None:
    with pytest.raises(pl.ProbeError, match="版本过新"):
        pl.parse_status_output(_status_json(schemaVersion=2))

def test_parse_status_output_rejects_missing_field() -> None:
    body = json.loads(_status_json())
    del body["connectionState"]
    with pytest.raises(pl.ProbeError, match="缺字段"):
        pl.parse_status_output(json.dumps(body))

def test_parse_status_output_rejects_output_without_json() -> None:
    with pytest.raises(pl.ProbeError, match="没有 JSON 对象"):
        pl.parse_status_output("not json at all")

def test_status_summary_contains_key_fields() -> None:
    summary = pl.parse_status_output(_status_json(deniedDials=3, lastError="boom")).summary()
    assert "deniedDials=3" in summary
    assert "lastError='boom'" in summary

def test_expected_layout_linux(monkeypatch: pytest.MonkeyPatch, tmp_path: Path) -> None:
    monkeypatch.setattr(sys, "platform", "linux")
    layout = pl.expected_layout(tmp_path)
    assert layout.cli == tmp_path / ".local" / "bin" / "kailash-tunnel-client"
    assert layout.chisel == tmp_path / ".local" / "share" / "kailash-tunnel-client" / "chisel"
    assert layout.config_file == tmp_path / ".config" / "kailash-tunnel-client" / "client.env"
    assert layout.state_dir == tmp_path / ".local" / "state" / "kailash-tunnel-client"

def test_expected_layout_darwin(monkeypatch: pytest.MonkeyPatch, tmp_path: Path) -> None:
    monkeypatch.setattr(sys, "platform", "darwin")
    layout = pl.expected_layout(tmp_path)
    macos = tmp_path / "Applications" / "Kailash Tunnel Client.app" / "Contents" / "MacOS"
    assert layout.cli == macos / "kailash-tunnel-client"
    assert layout.chisel == macos / "chisel"
    support = tmp_path / "Library" / "Application Support" / "Kailash Tunnel Client"
    assert layout.config_file == support / "client.env"
    assert layout.state_dir == support

def test_expected_layout_windows(monkeypatch: pytest.MonkeyPatch, tmp_path: Path) -> None:
    monkeypatch.setattr(sys, "platform", "win32")
    layout = pl.expected_layout(tmp_path)
    programs = tmp_path / "Programs" / "Kailash Tunnel Client"
    state = tmp_path / "Kailash Tunnel Client"
    assert layout.cli == programs / "kailash-tunnel-client.exe"
    assert layout.chisel == programs / "chisel.exe"
    assert layout.config_file == state / "client.env"
    assert layout.state_dir == state

def test_expected_layout_rejects_unknown_platform(monkeypatch: pytest.MonkeyPatch, tmp_path: Path) -> None:
    monkeypatch.setattr(sys, "platform", "sunos")
    with pytest.raises(pl.ProbeError, match="不受支持"):
        pl.expected_layout(tmp_path)

def test_client_env_points_all_home_keys(monkeypatch: pytest.MonkeyPatch, tmp_path: Path) -> None:
    monkeypatch.setenv("HOME", "/real/home")
    monkeypatch.setenv("USERPROFILE", "/real/home")
    monkeypatch.setenv("LOCALAPPDATA", "/real/home")
    env = pl.client_env(tmp_path)
    assert env["HOME"] == str(tmp_path)
    assert env["USERPROFILE"] == str(tmp_path)
    assert env["LOCALAPPDATA"] == str(tmp_path)

def test_stage_installed_files_copies_and_chmods(
    monkeypatch: pytest.MonkeyPatch, tmp_path: Path, cfg: pl.ProbeConfig
) -> None:
    monkeypatch.setattr(sys, "platform", "linux")
    home = tmp_path / "home"
    home.mkdir()
    layout = pl.stage_installed_files(cfg, home)
    assert layout.cli.read_bytes() == b"fake-cli"
    assert layout.chisel.read_bytes() == b"fake-chisel"
    assert layout.cli.stat().st_mode & 0o111

def test_wait_until_returns_immediately_when_predicate_true() -> None:
    start = time.monotonic()
    pl.wait_until(step=1, what="条件", predicate=lambda: True, timeout_s=0.2, poll_s=0.02)
    assert time.monotonic() - start < 0.15

def test_wait_until_reports_step_and_what_on_timeout() -> None:
    with pytest.raises(pl.ProbeTimeout) as excinfo:
        pl.wait_until(
            step=5,
            what="deniedDials 增加",
            predicate=lambda: False,
            timeout_s=0.2,
            poll_s=0.02,
            snapshot=lambda: "快照内容",
        )
    message = str(excinfo.value)
    assert "第 5 步" in message
    assert "deniedDials 增加" in message
    assert "快照内容" in message

def test_wait_until_keeps_polling_through_predicate_errors() -> None:
    calls: list[int] = []

    def flaky() -> bool:
        calls.append(1)
        if len(calls) < 3:
            raise RuntimeError("暂时不行")
        return True

    pl.wait_until(step=1, what="条件", predicate=flaky, timeout_s=2.0, poll_s=0.01)
    assert len(calls) == 3

def _http_get(url: str) -> tuple[int, str]:
    with urllib.request.urlopen(url, timeout=5) as resp:  # noqa: S310  测试自起的本地服务
        return resp.status, resp.read().decode("utf-8")

def test_marker_http_server_serves_markers(tmp_path: Path) -> None:
    server = pl.MarkerHttpServer("mark-loop", "mark-extra")
    port = server.start()
    try:
        status, loopback_body = _http_get(f"http://127.0.0.1:{port}/loopback")
        assert status == 200 and "mark-loop" in loopback_body
        assert "mark-extra" not in loopback_body
        status, extra_body = _http_get(f"http://127.0.0.1:{port}/extra")
        assert status == 200 and "mark-extra" in extra_body
        assert "mark-loop" not in extra_body
        with pytest.raises(urllib.error.HTTPError):
            _http_get(f"http://127.0.0.1:{port}/other")
    finally:
        server.shutdown()

def test_marker_http_server_port_property_and_double_shutdown() -> None:
    server = pl.MarkerHttpServer("a", "b")
    with pytest.raises(pl.ProbeError, match="还没启动"):
        _ = server.port
    port = server.start()
    assert server.port == port
    server.shutdown()
    server.shutdown()

def test_marker_http_server_rejects_double_start() -> None:
    server = pl.MarkerHttpServer("a", "b")
    server.start()
    try:
        with pytest.raises(pl.ProbeError, match="已经启动"):
            server.start()
    finally:
        server.shutdown()

def _sleep_tunnel(tmp_path: Path) -> pl.TunnelProcess:

    return pl.TunnelProcess(
        dict(os.environ),
        Path(sys.executable),
        tmp_path / "fallback.log",
        argv=[sys.executable, "-c", "import time; time.sleep(60)"],
    )

def test_tunnel_process_stop_is_idempotent_when_not_started(tmp_path: Path) -> None:
    tunnel = _sleep_tunnel(tmp_path)
    tunnel.stop()
    assert tunnel.running is False

def test_tunnel_process_start_stop_kills_process(tmp_path: Path) -> None:
    tunnel = _sleep_tunnel(tmp_path)
    tunnel.start()
    assert tunnel.running
    tunnel.stop()
    assert not tunnel.running

def test_tunnel_process_rejects_second_start_while_running(tmp_path: Path) -> None:
    tunnel = _sleep_tunnel(tmp_path)
    tunnel.start()
    try:
        with pytest.raises(pl.ProbeError, match="拒绝再 spawn"):
            tunnel.start()
    finally:
        tunnel.stop()

def _make_fake_cli(tmp_path: Path, stdout: str, exit_code: int) -> tuple[Path, Path]:

    capture = tmp_path / "stdin-capture.json"
    script = (
        "#!/usr/bin/env python3\n"
        "import sys, pathlib\n"
        f"pathlib.Path({str(capture)!r}).write_bytes(sys.stdin.buffer.read())\n"
        f"sys.stdout.write({stdout!r})\n"
        f"sys.exit({exit_code})\n"
    )
    fake = tmp_path / "fake-cli"
    fake.write_text(script, encoding="utf-8")
    fake.chmod(0o755)
    return fake, capture

def test_configure_tunnel_sends_camelcase_keys_via_stdin(tmp_path: Path) -> None:
    fake, capture = _make_fake_cli(
        tmp_path, '{"configSaved":true,"restarted":false,"failStep":"","error":""}\n', 0
    )
    pl.configure_tunnel(dict(os.environ), fake, "srv:49100", "tester", "pw-secret", 11081, ["10.0.0.5:80"])
    sent = json.loads(capture.read_text(encoding="utf-8"))
    assert sent == {
        "server": "srv:49100",
        "user": "tester",
        "password": "pw-secret",
        "socksPort": 11081,
        "extraDialTargets": ["10.0.0.5:80"],
    }

def test_configure_tunnel_raises_on_validate_failure(tmp_path: Path) -> None:
    fake, _ = _make_fake_cli(
        tmp_path,
        '{"configSaved":false,"restarted":false,"failStep":"validate","error":"KAILASH_CLIENT_USER: 不能为空"}\n',
        20,
    )
    with pytest.raises(pl.ProbeError, match="validate"):
        pl.configure_tunnel(dict(os.environ), fake, "srv:49100", "", "pw", 11081, [])

def test_configure_tunnel_raises_without_json_output(tmp_path: Path) -> None:
    fake, _ = _make_fake_cli(tmp_path, " boom\n", 1)
    with pytest.raises(pl.ProbeError, match="没有输出 JSON"):
        pl.configure_tunnel(dict(os.environ), fake, "srv:49100", "u", "p", 1, [])

def test_query_status_raises_on_nonzero_exit(tmp_path: Path) -> None:
    fake, _ = _make_fake_cli(tmp_path, "", 3)
    with pytest.raises(pl.ProbeError, match="退出码 3"):
        pl.query_status(dict(os.environ), fake)

def test_query_status_surfaces_field_errors(tmp_path: Path) -> None:
    fake, _ = _make_fake_cli(tmp_path, json.dumps({"schemaVersion": 1}) + "\n", 0)
    with pytest.raises(pl.ProbeError, match="缺字段"):
        pl.query_status(dict(os.environ), fake)

@pytest.mark.skipif(sys.platform != "linux", reason="systemd 探测仅在 linux 有意义")
def test_assert_no_installed_instance_passes_on_clean_linux() -> None:
    pl.assert_no_installed_instance()

@pytest.mark.skipif(sys.platform != "linux", reason="systemd 探测仅在 linux 有意义")
def test_assert_no_installed_instance_rejects_when_unit_exists(
    monkeypatch: pytest.MonkeyPatch,
) -> None:
    class FakeCompleted:
        returncode = 0
        stdout = ""
        stderr = ""

    monkeypatch.setattr("probe_loopback.subprocess.run", lambda *a, **kw: FakeCompleted())
    with pytest.raises(pl.ProbeError, match="已安装"):
        pl.assert_no_installed_instance()

def _base_args(tmp_path: Path) -> list[str]:
    cli = tmp_path / "cli"
    chisel = tmp_path / "chisel"
    cli.write_bytes(b"cli")
    chisel.write_bytes(b"chisel")
    return ["--cli", str(cli), "--chisel", str(chisel)]

def _env_full(monkeypatch: pytest.MonkeyPatch) -> None:
    monkeypatch.setenv("KAILASH_CLIENT_USER", "u")
    monkeypatch.setenv("KAILASH_CLIENT_PASSWORD", "p")
    monkeypatch.setenv("KAILASH_TUNNEL_SERVER", "s:1")
    monkeypatch.setenv("KAILASH_SOCKS_PORT", "1")
    monkeypatch.setenv("KAILASH_BASE_URL", "http://a")

def test_parse_args_reads_defaults_from_env(
    monkeypatch: pytest.MonkeyPatch, tmp_path: Path
) -> None:
    monkeypatch.setenv("KAILASH_CLIENT_USER", "tester")
    monkeypatch.setenv("KAILASH_CLIENT_PASSWORD", "pw")
    monkeypatch.setenv("KAILASH_TUNNEL_SERVER", "tunnel.example.com:49100")
    monkeypatch.setenv("KAILASH_HOST", "tunnel.example.com")
    monkeypatch.setenv("KAILASH_API_PORT", "48080")
    monkeypatch.setenv("KAILASH_SOCKS_PORT", "11081")
    monkeypatch.delenv("KAILASH_BASE_URL", raising=False)
    cfg = pl.parse_args(_base_args(tmp_path))
    assert cfg.server == "tunnel.example.com:49100"
    assert cfg.api_base == "http://tunnel.example.com:48080"
    assert cfg.socks_port == 11081
    assert cfg.user == "tester"
    assert cfg.keep_work_dir is False

def test_parse_args_explicit_flags_win(monkeypatch: pytest.MonkeyPatch, tmp_path: Path) -> None:
    monkeypatch.setenv("KAILASH_CLIENT_USER", "tester")
    monkeypatch.setenv("KAILASH_CLIENT_PASSWORD", "pw")
    monkeypatch.delenv("KAILASH_TUNNEL_SERVER", raising=False)
    monkeypatch.delenv("KAILASH_BASE_URL", raising=False)
    monkeypatch.delenv("KAILASH_HOST", raising=False)
    monkeypatch.delenv("KAILASH_API_PORT", raising=False)
    monkeypatch.delenv("KAILASH_SOCKS_PORT", raising=False)
    cfg = pl.parse_args(
        _base_args(tmp_path)
        + ["--server", "other:1", "--api-base", "http://api:1", "--socks-port", "2", "--keep"]
    )
    assert cfg.server == "other:1"
    assert cfg.api_base == "http://api:1"
    assert cfg.socks_port == 2
    assert cfg.keep_work_dir is True

def test_parse_args_rejects_missing_credentials(monkeypatch: pytest.MonkeyPatch, tmp_path: Path) -> None:
    _env_full(monkeypatch)
    monkeypatch.delenv("KAILASH_CLIENT_USER", raising=False)
    monkeypatch.delenv("KAILASH_CLIENT_PASSWORD", raising=False)
    with pytest.raises(pl.ProbeError, match="测试账号"):
        pl.parse_args(_base_args(tmp_path))

def test_parse_args_rejects_missing_server(monkeypatch: pytest.MonkeyPatch, tmp_path: Path) -> None:
    _env_full(monkeypatch)
    monkeypatch.delenv("KAILASH_TUNNEL_SERVER", raising=False)
    with pytest.raises(pl.ProbeError, match="隧道服务器"):
        pl.parse_args(_base_args(tmp_path))

def test_parse_args_rejects_server_without_port(monkeypatch: pytest.MonkeyPatch, tmp_path: Path) -> None:
    _env_full(monkeypatch)
    with pytest.raises(pl.ProbeError, match="host:port"):
        pl.parse_args(_base_args(tmp_path) + ["--server", "noport"])

def test_parse_args_rejects_out_of_range_socks_port(
    monkeypatch: pytest.MonkeyPatch, tmp_path: Path
) -> None:
    _env_full(monkeypatch)
    monkeypatch.setenv("KAILASH_SOCKS_PORT", "70000")
    with pytest.raises(pl.ProbeError, match="越界"):
        pl.parse_args(_base_args(tmp_path))

def test_parse_args_rejects_missing_cli(monkeypatch: pytest.MonkeyPatch, tmp_path: Path) -> None:
    _env_full(monkeypatch)
    with pytest.raises(pl.ProbeError, match="被测 CLI 不存在"):
        pl.parse_args(["--cli", str(tmp_path / "nope"), "--chisel", str(tmp_path / "chisel")])

def test_parse_args_work_dir_created(tmp_path: Path, monkeypatch: pytest.MonkeyPatch) -> None:
    _env_full(monkeypatch)
    work = tmp_path / "probe-work"
    cfg = pl.parse_args(_base_args(tmp_path) + ["--work-dir", str(work)])
    assert cfg.work_dir == work
    assert work.is_dir()

def test_pick_extra_target_ip_rejects_loopback_result() -> None:

    with pytest.raises(pl.ProbeError, match="回环"):
        pl.pick_extra_target_ip("127.0.0.1")

def test_pick_extra_target_ip_returns_nonloopback_address() -> None:

    try:
        ip = pl.pick_extra_target_ip("192.0.2.1")
    except pl.ProbeError as exc:
        pytest.skip(f"本机没有到 TEST-NET 的路由（无默认路由的离线环境）：{exc}")
    assert not ip.startswith("127.")

def test_split_server_host_returns_host_for_ipv4_and_hostname() -> None:

    assert pl.split_server_host("10.1.2.3:49100") == "10.1.2.3"
    assert pl.split_server_host("tunnel.example.com:49100") == "tunnel.example.com"

def test_split_server_host_rejects_bracketed_ipv6() -> None:

    with pytest.raises(pl.ProbeError) as error:
        pl.split_server_host("[2001:db8::1]:49100")
    message = str(error.value)
    assert "IPv6" in message
    assert "[2001:db8::1]:49100" in message
    assert "--extra-target-ip" in message

def test_split_server_host_rejects_bare_ipv6() -> None:

    with pytest.raises(pl.ProbeError, match="IPv6"):
        pl.split_server_host("2001:db8::1:49100")

def test_split_server_host_rejects_empty_host() -> None:

    with pytest.raises(pl.ProbeError, match="IPv4/主机名"):
        pl.split_server_host(":49100")

class FakeSlotApi:

    def __init__(self) -> None:
        self.release_calls: list[str] = []

    def acquire(self, request: Any) -> Any:
        preset_error = FakeKailashClient.preset_acquire_error
        if preset_error is not None:
            raise preset_error
        return FakeKailashClient.preset_response

    def release(self, slot_id: str) -> None:
        self.release_calls.append(slot_id)

class FakeCredentials:

    def __init__(self, username: str, password: str) -> None:
        self.username = username
        self.plainPassword = password

    @classmethod
    def password(cls, username: str, password: str) -> FakeCredentials:
        return cls(username, password)

class FakeKailashClientBuilder:

    def __init__(self, client_type: type[FakeKailashClient], base_url: str, credentials: FakeCredentials) -> None:
        self.client_type = client_type
        self.base_url = base_url
        self.credentials = credentials

    def build(self) -> FakeKailashClient:
        client = self.client_type(self.base_url, self.credentials)
        client.login_calls += 1
        return client

class FakeKailashClient:

    last_instance: FakeKailashClient | None = None
    preset_response: Any = None
    preset_acquire_error: Exception | None = None

    def __init__(self, base_url: str, credentials: FakeCredentials) -> None:
        self.base_url = base_url
        self.credentials = credentials
        self.login_calls = 0
        self.logout_calls = 0
        self.slots = FakeSlotApi()
        FakeKailashClient.last_instance = self

    @classmethod
    def builder(cls, base_url: str, credentials: FakeCredentials) -> FakeKailashClientBuilder:
        return FakeKailashClientBuilder(cls, base_url, credentials)

    def logout(self) -> None:
        self.logout_calls += 1

def _install_fake_kailash_client(monkeypatch: pytest.MonkeyPatch) -> None:

    FakeKailashClient.last_instance = None
    FakeKailashClient.preset_response = None
    FakeKailashClient.preset_acquire_error = None
    fake_package = ModuleType("kailash_client")
    fake_generated = ModuleType("kailash_client.generated")
    fake_models = ModuleType("kailash_client.generated.models")

    setattr(fake_models, "AcquireRequest", lambda **kw: SimpleNamespace(**kw))
    setattr(fake_models, "ChromeSlotSpec", lambda **kw: SimpleNamespace(**kw))
    setattr(fake_models, "SlotSpec", lambda **kw: SimpleNamespace(**kw))
    setattr(fake_generated, "models", fake_models)
    fake_package.Credentials = FakeCredentials  # type: ignore[attr-defined]
    setattr(fake_package, "KailashClient", FakeKailashClient)
    setattr(fake_package, "generated", fake_generated)
    monkeypatch.setitem(sys.modules, "kailash_client", fake_package)
    monkeypatch.setitem(sys.modules, "kailash_client.generated", fake_generated)
    monkeypatch.setitem(sys.modules, "kailash_client.generated.models", fake_models)

def _slot_response(slot_id: str | None, urls: Any) -> Any:
    return SimpleNamespace(slot_id=slot_id, urls=urls)

def test_acquire_chrome_slot_success_returns_client_slot_id_and_ws(
    monkeypatch: pytest.MonkeyPatch, cfg: pl.ProbeConfig
) -> None:

    _install_fake_kailash_client(monkeypatch)
    FakeKailashClient.preset_response = _slot_response("slot-7", {"ws": "ws://relay/x"})

    client, slot_id, ws_url = pl.acquire_chrome_slot(cfg)

    assert slot_id == "slot-7"
    assert ws_url == "ws://relay/x"
    assert client.base_url == cfg.api_base
    assert client.credentials.username == cfg.user
    assert client.credentials.plainPassword == cfg.password
    assert client.login_calls == 1
    assert client.logout_calls == 0
    assert client.slots.release_calls == []

def test_acquire_chrome_slot_missing_slot_id_logs_out_and_raises(
    monkeypatch: pytest.MonkeyPatch, cfg: pl.ProbeConfig
) -> None:

    _install_fake_kailash_client(monkeypatch)
    FakeKailashClient.preset_response = _slot_response(None, {"ws": "ws://relay/x"})

    with pytest.raises(pl.ProbeError, match="slotId"):
        pl.acquire_chrome_slot(cfg)

    client = FakeKailashClient.last_instance
    assert client is not None
    assert client.logout_calls == 1
    assert client.slots.release_calls == []

def test_acquire_chrome_slot_missing_ws_releases_slot_and_logs_out(
    monkeypatch: pytest.MonkeyPatch, cfg: pl.ProbeConfig
) -> None:

    _install_fake_kailash_client(monkeypatch)
    FakeKailashClient.preset_response = _slot_response("slot-42", {})

    with pytest.raises(pl.ProbeError, match="urls.ws"):
        pl.acquire_chrome_slot(cfg)

    client = FakeKailashClient.last_instance
    assert client is not None
    assert client.slots.release_calls == ["slot-42"]
    assert client.logout_calls == 1

def test_acquire_chrome_slot_acquire_error_logs_out_and_reraises(
    monkeypatch: pytest.MonkeyPatch, cfg: pl.ProbeConfig
) -> None:

    _install_fake_kailash_client(monkeypatch)
    FakeKailashClient.preset_acquire_error = RuntimeError("boom")

    with pytest.raises(RuntimeError, match="boom"):
        pl.acquire_chrome_slot(cfg)

    client = FakeKailashClient.last_instance
    assert client is not None
    assert client.logout_calls == 1
    assert client.slots.release_calls == []

def test_login_token_posts_credentials_and_returns_bearer(monkeypatch: pytest.MonkeyPatch) -> None:
    calls: list[tuple[str, dict[str, str], float]] = []

    def post(url: str, *, json: dict[str, str], timeout: float) -> Any:
        calls.append((url, json, timeout))
        return SimpleNamespace(status_code=200, json=lambda: {"token": "tok-1"})

    monkeypatch.setattr(requests, "post", post)

    assert pl._login_token("http://api:48080", "tester", "pw") == "tok-1"
    assert calls == [("http://api:48080/api/auth/login", {"username": "tester", "password": "pw"}, 30)]

def test_login_token_rejects_non_200_without_printing_credentials(monkeypatch: pytest.MonkeyPatch) -> None:
    monkeypatch.setattr(requests, "post", lambda *args, **kwargs: SimpleNamespace(status_code=401))

    with pytest.raises(pl.ProbeError) as error:
        pl._login_token("http://api:48080", "tester", "secret-password")

    message = str(error.value)
    assert "401" in message
    assert "tester" not in message
    assert "secret-password" not in message

def test_login_token_rejects_missing_token(monkeypatch: pytest.MonkeyPatch) -> None:
    monkeypatch.setattr(
        requests,
        "post",
        lambda *args, **kwargs: SimpleNamespace(status_code=200, json=dict),
    )

    with pytest.raises(pl.ProbeError, match="token"):
        pl._login_token("http://api:48080", "tester", "pw")

def test_cdp_handshake_uses_bearer_token(monkeypatch: pytest.MonkeyPatch) -> None:
    captured: dict[str, Any] = {}

    class FakePage:
        def set_default_timeout(self, timeout: int) -> None:
            captured["page_timeout"] = timeout

        def goto(self, url: str, *, wait_until: str, timeout: int) -> None:
            captured["goto"] = (url, wait_until, timeout)

        def content(self) -> str:
            return "marker-hit"

    class FakeContext:
        def __init__(self) -> None:
            self.pages = [FakePage()]

    class FakeBrowser:
        def __init__(self) -> None:
            self.contexts = [FakeContext()]

        def close(self) -> None:
            captured["closed"] = True

    class FakeChromium:
        def connect_over_cdp(self, ws_url: str, *, headers: dict[str, str], timeout: int) -> FakeBrowser:
            captured["ws_url"] = ws_url
            captured["headers"] = headers
            captured["timeout"] = timeout
            return FakeBrowser()

    class FakePlaywright:
        chromium = FakeChromium()

    class FakeSyncPlaywright:
        def __enter__(self) -> FakePlaywright:
            return FakePlaywright()

        def __exit__(
            self,
            exc_type: type[BaseException] | None,
            exc: BaseException | None,
            traceback: TracebackType | None,
        ) -> None:
            return None

    playwright_module = ModuleType("playwright")
    playwright_module.__path__ = []
    sync_api = ModuleType("playwright.sync_api")
    sync_api.Error = RuntimeError  # type: ignore[attr-defined]
    sync_api.sync_playwright = FakeSyncPlaywright  # type: ignore[attr-defined]
    playwright_module.sync_api = sync_api  # type: ignore[attr-defined]
    monkeypatch.setitem(sys.modules, "playwright", playwright_module)
    monkeypatch.setitem(sys.modules, "playwright.sync_api", sync_api)

    pl.cdp_page_assert_contains(
        "ws://relay/slot-1",
        "tok-1",
        "http://127.0.0.1:1234/loopback",
        "marker-hit",
        step=4,
        allow_failure=False,
    )

    assert captured["headers"] == {"Authorization": "Bearer tok-1"}
    assert captured["ws_url"] == "ws://relay/slot-1"
    assert captured["timeout"] == pl.CDP_CONNECT_TIMEOUT_MS
    assert captured["closed"] is True

def _mock_run_probe_runtime(
    monkeypatch: pytest.MonkeyPatch,
    cfg: pl.ProbeConfig,
    events: list[tuple[Any, ...]],
    *,
    cdp_error: Exception | None = None,
    logout_error: Exception | None = None,
) -> None:

    class FakeHttpServer:
        def __init__(self, loopback_marker: str, extra_marker: str) -> None:
            pass

        def start(self) -> int:
            return 12345

        def shutdown(self) -> None:
            pass

    class FakeTunnelProcess:
        def __init__(self, *args: Any) -> None:
            pass

        def start(self) -> None:
            pass

        def stop(self) -> None:
            pass

    status = SimpleNamespace(
        run_id="run-1",
        connection_state=pl.STATE_CONNECTED,
        denied_dials=1,
        summary=lambda: "status-ok",
    )
    monkeypatch.setattr(pl, "assert_no_installed_instance", lambda: None)
    monkeypatch.setattr(pl, "client_env", lambda home: {})
    monkeypatch.setattr(pl, "pick_extra_target_ip", lambda server_host: "10.0.0.2")
    monkeypatch.setattr(pl, "MarkerHttpServer", FakeHttpServer)
    monkeypatch.setattr(pl, "acquire_chrome_slot", lambda cfg: (SimpleNamespace(), "slot-1", "ws://relay"))
    monkeypatch.setattr(pl, "stage_installed_files", lambda cfg, home: SimpleNamespace(cli=cfg.cli))
    monkeypatch.setattr(pl, "TunnelProcess", FakeTunnelProcess)
    monkeypatch.setattr(pl, "configure_tunnel", lambda *args: None)
    monkeypatch.setattr(pl, "query_status", lambda *args: status)
    monkeypatch.setattr(pl, "wait_until", lambda **kwargs: None)
    monkeypatch.setattr(pl, "release_chrome_slot", lambda *args: None)

    def login(base_url: str, username: str, password: str) -> str:
        token = f"tok-{sum(event[0] == 'login' for event in events) + 1}"
        events.append(("login", token))
        return token

    def cdp(ws_url: str, token: str, url: str, marker: str, step: int, allow_failure: bool) -> None:
        events.append(("cdp", token, step))
        if cdp_error is not None:
            raise cdp_error

    def post(url: str, *, headers: dict[str, str], timeout: float) -> Any:
        assert url == f"{cfg.api_base}/api/auth/logout"
        authorization = headers["Authorization"]
        assert authorization.startswith("Bearer ")
        events.append(("logout", authorization.removeprefix("Bearer ")))
        if logout_error is not None:
            raise logout_error
        return SimpleNamespace(status_code=200)

    monkeypatch.setattr(pl, "_login_token", login)
    monkeypatch.setattr(pl, "cdp_page_assert_contains", cdp)
    monkeypatch.setattr(requests, "post", post)

def test_run_probe_logs_in_before_each_cdp_and_logs_out_all_tokens(
    monkeypatch: pytest.MonkeyPatch, cfg: pl.ProbeConfig
) -> None:
    events: list[tuple[Any, ...]] = []
    _mock_run_probe_runtime(monkeypatch, cfg, events)

    assert pl.run_probe(cfg) == 0

    assert events == [
        ("login", "tok-1"),
        ("cdp", "tok-1", 4),
        ("login", "tok-2"),
        ("cdp", "tok-2", 5),
        ("login", "tok-3"),
        ("cdp", "tok-3", 6),
        ("logout", "tok-1"),
        ("logout", "tok-2"),
        ("logout", "tok-3"),
    ]

def test_run_probe_logout_failure_warns_and_preserves_primary_error(
    monkeypatch: pytest.MonkeyPatch,
    cfg: pl.ProbeConfig,
    caplog: pytest.LogCaptureFixture,
) -> None:
    events: list[tuple[Any, ...]] = []
    _mock_run_probe_runtime(
        monkeypatch,
        cfg,
        events,
        cdp_error=pl.ProbeError("cdp boom"),
        logout_error=RuntimeError("logout boom"),
    )

    with (
        caplog.at_level(logging.WARNING, logger=pl.log.name),
        pytest.raises(pl.ProbeError, match="cdp boom"),
    ):
        pl.run_probe(cfg)

    assert ("logout", "tok-1") in events
    assert any(
        record.levelno == logging.WARNING
        and "CDP token 吊销失败" in record.message
        and record.exc_info is not None
        for record in caplog.records
    )
    assert all("tok-1" not in record.message for record in caplog.records)
    assert "tok-1" not in caplog.text
