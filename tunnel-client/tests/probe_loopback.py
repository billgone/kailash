#
# Copyright (c) 2026 Yiting Qiang
# SPDX-License-Identifier: BUSL-1.1
#

from __future__ import annotations

import argparse
import json
import logging
import os
import re
import secrets
import shutil
import socket
import subprocess
import sys
import tempfile
import threading
import time
import uuid
from dataclasses import dataclass
from http.server import BaseHTTPRequestHandler, HTTPServer
from pathlib import Path
from types import TracebackType
from typing import TYPE_CHECKING, Any

import requests

if TYPE_CHECKING:

    from kailash_client import KailashClient

log = logging.getLogger("probe-loopback")

SCHEMA_VERSION = 1

STATE_CONNECTED = "connected"

CALLER_APP = "kailash-tunnel-probe"

SLOT_TTL_SECONDS = 900

CDP_CONNECT_TIMEOUT_MS = 30_000
PAGE_TIMEOUT_MS = 30_000

POLL_INTERVAL_S = 1.0
DENIED_POLL_INTERVAL_S = 0.5

STATUS_CALL_TIMEOUT_S = 15.0
CONFIGURE_CALL_TIMEOUT_S = 60.0

STOP_GRACE_S = 10.0

DEFAULT_STEP_TIMEOUT_S = 120.0

ENV_USER = "KAILASH_CLIENT_USER"
ENV_PASSWORD = "KAILASH_CLIENT_PASSWORD"
ENV_SERVER = "KAILASH_TUNNEL_SERVER"
ENV_SOCKS_PORT = "KAILASH_SOCKS_PORT"
ENV_BASE_URL = "KAILASH_BASE_URL"
ENV_HOST = "KAILASH_HOST"
ENV_API_PORT = "KAILASH_API_PORT"

SYSTEMD_UNIT_NAME = "kailash-tunnel-client.service"
LAUNCHD_LABEL = "com.wxcount.kailash-tunnel-client"
SCHTASK_NAME_PREFIX = "Kailash Tunnel Client-"

class ProbeError(Exception):
        pass

class ProbeTimeout(ProbeError):
        pass

@dataclass(frozen=True)
class ProbeConfig:

    cli: Path
    chisel: Path
    server: str
    api_base: str
    socks_port: int
    user: str
    password: str
    timeout_s: float
    work_dir: Path
    keep_work_dir: bool
    extra_target_ip: str | None

@dataclass(frozen=True)
class TunnelStatus:

    config_state: str
    service_state: str
    connection_state: str
    denied_dials: int
    run_id: str
    restart_pending: bool
    last_error: str
    socks_port: int
    server: str
    schema_version: int

    def summary(self) -> str:

        return (
            f"configState={self.config_state} serviceState={self.service_state} "
            f"connectionState={self.connection_state} deniedDials={self.denied_dials} "
            f"runId={self.run_id!r} restartPending={self.restart_pending} "
            f"lastError={self.last_error!r}"
        )

def parse_status_output(output: str) -> TunnelStatus:

    obj: dict[str, Any] | None = None
    for line in output.splitlines():
        line = line.strip()
        if not line:
            continue
        try:
            parsed = json.loads(line)
        except json.JSONDecodeError:
            continue
        if isinstance(parsed, dict):
            obj = parsed
            break
    if obj is None:
        raise ProbeError(f"status --json 输出里没有 JSON 对象：{output[:200]!r}")

    schema = obj.get("schemaVersion")
    if not isinstance(schema, int):
        raise ProbeError(f"status 输出缺 schemaVersion 或不是整数：{obj!r}")
    if schema > SCHEMA_VERSION:
        raise ProbeError(
            f"CLI 的状态协议版本过新（schemaVersion={schema}，本探针认识 {SCHEMA_VERSION}），"
            "不猜新字段含义——请升级探针"
        )
    try:
        return TunnelStatus(
            config_state=str(obj["configState"]),
            service_state=str(obj["serviceState"]),
            connection_state=str(obj["connectionState"]),
            denied_dials=int(obj["deniedDials"]),
            run_id=str(obj["runId"]),
            restart_pending=bool(obj["restartPending"]),
            last_error=str(obj["lastError"]),
            socks_port=int(obj["socksPort"]),
            server=str(obj["server"]),
            schema_version=schema,
        )
    except KeyError as exc:
        raise ProbeError(f"status 输出缺字段 {exc.args[0]!r}：{obj!r}") from exc
    except (TypeError, ValueError) as exc:
        raise ProbeError(f"status 输出字段类型不对：{obj!r}") from exc

@dataclass(frozen=True)
class InstallLayout:

    cli: Path
    chisel: Path
    config_file: Path
    state_dir: Path

def expected_layout(home: Path) -> InstallLayout:

    if sys.platform == "linux":
        state_dir = home / ".local" / "state" / "kailash-tunnel-client"
        return InstallLayout(
            cli=home / ".local" / "bin" / "kailash-tunnel-client",
            chisel=home / ".local" / "share" / "kailash-tunnel-client" / "chisel",
            config_file=home / ".config" / "kailash-tunnel-client" / "client.env",
            state_dir=state_dir,
        )
    if sys.platform == "darwin":
        macos_dir = home / "Applications" / "Kailash Tunnel Client.app" / "Contents" / "MacOS"
        state_dir = home / "Library" / "Application Support" / "Kailash Tunnel Client"
        return InstallLayout(
            cli=macos_dir / "kailash-tunnel-client",
            chisel=macos_dir / "chisel",
            config_file=state_dir / "client.env",
            state_dir=state_dir,
        )
    if sys.platform == "win32":
        programs = home / "Programs" / "Kailash Tunnel Client"
        state_dir = home / "Kailash Tunnel Client"
        return InstallLayout(
            cli=programs / "kailash-tunnel-client.exe",
            chisel=programs / "chisel.exe",
            config_file=state_dir / "client.env",
            state_dir=state_dir,
        )
    raise ProbeError(f"平台 {sys.platform} 不受支持（支持 linux、darwin、windows）")

def stage_installed_files(cfg: ProbeConfig, home: Path) -> InstallLayout:

    layout = expected_layout(home)
    for dest, src in ((layout.cli, cfg.cli), (layout.chisel, cfg.chisel)):
        dest.parent.mkdir(parents=True, exist_ok=True)
        shutil.copy2(src, dest)
        dest.chmod(0o755)
    return layout

def client_env(home: Path) -> dict[str, str]:

    env = dict(os.environ)
    env["HOME"] = str(home)
    env["USERPROFILE"] = str(home)
    env["LOCALAPPDATA"] = str(home)
    return env

def assert_no_installed_instance() -> None:

    if sys.platform == "linux":
        probe = subprocess.run(
            ["systemctl", "--user", "cat", SYSTEMD_UNIT_NAME],
            capture_output=True,
            text=True,
            timeout=15,
            check=False,
        )
        if probe.returncode == 0:
            raise ProbeError(
                f"本机已安装 kailash-tunnel-client 用户级实例（systemd 单元 "
                f"{SYSTEMD_UNIT_NAME} 存在）——探针的 configure 会碰到它，"
                "请先卸载或在干净机器上运行探针"
            )
        return
    if sys.platform == "darwin":
        plist = (
            Path.home() / "Library" / "LaunchAgents" / f"{LAUNCHD_LABEL}.plist"
        )
        if plist.exists():
            raise ProbeError(
                f"本机已安装 kailash-tunnel-client 用户级实例（{plist} 存在）"
                "——请先卸载或在干净机器上运行探针"
            )
        return
    if sys.platform == "win32":
        listing = subprocess.run(
            ["schtasks", "/query", "/fo", "csv", "/nh"],
            capture_output=True,
            text=True,
            timeout=30,
            check=False,
        )
        if SCHTASK_NAME_PREFIX in listing.stdout:
            raise ProbeError(
                "本机已安装 kailash-tunnel-client 用户级实例（计划任务名前缀 "
                f"{SCHTASK_NAME_PREFIX} 命中）——请先卸载或在干净机器上运行探针"
            )
        return
    raise ProbeError(f"平台 {sys.platform} 不受支持（支持 linux、darwin、windows）")

def run_cli_command(
    env: dict[str, str],
    cli: Path,
    args: list[str],
    timeout_s: float,
    stdin_data: str | None = None,
) -> subprocess.CompletedProcess[str]:

    return subprocess.run(
        [str(cli), *args],
        env=env,
        input=stdin_data,
        capture_output=True,
        text=True,
        timeout=timeout_s,
        check=False,
    )

def query_status(env: dict[str, str], cli: Path) -> TunnelStatus:

    proc = run_cli_command(env, cli, ["status", "--json"], STATUS_CALL_TIMEOUT_S)
    if proc.returncode != 0:
        raise ProbeError(
            f"status --json 退出码 {proc.returncode}：{proc.stderr.strip()[:300]!r}"
        )
    return parse_status_output(proc.stdout)

def configure_tunnel(
    env: dict[str, str],
    cli: Path,
    server: str,
    user: str,
    password: str,
    socks_port: int,
    extra_targets: list[str],
) -> None:

    payload = json.dumps(
        {
            "server": server,
            "user": user,
            "password": password,
            "socksPort": socks_port,
            "extraDialTargets": extra_targets,
        },
        ensure_ascii=False,
    )
    proc = run_cli_command(
        env, cli, ["configure", "--stdin"], CONFIGURE_CALL_TIMEOUT_S, stdin_data=payload
    )

    obj: dict[str, Any] | None = None
    for line in proc.stdout.splitlines():
        line = line.strip()
        if not line:
            continue
        try:
            parsed = json.loads(line)
        except json.JSONDecodeError:
            continue
        if isinstance(parsed, dict):
            obj = parsed
            break
    if obj is None:
        raise ProbeError(
            f"configure --stdin 没有输出 JSON（退出码 {proc.returncode}）："
            f"stdout={proc.stdout[:200]!r} stderr={proc.stderr.strip()[:300]!r}"
        )
    if proc.returncode != 0 or not obj.get("configSaved"):
        raise ProbeError(
            f"configure 保存失败（退出码 {proc.returncode}）：failStep={obj.get('failStep')!r} "
            f"error={obj.get('error')!r}"
        )

class TunnelProcess:

    def __init__(
        self, env: dict[str, str], cli: Path, fallback_log: Path, argv: list[str] | None = None
    ) -> None:
        self._env = env
        self._argv = argv if argv is not None else [str(cli), "run"]
        self._fallback_log = fallback_log
        self._proc: subprocess.Popen[bytes] | None = None

    def start(self) -> None:

        if self._proc is not None and self._proc.poll() is None:
            raise ProbeError("上一次 run 还在运行，拒绝再 spawn（设计 §3.2 第二实例守卫的探针侧等价）")
        log_fp = self._fallback_log.open("ab")
        try:
            self._proc = subprocess.Popen(
                self._argv,
                env=self._env,
                stdout=log_fp,
                stderr=subprocess.STDOUT,
                stdin=subprocess.DEVNULL,
            )
        finally:

            log_fp.close()
        log.info("run 已启动（pid=%s，兜底日志=%s）", self._proc.pid, self._fallback_log)

    @property
    def running(self) -> bool:
        return self._proc is not None and self._proc.poll() is None

    def stop(self) -> None:

        proc = self._proc
        if proc is None or proc.poll() is not None:
            self._proc = None
            return
        if sys.platform == "win32":
            kill = subprocess.run(
                ["taskkill", "/T", "/F", "/PID", str(proc.pid)],
                capture_output=True,
                text=True,
                timeout=15,
                check=False,
            )
            if kill.returncode != 0:
                log.warning(
                    "taskkill /T /F /PID %s 失败（退出码 %d）：%s——改用 terminate 兜底",
                    proc.pid,
                    kill.returncode,
                    kill.stderr.strip()[:200],
                )
                proc.terminate()
        else:
            proc.terminate()
        try:
            proc.wait(timeout=STOP_GRACE_S)
        except subprocess.TimeoutExpired:
            log.warning(
                "run（pid=%s）在 %.0fs 宽限期内未退出，强制 SIGKILL",
                proc.pid,
                STOP_GRACE_S,
            )
            proc.kill()
            proc.wait(timeout=STOP_GRACE_S)
        log.info("run（pid=%s）已停止，退出码 %s", proc.pid, proc.returncode)
        self._proc = None

def _make_marker(tag: str) -> str:

    return f"tunnel-probe-{tag}-{secrets.token_hex(8)}"

def _marker_handler_class(loopback_marker: str, extra_marker: str) -> type[BaseHTTPRequestHandler]:

    class Handler(BaseHTTPRequestHandler):
        def do_GET(self) -> None:  # noqa: N802  http.server 的固定方法名
            if self.path == "/loopback":
                body = f"ok {loopback_marker}\n".encode("utf-8")
            elif self.path == "/extra":
                body = f"ok {extra_marker}\n".encode("utf-8")
            else:
                self.send_response(404)
                self.end_headers()
                return
            self.send_response(200)
            self.send_header("Content-Type", "text/plain; charset=utf-8")
            self.send_header("Content-Length", str(len(body)))
            self.send_header("Cache-Control", "no-store")
            self.end_headers()
            self.wfile.write(body)

        def log_message(self, format: str, *args: Any) -> None:  # noqa: A002  基类签名

            log.debug("http: " + format, *args)

    return Handler

class MarkerHttpServer:

    def __init__(self, loopback_marker: str, extra_marker: str) -> None:
        self._loopback_marker = loopback_marker
        self._extra_marker = extra_marker
        self._server: HTTPServer | None = None
        self._thread: threading.Thread | None = None

    def start(self) -> int:

        if self._server is not None:
            raise ProbeError("MarkerHttpServer 已经启动过")
        server = HTTPServer(("0.0.0.0", 0), _marker_handler_class(self._loopback_marker, self._extra_marker))
        self._server = server
        self._thread = threading.Thread(target=server.serve_forever, daemon=True)
        self._thread.start()
        port = int(server.server_address[1])
        log.info("临时 HTTP 服务已就绪（端口=%d，路径 /loopback /extra）", port)
        return port

    @property
    def port(self) -> int:
        if self._server is None:
            raise ProbeError("MarkerHttpServer 还没启动")
        return int(self._server.server_address[1])

    def shutdown(self) -> None:

        server, self._server = self._server, None
        thread = self._thread
        self._thread = None
        if server is None:
            return
        try:
            server.shutdown()
        except Exception:  # noqa: BLE001  清理路径：留痕不阻断后续清理
            log.warning("HTTP 服务 shutdown 失败", exc_info=True)
        if thread is not None and thread.is_alive():
            thread.join(timeout=5)
        server.server_close()
        log.info("临时 HTTP 服务已停止")

def wait_until(
    step: int,
    what: str,
    predicate: Any,
    timeout_s: float,
    poll_s: float = POLL_INTERVAL_S,
    snapshot: Any = None,
) -> None:

    deadline = time.monotonic() + timeout_s
    last: str = ""
    while time.monotonic() < deadline:
        try:
            if predicate():
                return
        except Exception as exc:  # noqa: BLE001  谓词自身的异常按「条件未满足」继续轮询
            last = f"（条件求值异常：{exc!r}）"
        time.sleep(poll_s)
    extra = ""
    if snapshot is not None:
        try:
            extra = f"；最后快照：{snapshot()}"
        except Exception:  # noqa: BLE001  快照失败不影响超时报告
            extra = "；快照取失败"
    raise ProbeTimeout(
        f"第 {step} 步：等待「{what}」超时（宽松上限 {timeout_s:.0f}s，轮询 {poll_s:.1f}s）"
        f"{last}{extra}"
    )

SERVER_HOST_RE: re.Pattern[str] = re.compile(r"[0-9A-Za-z._-]+")

def split_server_host(server: str) -> str:

    host: str = server.rsplit(":", 1)[0]
    if SERVER_HOST_RE.fullmatch(host) is None:
        raise ProbeError(
            f"探针按 IPv4/主机名验证隧道服务器地址，不接受 IPv6 形态（如 "
            f"[2001:db8::1]:49100），得到 {server!r}。"
            "要测 IPv6 服务器请用 --extra-target-ip 提供非回环目标，或改用 IPv4 地址"
        )
    return host

def pick_extra_target_ip(server_host: str) -> str:

    sock = socket.socket(socket.AF_INET, socket.SOCK_DGRAM)
    try:
        sock.settimeout(5)
        sock.connect((server_host, 9))
        ip = str(sock.getsockname()[0])
    except OSError as exc:
        raise ProbeError(f"探测本机局域网 IP 失败（UDP connect {server_host} 路由查询）: {exc}") from exc
    finally:
        sock.close()
    if ip.startswith("127.") or ip == "::1":
        raise ProbeError(f"本机对外地址探测结果是回环地址 {ip}——没有可用局域网路由，无法构造非回环目标")
    return ip

def acquire_chrome_slot(cfg: ProbeConfig) -> tuple[KailashClient, str, str]:

    try:
        from kailash_client import Credentials, KailashClient
        from kailash_client.generated.models import (
            AcquireRequest,
            ChromeSlotSpec,
            SlotSpec,
        )
    except ImportError as exc:
        raise ProbeError(
            "探针真跑需要 kailash-client 0.10.x 及以上；当前环境没有它。"
            "公开树的纯单元测试不需要该依赖。"
        ) from exc

    client = KailashClient.builder(
        cfg.api_base, Credentials.password(cfg.user, cfg.password)
    ).build()
    caller_run = f"{time.strftime('%Y%m%d-%H%M%S')}-{os.getpid()}-{uuid.uuid4().hex[:8]}"
    request = AcquireRequest(
        spec=SlotSpec(
            actual_instance=ChromeSlotSpec(
                caller_app=CALLER_APP,
                caller_run=caller_run,
                category="chrome",
                proxy_port=cfg.socks_port,
                timeout_seconds=SLOT_TTL_SECONDS,
            )
        )
    )
    try:
        slot = client.slots.acquire(request)
    except Exception as exc:  # noqa: BLE001  本函数边界：先登出会话再透传原始异常

        log.info("chrome slot acquire 失败（%s），登出会话后透传", exc)
        logout_chrome_session(client)
        raise
    slot_id = str(slot.slot_id or "")
    if not slot_id:

        logout_chrome_session(client)
        raise ProbeError("acquire 响应缺 slotId（契约违约），无法继续")
    urls = slot.urls
    ws_url = str(urls.get("ws", "")) if isinstance(urls, dict) else ""
    if not ws_url:

        release_chrome_slot(client, slot_id)
        raise ProbeError(
            "acquire 响应缺 urls.ws（契约违约，CDP relay 地址没有来源）。"
            "常见原因：venv 里的 kailash-client 版本过旧（0.3.3 的 Slot 模型没有"
            " urls 字段，远端 0.10.x 服务的响应对不上）——升级到与服务端同代的版本"
            "（kailash-client 0.10.x 及以上）"
        )
    log.info("chrome slot 已申请（slotId=%s，proxyPort=%d，TTL=%ds）", slot_id, cfg.socks_port, SLOT_TTL_SECONDS)
    return client, slot_id, ws_url

def logout_chrome_session(client: KailashClient) -> None:

    try:
        client.logout()
    except Exception:  # noqa: BLE001  清理路径：留痕不阻断
        log.warning("kailash logout 失败", exc_info=True)

def release_chrome_slot(client: KailashClient, slot_id: str) -> None:

    try:
        client.slots.release(slot_id)
        log.info("chrome slot 已释放（slotId=%s）", slot_id)
    except Exception:  # noqa: BLE001  清理路径：留痕不阻断
        log.warning("chrome slot 释放失败（slotId=%s）", slot_id, exc_info=True)
    logout_chrome_session(client)

def _login_token(base_url: str, username: str, password: str) -> str:

    response = requests.post(
        f"{base_url}/api/auth/login",
        json={"username": username, "password": password},
        timeout=30,
    )
    if response.status_code != 200:
        raise ProbeError(f"kailash 登录失败（HTTP {response.status_code}）")
    try:
        payload: Any = response.json()
    except ValueError as exc:
        raise ProbeError("kailash 登录响应不是合法 JSON") from exc
    token = payload.get("token") if isinstance(payload, dict) else None
    if not isinstance(token, str) or not token:
        raise ProbeError("kailash 登录响应缺少 token")
    return token

def _logout_tokens(base_url: str, tokens: list[str]) -> None:

    for token in tokens:
        try:
            response = requests.post(
                f"{base_url}/api/auth/logout",
                headers={"Authorization": f"Bearer {token}"},
                timeout=30,
            )
            if response.status_code != 200:
                raise ProbeError(f"kailash CDP token 吊销失败（HTTP {response.status_code}）")
        except Exception:  # noqa: BLE001  清理路径：留痕不阻断
            log.warning("kailash CDP token 吊销失败", exc_info=True)

def cdp_page_assert_contains(
    ws_url: str,
    token: str,
    url: str,
    marker: str,
    step: int,
    allow_failure: bool,
) -> None:

    from playwright.sync_api import Error as PlaywrightError
    from playwright.sync_api import sync_playwright

    with sync_playwright() as playwright:
        browser = playwright.chromium.connect_over_cdp(
            ws_url,
            headers={"Authorization": f"Bearer {token}"},
            timeout=CDP_CONNECT_TIMEOUT_MS,
        )
        try:

            context = browser.contexts[0]
            page = context.pages[0] if context.pages else context.new_page()
            page.set_default_timeout(PAGE_TIMEOUT_MS)
            log.info("第 %d 步：CDP 导航 %s", step, url)
            try:
                page.goto(url, wait_until="load", timeout=PAGE_TIMEOUT_MS)
            except PlaywrightError as exc:
                if not allow_failure:
                    raise ProbeError(
                        f"第 {step} 步：导航 {url} 失败：{str(exc)[:300]}"
                    ) from exc
                log.info("第 %d 步：导航被拒（预期）：%s", step, str(exc)[:200])
                return
            if allow_failure:
                raise ProbeError(
                    f"第 {step} 步：非回环地址 {url} 意外可达——拨号策略没有拒绝它"
                )
            content = page.content()
            if marker not in content:
                raise ProbeError(
                    f"第 {step} 步：页面内容里没有标记 {marker!r}（url={url}，"
                    f"内容前 200 字节={content[:200]!r}）"
                )
            log.info("第 %d 步：页面断言通过（标记命中）", step)
        finally:

            try:
                browser.close()
            except Exception:  # noqa: BLE001  清理路径：留痕不阻断
                log.warning("CDP browser.close 失败", exc_info=True)

def run_probe(cfg: ProbeConfig) -> int:

    assert_no_installed_instance()

    cfg.work_dir.mkdir(parents=True, exist_ok=True)
    home = cfg.work_dir / "home"
    home.mkdir(exist_ok=True)
    env = client_env(home)

    server_host = split_server_host(cfg.server)
    extra_ip = cfg.extra_target_ip or pick_extra_target_ip(server_host)
    log.info("非回环目标 IP = %s（第 5/6 步的目标地址）", extra_ip)

    loopback_marker = _make_marker("loopback")
    extra_marker = _make_marker("extra")
    http_server: MarkerHttpServer | None = None
    tunnel: TunnelProcess | None = None
    slot_client: KailashClient | None = None
    slot_id: str | None = None
    cdp_tokens: list[str] = []

    try:

        log.info("第 1 步：起临时 HTTP 服务（标记在页面里，端口随机）")
        http_server = MarkerHttpServer(loopback_marker, extra_marker)
        http_port = http_server.start()

        log.info("第 2 步：向 kailash 申请 chrome slot（api=%s，proxyPort=%d）", cfg.api_base, cfg.socks_port)
        slot_client, slot_id, ws_url = acquire_chrome_slot(cfg)

        log.info("第 3 步：spawn run（无配置等待）→ configure --stdin → 等 connectionState=connected")
        layout = stage_installed_files(cfg, home)
        tunnel = TunnelProcess(env, layout.cli, cfg.work_dir / "run-early-output.log")
        tunnel.start()
        configure_tunnel(env, layout.cli, cfg.server, cfg.user, cfg.password, cfg.socks_port, [])
        log.info("configure 已保存基础配置（无额外目标）")

        def connected_with_new_run(expected_run_id: str | None) -> Any:
            status = query_status(env, layout.cli)
            run_ok = status.run_id != "" and status.run_id != expected_run_id
            return status.connection_state == STATE_CONNECTED and run_ok

        def status_snapshot() -> str:
            try:
                return query_status(env, layout.cli).summary()
            except ProbeError as exc:
                return f"status 查询失败：{exc}"

        wait_until(
            step=3,
            what="connectionState=connected（隧道建立，runId 非空）",
            predicate=lambda: connected_with_new_run(None),
            timeout_s=cfg.timeout_s,
            snapshot=status_snapshot,
        )
        run_id_after_start = query_status(env, layout.cli).run_id
        log.info("隧道已连接（runId=%s）", run_id_after_start)

        loopback_url = f"http://127.0.0.1:{http_port}/loopback"
        cdp_token = _login_token(cfg.api_base, cfg.user, cfg.password)
        cdp_tokens.append(cdp_token)
        cdp_page_assert_contains(ws_url, cdp_token, loopback_url, loopback_marker, step=4, allow_failure=False)

        log.info("第 5 步：让远端请求非回环地址 %s:%d，断言被拒", extra_ip, http_port)
        cdp_token = _login_token(cfg.api_base, cfg.user, cfg.password)
        cdp_tokens.append(cdp_token)
        cdp_page_assert_contains(
            ws_url, cdp_token,
            f"http://{extra_ip}:{http_port}/loopback", loopback_marker, step=5, allow_failure=True,
        )

        def denied_and_still_connected() -> bool:
            status = query_status(env, layout.cli)

            return status.denied_dials >= 1 and status.connection_state == STATE_CONNECTED

        wait_until(
            step=5,
            what="deniedDials>=1 且 connectionState 保持 connected",
            predicate=denied_and_still_connected,
            timeout_s=cfg.timeout_s,
            poll_s=DENIED_POLL_INTERVAL_S,
            snapshot=status_snapshot,
        )
        log.info("非回环目标已被拨号策略拒绝（deniedDials 已增加，隧道保持连接）")

        extra_entry = f"{extra_ip}:{http_port}"
        log.info("第 6 步：配置加额外目标 %s，重启后台程序，断言能访问", extra_entry)
        configure_tunnel(
            env, layout.cli, cfg.server, cfg.user, cfg.password, cfg.socks_port, [extra_entry],
        )
        tunnel.stop()
        tunnel.start()
        wait_until(
            step=6,
            what=f"新 runId 且 connectionState=connected（旧 runId={run_id_after_start}）",
            predicate=lambda: connected_with_new_run(run_id_after_start),
            timeout_s=cfg.timeout_s,
            snapshot=status_snapshot,
        )
        cdp_token = _login_token(cfg.api_base, cfg.user, cfg.password)
        cdp_tokens.append(cdp_token)
        cdp_page_assert_contains(
            ws_url, cdp_token,
            f"http://{extra_ip}:{http_port}/extra", extra_marker, step=6, allow_failure=False,
        )

        log.info("七步全部通过：隧道回环可达、非回环被拒、额外目标放行")
        return 0

    finally:

        log.info("第 7 步：清理（slot 释放、后台程序停止、HTTP 服务停止、临时目录删除）")
        _logout_tokens(cfg.api_base, cdp_tokens)
        if tunnel is not None:
            try:
                tunnel.stop()
            except Exception:  # noqa: BLE001  清理路径：留痕不阻断
                log.warning("停止后台程序失败", exc_info=True)
        if slot_client is not None and slot_id is not None:
            release_chrome_slot(slot_client, slot_id)
        if http_server is not None:
            http_server.shutdown()
        if not cfg.keep_work_dir:
            try:
                shutil.rmtree(cfg.work_dir)
                log.info("临时工作目录已删除（%s）", cfg.work_dir)
            except Exception:  # noqa: BLE001  清理路径：留痕不阻断
                log.warning("临时工作目录删除失败（%s）", cfg.work_dir, exc_info=True)
        else:
            log.info("--keep 生效：临时工作目录保留（%s）", cfg.work_dir)

def _default_api_base() -> str:

    explicit = os.environ.get(ENV_BASE_URL, "")
    if explicit:
        return explicit
    host = os.environ.get(ENV_HOST, "")
    port = os.environ.get(ENV_API_PORT, "")
    if host and port:
        return f"http://{host}:{port}"
    raise ProbeError(
        f"kailash API 基址没有来源：传 --api-base，或设 {ENV_BASE_URL}，"
        f"或同时设 {ENV_HOST} 与 {ENV_API_PORT}"
    )

def parse_args(argv: list[str] | None = None) -> ProbeConfig:

    parser = argparse.ArgumentParser(
        description="tunnel-client 端到端回环探针（七步；设计 §11.2）",
    )
    parser.add_argument("--cli", required=True, type=Path, help="被测 kailash-tunnel-client 安装产物路径")
    parser.add_argument("--chisel", required=True, type=Path, help="chisel 可执行文件路径（fork v1.12.0-wx.2）")
    parser.add_argument("--server", default=os.environ.get(ENV_SERVER, ""), help="隧道服务器 host:port（缺省读 %s）" % ENV_SERVER)
    parser.add_argument("--api-base", default="", help="kailash API 基址（缺省读 %s 或 %s+%s）" % (ENV_BASE_URL, ENV_HOST, ENV_API_PORT))
    parser.add_argument("--socks-port", default="", help="SOCKS 端口（缺省读 %s）" % ENV_SOCKS_PORT)
    parser.add_argument("--timeout", type=float, default=DEFAULT_STEP_TIMEOUT_S, help="单步等待的宽松上限秒数（默认 %.0f）" % DEFAULT_STEP_TIMEOUT_S)
    parser.add_argument("--work-dir", type=Path, default=None, help="工作目录（缺省在系统临时目录下新建一个）")
    parser.add_argument("--extra-target-ip", default=None, help="第 5/6 步非回环目标的 IP（缺省自动探测本机局域网 IP）")
    parser.add_argument("--keep", action="store_true", help="保留临时工作目录（诊断用；默认跑完删除）")
    ns = parser.parse_args(argv)

    user = os.environ.get(ENV_USER, "")
    password = os.environ.get(ENV_PASSWORD, "")
    if not user or not password:
        raise ProbeError(f"测试账号没有来源：设 {ENV_USER} 与 {ENV_PASSWORD} 环境变量（不进命令行）")

    server = ns.server
    if not server:
        raise ProbeError(f"隧道服务器地址没有来源：传 --server 或设 {ENV_SERVER}")
    if ":" not in server:
        raise ProbeError(f"--server 需要 host:port 形态，得到 {server!r}")

    api_base = ns.api_base or _default_api_base()

    socks_port_raw = ns.socks_port or os.environ.get(ENV_SOCKS_PORT, "")
    if not socks_port_raw:
        raise ProbeError(f"SOCKS 端口没有来源：传 --socks-port 或设 {ENV_SOCKS_PORT}")
    try:
        socks_port = int(socks_port_raw)
    except ValueError as exc:
        raise ProbeError(f"--socks-port/{ENV_SOCKS_PORT} 不是整数：{socks_port_raw!r}") from exc
    if not 1 <= socks_port <= 65535:
        raise ProbeError(f"SOCKS 端口越界（1-65535）：{socks_port}")

    if not ns.cli.is_file():
        raise ProbeError(f"被测 CLI 不存在：{ns.cli}")
    if not ns.chisel.is_file():
        raise ProbeError(f"chisel 不存在：{ns.chisel}")

    if ns.work_dir is not None:
        work_dir = ns.work_dir
        work_dir.mkdir(parents=True, exist_ok=True)
    else:

        work_dir = Path(tempfile.gettempdir()) / f"kailash-tunnel-probe-{uuid.uuid4().hex[:8]}"
    if ns.timeout <= 0:
        raise ProbeError(f"--timeout 必须是正数，得到 {ns.timeout}")

    return ProbeConfig(
        cli=ns.cli,
        chisel=ns.chisel,
        server=server,
        api_base=api_base,
        socks_port=socks_port,
        user=user,
        password=password,
        timeout_s=ns.timeout,
        work_dir=work_dir,
        keep_work_dir=ns.keep,
        extra_target_ip=ns.extra_target_ip or None,
    )

def main(argv: list[str] | None = None) -> int:

    logging.basicConfig(
        level=logging.INFO,
        format="%(asctime)s %(levelname)s %(name)s: %(message)s",
        stream=sys.stderr,
    )
    try:
        cfg = parse_args(argv)
    except ProbeError as exc:
        log.error("参数错误：%s", exc)
        return 2
    try:
        return run_probe(cfg)
    except ProbeError as exc:
        log.error("探针失败：%s", exc)
        return 1
    except KeyboardInterrupt:
        log.error("探针被中断")
        return 130

if __name__ == "__main__":
    sys.exit(main())
