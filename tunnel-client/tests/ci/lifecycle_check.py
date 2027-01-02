#
# Copyright (c) 2026 Yiting Qiang
# SPDX-License-Identifier: BUSL-1.1
#

from __future__ import annotations

import hashlib
import io
import json
import os
import platform
import plistlib
import re
import secrets
import shlex
import shutil
import socket
import subprocess
import sys
import tempfile
import threading
import time
import traceback
import urllib.parse
from abc import ABC, abstractmethod
from contextlib import contextmanager
from dataclasses import dataclass, replace
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from pathlib import Path
from typing import Any, ClassVar, Iterator

EXIT_OK, EXIT_ASSERT, EXIT_ARGS, EXIT_PREFLIGHT, EXIT_DRIVER = 0, 1, 2, 3, 4

ENV_PACKAGES_DIR = "KTC_PACKAGES_DIR"
ENV_KIND = "KTC_KIND"
ENV_ARCH = "KTC_ARCH"
ENV_DIAG_DIR = "KTC_DIAG_DIR"

ENV_PREV_DIR = "KTC_PREV_DIR"
ENV_PREV_VERSION = "KTC_PREV_VERSION"
_DEFAULT_PREV_VERSION = "0.0.1"

_OUTPUT_TAIL_LINES = 200

class CheckError(Exception):

    def __init__(self, message: str, exit_code: int = EXIT_ARGS) -> None:
        super().__init__(message)
        self.exit_code = exit_code

@dataclass(frozen=True)
class Paths:

    packages_dir: Path
    diag_dir: Path
    prev_pkg: Path | None = None

@dataclass(frozen=True)
class Status:

    config_state: str
    service_state: str
    connection_state: str
    run_id: str
    denied_dials: int
    last_error: str
    client_version: str

_steps_log: list[str] = []

def _output_tail(text: str) -> str:

    return "\n".join(text.splitlines()[-_OUTPUT_TAIL_LINES:])

def run(
    cmd: list[str],
    timeout_s: float,
    stdin: str | None = None,
    env: dict[str, str] | None = None,
) -> subprocess.CompletedProcess[str]:

    try:
        proc = subprocess.run(
            cmd,
            input=stdin,
            capture_output=True,
            text=True,
            encoding="utf-8",
            errors="replace",
            timeout=timeout_s,
            check=False,
            env=env,
        )
    except subprocess.TimeoutExpired as exc:
        _steps_log.append(f"$ {shlex.join(cmd)}\n超时（上限 {timeout_s:.0f}s），命令已终止")
        raise CheckError(
            f"命令超时（上限 {timeout_s:.0f}s）：{shlex.join(cmd)}", EXIT_DRIVER
        ) from exc
    _steps_log.append(
        f"$ {shlex.join(cmd)}\n"
        f"退出码 {proc.returncode}\n"
        f"stdout 尾部：{_output_tail(proc.stdout)}\n"
        f"stderr 尾部：{_output_tail(proc.stderr)}"
    )
    return proc

def load_paths() -> Paths:

    packages_raw = os.environ.get(ENV_PACKAGES_DIR, "")
    if not packages_raw:
        raise CheckError(f"缺环境变量 {ENV_PACKAGES_DIR}（产物目录）")
    packages_dir = Path(packages_raw)
    diag_raw = os.environ.get(ENV_DIAG_DIR, "")
    diag_dir = Path(diag_raw) if diag_raw else packages_dir.parent / "diagnostics"
    try:
        diag_dir.mkdir(parents=True, exist_ok=True)
    except OSError as exc:
        raise CheckError(f"诊断目录建不了：{diag_dir}（{exc}）") from exc
    return Paths(packages_dir=packages_dir, diag_dir=diag_dir)

def load_prev_package(kind: str, arch: str) -> Path | None:

    if kind != "msi":
        return None
    prev_raw = os.environ.get(ENV_PREV_DIR, "")
    if not prev_raw:
        raise CheckError(
            f"msi 腿缺环境变量 {ENV_PREV_DIR}（假旧版 MSI 所在目录）：阶段 1 先装"
            "假旧版、阶段 3 升到当前版才走得了升级路径，没有旧版包不能退回"
            "同版本重装（那是维护安装，维护脚本不执行）"
        )
    version = os.environ.get(ENV_PREV_VERSION, "") or _DEFAULT_PREV_VERSION
    if not re.fullmatch(r"\d+\.\d+\.\d+", version):
        raise CheckError(f"{ENV_PREV_VERSION} 要形如 0.0.1，得到 {version!r}")
    pkg = Path(prev_raw) / f"kailash-tunnel-client-{version}-win-{arch}.msi"
    if not pkg.is_file():
        raise CheckError(f"{ENV_PREV_DIR} 里找不到假旧版 MSI：{pkg}")
    return pkg

_PACKAGE_SHAPES: dict[str, tuple[str, re.Pattern[str]]] = {
    "msi": (
        "kailash-tunnel-client-*-win-{arch}.msi",
        re.compile(r"^kailash-tunnel-client-(\d+\.\d+\.\d+)-win-[a-z0-9]+\.msi$"),
    ),
    "dmg": (
        "kailash-tunnel-client-*-macos-{arch}.dmg",
        re.compile(r"^kailash-tunnel-client-(\d+\.\d+\.\d+)-macos-[a-z0-9]+\.dmg$"),
    ),
    "deb": (
        "kailash-tunnel-client_*_{arch}.deb",
        re.compile(r"^kailash-tunnel-client_(\d+\.\d+\.\d+)_\w+\.deb$"),
    ),
}

_MACHINE_TO_ARCH: dict[str, str] = {
    "x86_64": "amd64",
    "amd64": "amd64",
    "aarch64": "arm64",
    "arm64": "arm64",
}

def detect_kind_arch() -> tuple[str, str]:

    kind = os.environ.get(ENV_KIND, "")
    if kind not in _PACKAGE_SHAPES:
        raise CheckError(f"{ENV_KIND} 必须是 msi/dmg/deb 之一，得到 {kind!r}")
    arch = os.environ.get(ENV_ARCH, "")
    if arch not in ("amd64", "arm64"):
        raise CheckError(f"{ENV_ARCH} 必须是 amd64/arm64 之一，得到 {arch!r}")
    machine = platform.machine().lower()
    expected = _MACHINE_TO_ARCH.get(machine)
    if expected is None:
        raise CheckError(
            f"不认识的 platform.machine()={machine!r}（认识 x86_64/aarch64/arm64）"
        )
    if arch != expected:
        raise CheckError(
            f"{ENV_ARCH}={arch} 与本机架构 platform.machine()={machine!r}"
            f"（映射为 {expected}）不一致"
        )
    return kind, arch

def _package_shape(kind: str) -> tuple[str, re.Pattern[str]]:

    shape = _PACKAGE_SHAPES.get(kind)
    if shape is None:
        raise CheckError(f"不认识的 kind：{kind!r}（支持 msi/dmg/deb）")
    return shape

def package_name(kind: str, arch: str, packages_dir: Path) -> Path:

    glob_pattern = _package_shape(kind)[0].format(arch=arch)
    matches = sorted(p for p in packages_dir.glob(glob_pattern) if p.is_file())
    if len(matches) != 1:
        found = "、".join(p.name for p in matches) if matches else "没有匹配项"
        raise CheckError(
            f"{packages_dir} 里按 {glob_pattern!r} 找到 {len(matches)} 个包"
            f"（要恰好 1 个）：{found}"
        )
    return matches[0]

def package_version(pkg: Path, kind: str) -> str:

    name_pattern = _package_shape(kind)[1]
    matched = name_pattern.match(pkg.name)
    if matched is None:
        raise CheckError(f"包文件名 {pkg.name!r} 不符合 {kind} 的命名形状，抠不出版本号")
    return matched.group(1)

def verify_checksum(pkg: Path, packages_dir: Path) -> None:

    sums_file = packages_dir / "SHA256SUMS.txt"
    try:
        sums_text = sums_file.read_text(encoding="utf-8")
    except FileNotFoundError as exc:
        raise CheckError(f"找不到校验和清单：{sums_file}") from exc
    expected: str | None = None
    for line in sums_text.splitlines():
        parts = line.split(None, 1)
        if len(parts) == 2 and parts[1].strip() == pkg.name:
            expected = parts[0].lower()
            break
    if expected is None:
        raise CheckError(f"SHA256SUMS.txt 里没有 {pkg.name!r} 这一行")
    actual = hashlib.sha256(pkg.read_bytes()).hexdigest()
    if actual != expected:
        raise CheckError(f"{pkg.name} 校验和不匹配：清单 {expected}，实算 {actual}")

def _first_json_object(output: str) -> dict[str, Any]:

    for line in output.splitlines():
        stripped = line.strip()
        if not stripped:
            continue
        try:
            parsed = json.loads(stripped)
        except json.JSONDecodeError:
            continue
        if isinstance(parsed, dict):
            return parsed
    raise CheckError(f"输出里没有 JSON 对象：{output[:200]!r}", EXIT_DRIVER)

def _string_field(obj: dict[str, Any], key: str) -> str:

    value = obj[key]
    if not isinstance(value, str):
        raise CheckError(
            f"status 输出字段 {key!r} 应为字符串，实际 JSON 类型"
            f" {type(value).__name__}：{value!r}"
        )
    return value

def _int_field(obj: dict[str, Any], key: str) -> int:

    value = obj[key]
    if isinstance(value, bool) or not isinstance(value, int):
        raise CheckError(
            f"status 输出字段 {key!r} 应为整数，实际 JSON 类型"
            f" {type(value).__name__}：{value!r}"
        )
    return value

def parse_status(output: str) -> Status:

    obj = _first_json_object(output)
    try:
        config_state = _string_field(obj, "configState")
        service_state = _string_field(obj, "serviceState")
        connection_state = _string_field(obj, "connectionState")
        run_id = _string_field(obj, "runId")
        denied_dials = _int_field(obj, "deniedDials")
        last_error = _string_field(obj, "lastError")
        client_version = _string_field(obj, "clientVersion")
    except KeyError as exc:
        raise CheckError(f"status 输出缺字段 {exc.args[0]!r}：{obj!r}") from exc
    return Status(
        config_state=config_state,
        service_state=service_state,
        connection_state=connection_state,
        run_id=run_id,
        denied_dials=denied_dials,
        last_error=last_error,
        client_version=client_version,
    )

def parse_configure_result(output: str) -> dict[str, Any]:

    return _first_json_object(output)

_INSTALL_STEP_RE = re.compile(r"\[install\] (\d+)/(\d+) ")

INSTALL_STEP_TOTAL = 9

def install_steps_seen(installer_log: str) -> list[tuple[int, int]]:

    return [(int(n), int(m)) for n, m in _INSTALL_STEP_RE.findall(installer_log)]

def install_steps_complete(steps: list[tuple[int, int]]) -> bool:

    return all(total == INSTALL_STEP_TOTAL for _, total in steps) and [
        n for n, _ in steps
    ] == list(range(1, INSTALL_STEP_TOTAL + 1))

def _recv_exact(sock: socket.socket, n: int) -> bytes:

    chunks: list[bytes] = []
    remaining = n
    while remaining > 0:
        chunk = sock.recv(remaining)
        if not chunk:
            raise ConnectionError(f"对端在读满 {n} 字节前关闭连接（还差 {remaining} 字节）")
        chunks.append(chunk)
        remaining -= len(chunk)
    return b"".join(chunks)

def socks5_http_get(
    socks_host: str, socks_port: int, url: str, timeout_s: float
) -> tuple[int, bytes]:

    target = urllib.parse.urlsplit(url)
    host = target.hostname
    if not host:
        raise CheckError(f"url 里抠不出目标主机：{url!r}")
    path = target.path or "/"
    port = target.port if target.port is not None else 80
    try:
        host_bytes = host.encode("ascii")
    except UnicodeEncodeError as exc:
        raise CheckError(
            f"目标主机 {host!r} 含非 ASCII 字符，SOCKS5 域名字段编码不了"
            f"（url={url!r}）"
        ) from exc
    if len(host_bytes) > 255:
        raise CheckError(
            f"目标主机 {host!r} 长 {len(host_bytes)} 字节，超出 SOCKS5 域名字段"
            f"上限 255（url={url!r}）"
        )
    with socket.create_connection((socks_host, socks_port), timeout=timeout_s) as sock:

        sock.sendall(b"\x05\x01\x00")
        greet = _recv_exact(sock, 2)
        if greet[0] != 0x05:
            raise ConnectionError(
                f"非 SOCKS5 服务器（问候应答版本字节 0x{greet[0]:02x}，"
                f"{socks_host}:{socks_port}）"
            )
        if greet[1] != 0x00:
            raise ConnectionError(f"SOCKS5 服务器不接受无认证方法（选了 0x{greet[1]:02x}）")

        request = (
            b"\x05\x01\x00\x03"
            + bytes([len(host_bytes)])
            + host_bytes
            + port.to_bytes(2, "big")
        )
        sock.sendall(request)
        reply = _recv_exact(sock, 4)
        if reply[0] != 0x05:
            raise ConnectionError(f"SOCKS5 CONNECT 应答版本不是 5：0x{reply[0]:02x}")
        if reply[1] != 0x00:
            raise ConnectionError(
                f"SOCKS5 CONNECT 被拒（reply=0x{reply[1]:02x}，0x02 = not allowed by "
                f"ruleset，目标 {host}:{port}）"
            )

        atyp = reply[3]
        if atyp == 0x01:
            _recv_exact(sock, 4)
        elif atyp == 0x04:
            _recv_exact(sock, 16)
        elif atyp == 0x03:
            length = _recv_exact(sock, 1)[0]
            _recv_exact(sock, length)
        else:
            raise ConnectionError(f"SOCKS5 CONNECT 应答的地址类型不认识：atyp=0x{atyp:02x}")
        _recv_exact(sock, 2)
        sock.sendall(f"GET {path} HTTP/1.0\r\nHost: {host}\r\n\r\n".encode("ascii"))
        received = bytearray()
        while True:
            chunk = sock.recv(65536)
            if not chunk:
                break
            received.extend(chunk)
    raw = bytes(received)
    head, sep, body = raw.partition(b"\r\n\r\n")
    if not sep:
        raise CheckError(f"HTTP 响应里没有头体分隔：{raw[:200]!r}", EXIT_DRIVER)
    status_line = head.split(b"\r\n", 1)[0]
    parts = status_line.split()
    if len(parts) < 2 or not parts[1].isdigit():
        raise CheckError(f"HTTP 状态行解析不了：{status_line!r}", EXIT_DRIVER)
    return int(parts[1].decode("ascii")), body

_CHISEL_READY_INTERVAL_S = 0.2
_CHISEL_READY_TIMEOUT_S = 15.0

_STDERR_TAIL_LINES = 40

_STDERR_READ_TIMEOUT_S = 5.0

def _warn_cleanup(what: str, exc: Exception) -> None:

    print(f"[lifecycle-check] 清理失败（不阻断）：{what}：{exc!r}", file=sys.stderr)

def _rmtree_warn_only(path: Path) -> None:

    try:
        shutil.rmtree(path)
    except OSError as exc:
        _warn_cleanup(f"目录删除（{path}）", exc)

def free_port() -> int:

    with socket.socket(socket.AF_INET, socket.SOCK_STREAM) as sock:
        sock.bind(("127.0.0.1", 0))
        return int(sock.getsockname()[1])

def _token_page_handler(token: str) -> type[BaseHTTPRequestHandler]:

    class _Handler(BaseHTTPRequestHandler):
        def do_GET(self) -> None:
            if self.path not in ("/", "/extra"):
                self.send_error(404)
                return
            body = f"loopback-ok token={token}".encode("utf-8")
            self.send_response(200)
            self.send_header("Content-Type", "text/plain; charset=utf-8")
            self.send_header("Content-Length", str(len(body)))
            self.end_headers()
            self.wfile.write(body)

        def log_message(self, format: str, *args: Any) -> None:
            pass

    return _Handler

@contextmanager
def loopback_http(token: str) -> Iterator[tuple[int, str]]:

    port = free_port()
    server = ThreadingHTTPServer(("127.0.0.1", port), _token_page_handler(token))
    thread = threading.Thread(target=server.serve_forever, daemon=True)
    thread.start()
    try:
        yield port, token
    finally:
        try:
            server.shutdown()
            server.server_close()
            thread.join(timeout=5)
        except Exception as exc:  # noqa: BLE001  清理路径：留痕不阻断
            _warn_cleanup("回环 HTTP 服务关停（shutdown/server_close/join）", exc)

def _port_open(port: int, timeout_s: float) -> bool:

    try:
        with socket.create_connection(("127.0.0.1", port), timeout=timeout_s):
            return True
    except OSError:
        return False

def _wait_chisel_ready(port: int, proc: subprocess.Popen[str]) -> bool:

    deadline = time.monotonic() + _CHISEL_READY_TIMEOUT_S
    while time.monotonic() < deadline:
        if _port_open(port, 0.5):
            return True
        if proc.poll() is not None:
            return False
        time.sleep(_CHISEL_READY_INTERVAL_S)
    return False

def _read_stderr_bounded(proc: subprocess.Popen[str], timeout_s: float) -> str:

    stream = proc.stderr
    if stream is None:
        return ""
    chunks: list[str] = []

    def _read() -> None:
        try:
            chunks.append(stream.read() or "")
        except ValueError:
            pass
        except OSError as exc:
            _warn_cleanup("stderr 管道 read（按空串继续）", exc)
        finally:

            try:
                stream.close()
            except OSError as exc:
                _warn_cleanup("stderr 管道 close", exc)

    reader = threading.Thread(target=_read, daemon=True)
    reader.start()
    reader.join(timeout_s)
    if reader.is_alive():
        return f"<stderr read timed out after {timeout_s:.0f}s>"
    return "".join(chunks)

def _shutdown_chisel(proc: subprocess.Popen[str]) -> str:

    try:
        proc.terminate()
        try:
            proc.wait(timeout=5)
        except subprocess.TimeoutExpired:
            proc.kill()
            proc.wait(timeout=5)
    except Exception as exc:  # noqa: BLE001  清理路径：留痕不阻断
        _warn_cleanup(f"chisel 进程终止（pid={proc.pid}）", exc)
    tail = ""
    if proc.stderr is not None:
        tail = "\n".join(
            _read_stderr_bounded(proc, _STDERR_READ_TIMEOUT_S).splitlines()[-_STDERR_TAIL_LINES:]
        )
    return tail

@contextmanager
def chisel_server(chisel: Path, auth: str) -> Iterator[tuple[int, str]]:

    port = free_port()
    cmd = [
        str(chisel), "server", "--port", str(port), "--reverse", "--socks5", "--auth", auth,
    ]
    try:
        proc = subprocess.Popen(
            cmd, stdout=subprocess.DEVNULL, stderr=subprocess.PIPE, text=True
        )
    except OSError as exc:
        raise CheckError(f"chisel 启动不了（{chisel}）：{exc}", EXIT_DRIVER) from exc
    try:
        if not _wait_chisel_ready(port, proc):
            tail = _shutdown_chisel(proc)
            raise CheckError(
                f"chisel server 没在 {_CHISEL_READY_TIMEOUT_S:.0f}s 内于端口 {port} 就绪"
                f"（可能启动即退出），stderr 尾部：\n{tail}",
                EXIT_DRIVER,
            )
        yield port, auth
    finally:
        _shutdown_chisel(proc)

_CMD_TIMEOUT_S = 60.0
_MSIEXEC_TIMEOUT_S = 300.0

_MSIEXEC_REBOOT_EXIT = 3010

WIN_TASK_PREFIX = "Kailash Tunnel Client-"
WIN_RUN_KEY = r"Software\Microsoft\Windows\CurrentVersion\Run"
WIN_RUN_VALUE = "kailash-tunnel-client-ui"
MAC_LABEL = "com.wxcount.kailash-tunnel-client"
MAC_UI_LABEL = "com.wxcount.kailash-tunnel-client-ui"
MAC_APP_DIR_NAME = "Kailash Tunnel Client.app"
DEB_PACKAGE = "kailash-tunnel-client"
DEB_UNIT = "kailash-tunnel-client.service"
DEB_CLI_PATH = Path("/usr/bin/kailash-tunnel-client")
DEB_CHISEL_PATH = Path("/usr/lib/kailash-tunnel-client/chisel")
DEB_CONFIG_PATH = Path("/etc/credstore/kailash-tunnel-client.env")

_WIN_INSTALL_FILES: tuple[str, ...] = (
    "kailash-tunnel-client.exe",
    "kailash-tunnel-clientw.exe",
    "kailash-tunnel-client-ui.exe",
    "chisel.exe",
    "LICENSE",
    "LICENSE-SUMMARY.txt",
)

_SID_RE = re.compile(r"S-1-\d+(?:-\d+)+")

_PLATFORM_KINDS: dict[str, str] = {"win32": "msi", "darwin": "dmg", "linux": "deb"}

def _assert_error(what: str, expected: str, actual: str) -> CheckError:

    return CheckError(f"{what}不成立——期望：{expected}；实际：{actual}", EXIT_ASSERT)

def _dpkg_field(output: str, field: str) -> str:

    for line in output.splitlines():
        if line.startswith(f"{field}:"):
            return line.split(":", 1)[1].strip()
    return ""

def _exit_zero(cmd: list[str], what: str) -> subprocess.CompletedProcess[str]:

    proc = run(cmd, _CMD_TIMEOUT_S)
    if proc.returncode != 0:
        raise _assert_error(what, f"`{shlex.join(cmd)}` 退出码 0", f"退出码 {proc.returncode}")
    return proc

def _hash_user_file(path: Path) -> str:

    try:
        return hashlib.sha256(path.read_bytes()).hexdigest()
    except OSError as exc:
        raise _assert_error("client.env 可读（算哈希）", f"{path} 可读", str(exc)) from exc

class Platform(ABC):

    kind: ClassVar[str]

    def __init__(self, paths: Paths, pkg: Path, version: str) -> None:
        self._paths = paths
        self._pkg = pkg
        self._version = version

    @abstractmethod
    def preflight(self) -> None:
                pass

    @abstractmethod
    def install(self, msi_log: Path) -> None:
                pass

    @abstractmethod
    def cli(self) -> Path:
                pass

    @abstractmethod
    def chisel(self) -> Path:
                pass

    @abstractmethod
    def sudo_prefix(self) -> list[str]:
                pass

    @abstractmethod
    def assert_registered(self) -> None:
                pass

    @abstractmethod
    def assert_service_registered(self) -> None:
                pass

    @abstractmethod
    def assert_unregistered(self) -> None:
                pass

    @abstractmethod
    def config_file(self) -> Path:
                pass

    @property
    def version(self) -> str:

        return self._version

    @property
    def installed_version(self) -> str:

        return self._version

    @property
    def paths(self) -> Paths:

        return self._paths

    @abstractmethod
    def config_sha256(self) -> str:
                pass

    @abstractmethod
    def upgrade(self, msi_log: Path) -> None:
                pass

    @abstractmethod
    def uninstall(self) -> None:
                pass

class WindowsPlatform(Platform):

    kind = "msi"

    def __init__(self, paths: Paths, pkg: Path, version: str) -> None:
        super().__init__(paths, pkg, version)
        prev_pkg = paths.prev_pkg
        if prev_pkg is None:

            raise CheckError(
                f"msi 腿缺假旧版 MSI：{ENV_PREV_DIR} 未设或目录里没有"
                f" kailash-tunnel-client-<版本>-win-<arch>.msi——阶段 1 先装假旧版、"
                "阶段 3 升到当前版才走得了升级路径"
            )
        self._prev_pkg = prev_pkg
        self._prev_version = package_version(prev_pkg, "msi")

    @property
    def installed_version(self) -> str:

        return self._prev_version

    @staticmethod
    def _install_dir() -> Path:

        return Path(os.environ["LOCALAPPDATA"]) / "Programs" / "Kailash Tunnel Client"

    @staticmethod
    def _state_dir() -> Path:

        return Path(os.environ["LOCALAPPDATA"]) / "Kailash Tunnel Client"

    def _current_user_sid(self) -> str:

        proc = run(["whoami", "/user"], _CMD_TIMEOUT_S)
        matched = _SID_RE.search(proc.stdout)
        if matched is None:
            raise CheckError(
                f"whoami /user 输出里抠不出用户 SID：{proc.stdout[:500]!r}", EXIT_DRIVER
            )
        return matched.group(0)

    def _task_name(self) -> str:

        return WIN_TASK_PREFIX + self._current_user_sid()

    def preflight(self) -> None:

        proc = run(["whoami", "/groups"], _CMD_TIMEOUT_S)
        if proc.returncode != 0 or "S-1-5-32-544" not in proc.stdout:
            raise CheckError(
                "runner 前置探测不过：whoami /groups 要退出码 0 且输出含"
                f" S-1-5-32-544（Administrators 组）——退出码 {proc.returncode}，"
                f"stdout 尾部：{proc.stdout[-1000:]!r}",
                EXIT_PREFLIGHT,
            )

    def install(self, msi_log: Path) -> None:

        self._msiexec_install(self._prev_pkg, msi_log)

    def upgrade(self, msi_log: Path) -> None:

        rounds_before = self._install_log_rounds()
        self._msiexec_install(self._pkg, msi_log)
        rounds_after = self._install_log_rounds()
        if rounds_after != rounds_before + 1:
            raise _assert_error(
                "installer.log 追加了本轮 preinstall/postinstall 条目",
                f"{rounds_before + 1} 轮",
                f"{rounds_after} 轮",
            )

    def _install_log_rounds(self) -> int:

        log_path = self._state_dir() / "installer.log"
        try:
            log_text = log_path.read_text(encoding="utf-8")
        except FileNotFoundError:
            return 0
        except UnicodeDecodeError as exc:
            raise _assert_error(
                "installer.log 单一编码（UTF-8 可解码）", "解码成功", f"解码失败：{exc}"
            ) from exc
        return min(log_text.count("=== preinstall"), log_text.count("=== postinstall"))

    def _msiexec_install(self, pkg: Path, msi_log: Path) -> None:

        proc = run(
            ["msiexec", "/i", str(pkg), "/qn", "/l*v", str(msi_log)],
            _MSIEXEC_TIMEOUT_S,
        )
        if proc.returncode == _MSIEXEC_REBOOT_EXIT:
            raise CheckError(
                f"msiexec 退出码 3010（安装 {pkg.name} 成功但要求重启）——CI runner"
                " 不能重启，按失败处理",
                EXIT_ASSERT,
            )
        if proc.returncode != 0:
            raise CheckError(
                f"msiexec 安装失败：{pkg.name} 退出码 {proc.returncode}"
                f"（verbose 日志：{msi_log}）",
                EXIT_ASSERT,
            )

    def uninstall(self) -> None:

        proc = run(
            [
                "msiexec", "/x", str(self._pkg), "/qn", "/l*v",
                str(self.paths.diag_dir / "msiexec-uninstall.log"),
            ],
            _MSIEXEC_TIMEOUT_S,
        )
        if proc.returncode == _MSIEXEC_REBOOT_EXIT:
            raise CheckError(
                f"msiexec 卸载要求重启（{proc.returncode}）——CI runner 不能重启，按失败处理",
                EXIT_ASSERT,
            )
        if proc.returncode != 0:
            raise CheckError(f"msiexec 卸载失败：退出码 {proc.returncode}", EXIT_ASSERT)

    def cli(self) -> Path:
        return self._install_dir() / "kailash-tunnel-client.exe"

    def chisel(self) -> Path:
        return self._install_dir() / "chisel.exe"

    def config_file(self) -> Path:
        return self._state_dir() / "client.env"

    def config_sha256(self) -> str:
        return _hash_user_file(self.config_file())

    def sudo_prefix(self) -> list[str]:
        return []

    def assert_registered(self) -> None:

        install_dir = self._install_dir()
        missing = [n for n in _WIN_INSTALL_FILES if not (install_dir / n).is_file()]
        if missing:
            raise _assert_error(
                "安装目录六个文件齐全",
                f"{install_dir} 下有 {'、'.join(_WIN_INSTALL_FILES)}",
                f"缺 {'、'.join(missing)}",
            )
        self._assert_install_log()
        _exit_zero(
            ["schtasks", "/query", "/tn", self._task_name()], "计划任务已注册"
        )
        _exit_zero(
            ["reg", "query", rf"HKCU\{WIN_RUN_KEY}", "/v", WIN_RUN_VALUE],
            "Run 键登录自启值已写",
        )
        self._assert_user_path(registered=True)

    def assert_service_registered(self) -> None:
                pass

    def _assert_install_log(self) -> None:

        log_path = self._state_dir() / "installer.log"
        try:
            log_text = log_path.read_text(encoding="utf-8")
        except FileNotFoundError as exc:
            raise _assert_error("installer.log", f"{log_path} 存在", "文件不存在") from exc
        except UnicodeDecodeError as exc:

            raise _assert_error(
                "installer.log 单一编码（UTF-8 可解码）", "解码成功", f"解码失败：{exc}"
            ) from exc
        for marker in ("=== preinstall", "=== postinstall"):
            if marker not in log_text:
                raise _assert_error(
                    "installer.log 的维护脚本条目", f"含 {marker!r}", "没找到该标记"
                )
        steps = install_steps_seen(log_text)
        if not install_steps_complete(steps):
            raise _assert_error(
                f"install {INSTALL_STEP_TOTAL} 步步骤行齐全",
                f"[install] 1/{INSTALL_STEP_TOTAL} … {INSTALL_STEP_TOTAL}/{INSTALL_STEP_TOTAL}"
                " 按序无缺无重",
                f"实际抠到（序号, 总数）{steps}",
            )

    def _assert_user_path(self, *, registered: bool) -> None:

        proc = run(["reg", "query", r"HKCU\Environment", "/v", "Path"], _CMD_TIMEOUT_S)
        contains = str(self._install_dir()).lower() in proc.stdout.lower()
        if registered and (proc.returncode != 0 or not contains):
            raise _assert_error(
                "用户 PATH 含安装目录",
                f"HKCU\\Environment 的 Path 含 {self._install_dir()}",
                f"退出码 {proc.returncode}，stdout 尾部：{proc.stdout[-500:]!r}",
            )
        if not registered and proc.returncode == 0 and contains:
            raise _assert_error(
                "用户 PATH 已不含安装目录",
                f"HKCU\\Environment 的 Path 不含 {self._install_dir()}",
                f"stdout 尾部：{proc.stdout[-500:]!r}",
            )

    def assert_unregistered(self) -> None:

        install_dir = self._install_dir()
        if install_dir.exists():
            raise _assert_error("安装目录已删", f"{install_dir} 不存在", "目录还在")
        proc = run(["schtasks", "/query", "/tn", self._task_name()], _CMD_TIMEOUT_S)
        if proc.returncode == 0:
            raise _assert_error("计划任务已注销", "/query 退出码非零", "退出码 0（任务还在）")
        proc = run(
            ["reg", "query", rf"HKCU\{WIN_RUN_KEY}", "/v", WIN_RUN_VALUE], _CMD_TIMEOUT_S
        )
        if proc.returncode == 0:
            raise _assert_error("Run 键登录自启值已删", "/query 退出码非零", "退出码 0（值还在）")
        self._assert_user_path(registered=False)
        state_dir = self._state_dir()
        for name in ("client.env", "client.log"):
            if not (state_dir / name).is_file():
                raise _assert_error(
                    f"卸载保留 {name}（README：配置和日志保留）",
                    f"{state_dir / name} 存在",
                    "文件不存在",
                )

class MacOSPlatform(Platform):

    kind = "dmg"

    def _uid(self) -> str:

        proc = run(["id", "-u"], _CMD_TIMEOUT_S)
        uid = proc.stdout.strip()
        if not uid.isdigit():
            raise CheckError(f"id -u 输出不是数字：{proc.stdout[:200]!r}", EXIT_DRIVER)
        return uid

    def _app(self) -> Path:

        return Path.home() / "Applications" / MAC_APP_DIR_NAME

    def preflight(self) -> None:

        proc = run(["launchctl", "print", f"gui/{self._uid()}"], _CMD_TIMEOUT_S)
        if proc.returncode != 0:
            raise CheckError(
                "runner 前置探测不过：launchctl print gui/<uid> 要退出码 0"
                "（gui 域存在，LaunchAgent 能注册）——退出码"
                f" {proc.returncode}，stdout 尾部：{proc.stdout[-1000:]!r}",
                EXIT_PREFLIGHT,
            )

    def install(self, msi_log: Path) -> None:

        mount = Path(tempfile.mkdtemp(prefix="ktc-dmg-"))
        proc = run(
            ["hdiutil", "attach", str(self._pkg), "-nobrowse", "-mountpoint", str(mount)],
            _CMD_TIMEOUT_S,
        )
        if proc.returncode != 0:

            self._rmdir_warn_only(mount)
            raise CheckError(
                f"hdiutil attach 失败：退出码 {proc.returncode}，"
                f"stderr 尾部：{proc.stderr[-500:]!r}",
                EXIT_ASSERT,
            )
        try:
            self._copy_app(mount)
        except CheckError:

            self._detach_warn_only(mount)
            self._rmdir_warn_only(mount)
            raise

        self._detach_warn_only(mount)
        self._rmdir_warn_only(mount)
        proc = run([str(self.cli()), "install", "--user"], _CMD_TIMEOUT_S)
        if proc.returncode != 0:
            raise CheckError(
                f"install --user 失败：退出码 {proc.returncode}，"
                f"stderr 尾部：{proc.stderr[-500:]!r}",
                EXIT_ASSERT,
            )

    def _copy_app(self, mount: Path) -> None:

        apps_dir = Path.home() / "Applications"
        try:
            apps_dir.mkdir(parents=True, exist_ok=True)
        except OSError as exc:
            raise CheckError(f"建 {apps_dir} 失败：{exc}", EXIT_ASSERT) from exc
        proc = run(
            ["ditto", str(mount / MAC_APP_DIR_NAME), str(apps_dir / MAC_APP_DIR_NAME)],
            _CMD_TIMEOUT_S,
        )
        if proc.returncode != 0:
            raise CheckError(
                f"ditto 拷 .app 失败：退出码 {proc.returncode}，"
                f"stderr 尾部：{proc.stderr[-500:]!r}",
                EXIT_ASSERT,
            )

    def upgrade(self, msi_log: Path) -> None:

        self.install(msi_log)

    def uninstall(self) -> None:

        proc = run([str(self.cli()), "uninstall"], _CMD_TIMEOUT_S)
        if proc.returncode != 0:
            raise CheckError(
                f"CLI uninstall 失败：退出码 {proc.returncode}，"
                f"stderr 尾部：{proc.stderr[-500:]!r}",
                EXIT_ASSERT,
            )
        app = self._app()
        if not app.is_dir():
            raise _assert_error("待删的 .app 在", f"{app} 是目录", "不存在")
        try:
            shutil.rmtree(app)
        except OSError as exc:
            raise CheckError(f"删 {app} 失败：{exc}", EXIT_ASSERT) from exc

    def cli(self) -> Path:
        return self._app() / "Contents" / "MacOS" / "kailash-tunnel-client"

    def chisel(self) -> Path:
        return self._app() / "Contents" / "MacOS" / "chisel"

    def config_file(self) -> Path:
        return Path.home() / "Library" / "Application Support" / "Kailash Tunnel Client" / "client.env"

    def config_sha256(self) -> str:
        return _hash_user_file(self.config_file())

    def sudo_prefix(self) -> list[str]:
        return []

    def assert_registered(self) -> None:

        self._assert_bundle_version()
        agents_dir = Path.home() / "Library" / "LaunchAgents"
        for label in (MAC_LABEL, MAC_UI_LABEL):
            plist_path = agents_dir / f"{label}.plist"
            if not plist_path.is_file():
                raise _assert_error(
                    "LaunchAgent plist 已写", f"{plist_path} 存在", "文件不存在"
                )

    def assert_service_registered(self) -> None:

        proc = run(
            ["launchctl", "print", f"gui/{self._uid()}/{MAC_LABEL}"], _CMD_TIMEOUT_S
        )
        if proc.returncode != 0:
            raise _assert_error(
                "后台程序 LaunchAgent 已加载进 gui 域",
                f"launchctl print gui/<uid>/{MAC_LABEL} 退出码 0",
                f"退出码 {proc.returncode}，stdout 尾部：{proc.stdout[-500:]!r}",
            )

    def _assert_bundle_version(self) -> None:

        info_plist = self._app() / "Contents" / "Info.plist"
        try:
            with info_plist.open("rb") as fh:
                plist_obj = plistlib.load(fh)
        except OSError as exc:
            raise _assert_error(
                "读 .app 的 Info.plist", f"{info_plist} 可读", str(exc)
            ) from exc
        except plistlib.InvalidFileException as exc:
            raise _assert_error(
                "Info.plist 是合法 plist", "plistlib 能解析", str(exc)
            ) from exc
        bundle_version = plist_obj.get("CFBundleShortVersionString")
        if bundle_version != self._version:
            raise _assert_error(
                ".app 的 CFBundleShortVersionString", self._version, repr(bundle_version)
            )

    def assert_unregistered(self) -> None:

        agents_dir = Path.home() / "Library" / "LaunchAgents"
        for label in (MAC_LABEL, MAC_UI_LABEL):
            plist_path = agents_dir / f"{label}.plist"
            if plist_path.exists():
                raise _assert_error(
                    "LaunchAgent plist 已删", f"{plist_path} 不存在", "文件还在"
                )
        proc = run(
            ["launchctl", "print", f"gui/{self._uid()}/{MAC_LABEL}"], _CMD_TIMEOUT_S
        )
        if proc.returncode == 0:
            raise _assert_error(
                "LaunchAgent 已注销",
                f"launchctl print gui/<uid>/{MAC_LABEL} 退出码非零",
                "退出码 0（还在）",
            )
        client_env = self.config_file()
        if not client_env.is_file():
            raise _assert_error(
                "卸载保留 client.env", f"{client_env} 存在", "文件不存在"
            )

    def _detach_warn_only(self, mount: Path) -> None:

        proc = run(["hdiutil", "detach", str(mount)], _CMD_TIMEOUT_S)
        if proc.returncode != 0:
            _warn_cleanup(
                f"hdiutil detach（清理挂载 {mount}）",
                RuntimeError(f"退出码 {proc.returncode}"),
            )

    def _rmdir_warn_only(self, mount: Path) -> None:

        try:
            mount.rmdir()
        except OSError as exc:
            _warn_cleanup(f"挂载点临时目录 rmdir（{mount}）", exc)

class LinuxDebPlatform(Platform):

    kind = "deb"

    def preflight(self) -> None:

        proc = run(
            self.sudo_prefix() + ["systemctl", "is-system-running"], _CMD_TIMEOUT_S
        )
        if proc.returncode != 0:
            raise CheckError(
                "runner 前置探测不过：systemctl is-system-running 要退出码 0"
                "（systemd 是 PID 1 且在管）——退出码"
                f" {proc.returncode}，stdout：{proc.stdout.strip()!r}，"
                f"stderr 尾部：{proc.stderr[-500:]!r}",
                EXIT_PREFLIGHT,
            )

    def install(self, msi_log: Path) -> None:

        proc = run(self.sudo_prefix() + ["dpkg", "-i", str(self._pkg)], _CMD_TIMEOUT_S)
        if proc.returncode != 0:
            raise CheckError(
                f"dpkg -i 失败：退出码 {proc.returncode}，stderr 尾部：{proc.stderr[-500:]!r}",
                EXIT_ASSERT,
            )

    def upgrade(self, msi_log: Path) -> None:

        self.install(msi_log)

    def uninstall(self) -> None:
        proc = run(
            self.sudo_prefix() + ["apt-get", "remove", "-y", DEB_PACKAGE], _CMD_TIMEOUT_S
        )
        if proc.returncode != 0:
            raise CheckError(
                f"apt-get remove 失败：退出码 {proc.returncode}，"
                f"stderr 尾部：{proc.stderr[-500:]!r}",
                EXIT_ASSERT,
            )

    def cli(self) -> Path:
        return DEB_CLI_PATH

    def chisel(self) -> Path:
        return DEB_CHISEL_PATH

    def config_file(self) -> Path:
        return DEB_CONFIG_PATH

    def config_sha256(self) -> str:

        proc = run(
            self.sudo_prefix() + ["sha256sum", str(self.config_file())], _CMD_TIMEOUT_S
        )
        if proc.returncode != 0:
            raise _assert_error(
                "client.env 可算出哈希（阶段 3 配置保留断言的前置）",
                f"`sha256sum {self.config_file()}` 退出码 0",
                f"退出码 {proc.returncode}，stderr 尾部：{proc.stderr[-300:]!r}",
            )
        parts = proc.stdout.split()
        if not parts or not re.fullmatch(r"[0-9a-f]{64}", parts[0]):
            raise CheckError(
                f"sha256sum 输出抠不出 64 位十六进制摘要：{proc.stdout[:200:]!r}", EXIT_DRIVER
            )
        return parts[0]

    def sudo_prefix(self) -> list[str]:
        return ["sudo"]

    def assert_service_registered(self) -> None:
                pass

    def assert_registered(self) -> None:

        proc = run(["dpkg", "-s", DEB_PACKAGE], _CMD_TIMEOUT_S)
        if proc.returncode != 0:
            raise _assert_error(
                "dpkg -s 查到包", f"`dpkg -s {DEB_PACKAGE}` 退出码 0", f"退出码 {proc.returncode}"
            )
        status = _dpkg_field(proc.stdout, "Status")
        if status != "install ok installed":
            raise _assert_error(
                "包 Status", "install ok installed", status or "输出里没有 Status: 行"
            )
        version = _dpkg_field(proc.stdout, "Version")
        if version != self._version:
            raise _assert_error(
                "包 Version", self._version, version or "输出里没有 Version: 行"
            )

        proc = run(["systemctl", "is-enabled", DEB_UNIT], _CMD_TIMEOUT_S)
        if proc.stdout.strip() != "enabled":
            raise _assert_error(
                "单元已 enable（postinst 全新安装只 enable 不 start）",
                "is-enabled 输出 enabled",
                f"退出码 {proc.returncode}，stdout：{proc.stdout.strip()!r}",
            )
        proc = run(["systemctl", "is-active", DEB_UNIT], _CMD_TIMEOUT_S)
        if proc.stdout.strip() != "inactive":
            raise _assert_error(
                "单元未在跑（postinst 全新安装只 enable 不 start）",
                "is-active 输出 inactive",
                f"stdout：{proc.stdout.strip()!r}",
            )

    def assert_unregistered(self) -> None:

        proc = run(["dpkg", "-s", DEB_PACKAGE], _CMD_TIMEOUT_S)
        if proc.returncode != 0:
            raise _assert_error(
                "dpkg -s 仍能查到包（remove 保留包记录）",
                f"`dpkg -s {DEB_PACKAGE}` 退出码 0",
                f"退出码 {proc.returncode}（包记录没了）",
            )
        status = _dpkg_field(proc.stdout, "Status")
        if status != "deinstall ok config-files":
            raise _assert_error(
                "包 Status（remove 保留配置）",
                "deinstall ok config-files",
                status or "输出里没有 Status: 行",
            )
        proc = run(["systemctl", "is-enabled", DEB_UNIT], _CMD_TIMEOUT_S)
        if proc.returncode == 0:
            raise _assert_error(
                "单元已随 remove 注销",
                "is-enabled 退出码非零（单元没了）",
                f"退出码 0，stdout：{proc.stdout.strip()!r}",
            )

        proc = run(
            self.sudo_prefix() + ["test", "-f", str(DEB_CONFIG_PATH)], _CMD_TIMEOUT_S
        )
        if proc.returncode != 0:
            raise _assert_error(
                "卸载保留配置文件",
                f"{DEB_CONFIG_PATH} 存在",
                f"`sudo test -f` 退出码 {proc.returncode}（文件不存在）",
            )

def make_platform(paths: Paths, pkg: Path, version: str) -> Platform:

    kind = os.environ.get(ENV_KIND, "")
    expected = _PLATFORM_KINDS.get(sys.platform)
    if expected is not None and kind != expected:
        raise CheckError(
            f"{ENV_KIND}={kind!r} 与当前平台 sys.platform={sys.platform!r}"
            f"（应为 {expected!r}）不一致"
        )
    for cls in (WindowsPlatform, MacOSPlatform, LinuxDebPlatform):
        if cls.kind == kind:
            return cls(paths, pkg, version)
    raise CheckError(f"{ENV_KIND} 必须是 msi/dmg/deb 之一，得到 {kind!r}")

_CONNECT_WAIT_TIMEOUT_S = 60.0
_CONNECT_POLL_INTERVAL_S = 1.0

_SMOKE_REQUEST_TIMEOUT_S = 15.0

_SMOKE_USER = "ci"
_SMOKE_DENIED_TARGET = "192.0.2.1:9"

_CHISEL_RUN_DIR_PREFIX = "ktc-chisel-run-"

def _chisel_run_base(paths: Paths) -> Path:

    runner_temp = os.environ.get("RUNNER_TEMP", "")
    if runner_temp:
        return Path(runner_temp)
    diag_parent = paths.diag_dir.parent
    if diag_parent.is_dir():
        return diag_parent
    return Path(tempfile.gettempdir())

def _copy_chisel_for_server(p: Platform) -> tuple[Path, Path]:

    src = p.chisel()
    try:
        run_dir = Path(
            tempfile.mkdtemp(prefix=_CHISEL_RUN_DIR_PREFIX, dir=_chisel_run_base(p.paths))
        )
    except OSError as exc:
        raise CheckError(f"chisel 副本目录建不了（基座见 _chisel_run_base）：{exc}", EXIT_DRIVER) from exc
    dst = run_dir / src.name
    try:
        shutil.copy2(src, dst)
    except OSError as exc:
        _rmtree_warn_only(run_dir)
        raise CheckError(f"chisel 拷不出副本（{src} → {dst}）：{exc}", EXIT_DRIVER) from exc
    return dst, run_dir

@contextmanager
def _chisel_server_for_platform(p: Platform, auth: str) -> Iterator[tuple[int, str]]:

    run_bin, run_dir = _copy_chisel_for_server(p)
    try:
        with chisel_server(run_bin, auth) as (port, _auth):
            yield port, _auth
    finally:
        _rmtree_warn_only(run_dir)

@dataclass(frozen=True)
class SmokeEndpoints:

    chisel_port: int
    socks_port: int
    http_port: int
    password: str
    token: str

@dataclass
class Diag:

    steps_log: list[str]
    status: Status | None = None

    def write(self, diag_dir: Path) -> None:

        try:
            diag_dir.mkdir(parents=True, exist_ok=True)
            steps_text = "\n\n".join(self.steps_log)
            (diag_dir / "steps.log").write_text(steps_text + "\n" if steps_text else "", encoding="utf-8")
            snapshot = {} if self.status is None else _status_snapshot(self.status)
            (diag_dir / "status.json").write_text(
                json.dumps(snapshot, ensure_ascii=False, indent=2) + "\n", encoding="utf-8"
            )
        except OSError as exc:
            _warn_cleanup(f"诊断文件写盘（{diag_dir}）", exc)

def _status_snapshot(st: Status) -> dict[str, Any]:

    return {
        "configState": st.config_state,
        "serviceState": st.service_state,
        "connectionState": st.connection_state,
        "runId": st.run_id,
        "deniedDials": st.denied_dials,
        "lastError": st.last_error,
        "clientVersion": st.client_version,
    }

def _status_now(p: Platform, diag: Diag) -> Status:

    proc = run(p.sudo_prefix() + [str(p.cli()), "status", "--json"], _CMD_TIMEOUT_S)
    if proc.returncode != 0:
        raise _assert_error(
            "status --json 退出码 0",
            f"`{p.cli()} status --json` 退出码 0",
            f"退出码 {proc.returncode}，stderr 尾部：{proc.stderr[-500:]!r}",
        )
    st = parse_status(proc.stdout)
    diag.status = st
    return st

def _poll_connected(p: Platform, diag: Diag, prev_run_id: str | None = None) -> Status:

    deadline = time.monotonic() + _CONNECT_WAIT_TIMEOUT_S
    last: Status | None = None
    while time.monotonic() < deadline:
        st = _status_now(p, diag)
        last = st
        if st.connection_state == "connected" and (
            prev_run_id is None or st.run_id != prev_run_id
        ):
            return st
        time.sleep(_CONNECT_POLL_INTERVAL_S)
    wanted = f"{_CONNECT_WAIT_TIMEOUT_S:.0f}s 内 connectionState=connected"
    if prev_run_id is not None:
        wanted += f" 且 runId 换新（旧 {prev_run_id!r}）"
    raise _assert_error("连接建立", wanted, f"最后一次：{last!r}")

def _assert_cli_version(p: Platform, expected: str) -> None:

    proc = run(p.sudo_prefix() + [str(p.cli()), "version"], _CMD_TIMEOUT_S)
    lines = proc.stdout.splitlines()
    first = lines[0].strip() if lines else ""
    if proc.returncode != 0 or first != expected:
        raise _assert_error(
            "<cli> version 第一行",
            expected,
            f"退出码 {proc.returncode}，stdout 第一行 {first!r}",
        )

def _configure(p: Platform, payload: dict[str, Any], what: str, *, expect_restart: bool) -> dict[str, Any]:

    proc = run(
        p.sudo_prefix() + [str(p.cli()), "configure", "--stdin"],
        _CMD_TIMEOUT_S,
        stdin=json.dumps(payload),
    )
    obj = parse_configure_result(proc.stdout)
    saved_ok = proc.returncode == 0 and obj.get("configSaved") is True
    restart_ok = obj.get("restarted") is True if expect_restart else True
    if not (saved_ok and restart_ok):
        raise _assert_error(
            what,
            "退出码 0、configSaved true" + ("、restarted true" if expect_restart else ""),
            f"退出码 {proc.returncode}，failStep={obj.get('failStep')!r} "
            f"restarted={obj.get('restarted')!r} error={obj.get('error')!r}",
        )
    return obj

def phase_install(p: Platform, diag: Diag) -> None:

    p.install(p.paths.diag_dir / "msiexec-install.log")
    _assert_cli_version(p, p.installed_version)
    st = _status_now(p, diag)
    expected = {
        "configState": "missing",
        "serviceState": "stopped",
        "connectionState": "unconfigured",
    }
    actual = {
        "configState": st.config_state,
        "serviceState": st.service_state,
        "connectionState": st.connection_state,
    }
    if actual != expected:

        raise _assert_error("刚装完的 status 三态", str(expected), str(actual))
    p.assert_registered()

def phase_smoke(p: Platform, diag: Diag, endpoints: SmokeEndpoints) -> None:

    chisel_port = endpoints.chisel_port
    socks_port = endpoints.socks_port
    http_port = endpoints.http_port
    token = endpoints.token

    base = {
        "server": f"127.0.0.1:{chisel_port}",
        "user": _SMOKE_USER,
        "password": endpoints.password,
        "socksPort": socks_port,
        "extraDialTargets": [],
    }
    _configure(p, base, "configure 保存基础配置", expect_restart=False)

    proc = run(p.sudo_prefix() + [str(p.cli()), "start"], _CMD_TIMEOUT_S)
    if proc.returncode != 0:
        raise _assert_error(
            "<cli> start 退出码 0",
            "0",
            f"{proc.returncode}，stderr 尾部：{proc.stderr[-300:]!r}",
        )

    p.assert_service_registered()

    st = _poll_connected(p, diag)

    try:
        code, body = socks5_http_get(
            "127.0.0.1", socks_port, f"http://127.0.0.1:{http_port}/",
            _SMOKE_REQUEST_TIMEOUT_S,
        )
    except (ConnectionError, socket.timeout) as exc:
        raise _assert_error(
            "经隧道回环取页",
            f"GET http://127.0.0.1:{http_port}/ 返回 HTTP 响应",
            f"回环取页失败（隧道断了或挂起超时）：{exc!r}",
        ) from exc
    if code != 200 or token.encode("utf-8") not in body:
        raise _assert_error(
            "回环页面经隧道可达且含 token",
            f"HTTP 200 且正文含 {token!r}",
            f"状态码 {code}，正文前 200 字节 {body[:200]!r}",
        )

    denied_before = st.denied_dials
    try:
        socks5_http_get(
            "127.0.0.1", socks_port, f"http://{_SMOKE_DENIED_TARGET}/",
            _SMOKE_REQUEST_TIMEOUT_S,
        )
    except ConnectionError:
        pass
    except socket.timeout:
        st_timeout = _status_now(p, diag)
        if st_timeout.denied_dials <= denied_before:
            raise _assert_error(
                "未放行目标被策略拒绝",
                f"请求被拒（ConnectionError）或 deniedDials 增加（> {denied_before}）",
                f"请求挂起 {_SMOKE_REQUEST_TIMEOUT_S:.0f}s 超时"
                f"（挂起超时 = 未被策略拒绝），deniedDials 两次读数"
                f" {denied_before} → {st_timeout.denied_dials}",
            )

    else:
        raise _assert_error(
            "未放行目标被策略拒绝", "请求抛 ConnectionError", "请求竟然成功返回"
        )
    st_after = _status_now(p, diag)
    if st_after.denied_dials <= denied_before:
        raise _assert_error(
            "deniedDials 因拒绝而增加", f"> {denied_before}", str(st_after.denied_dials)
        )
    if st_after.connection_state != "connected":
        raise _assert_error("拒绝后连接保持", "connected", st_after.connection_state)

    allowed = {**base, "extraDialTargets": [_SMOKE_DENIED_TARGET]}
    _configure(p, allowed, "configure 加放行目标并自动重启", expect_restart=True)
    st_restarted = _poll_connected(p, diag, prev_run_id=st_after.run_id)

    denied_after_restart = st_restarted.denied_dials
    try:
        socks5_http_get(
            "127.0.0.1", socks_port, f"http://{_SMOKE_DENIED_TARGET}/",
            _SMOKE_REQUEST_TIMEOUT_S,
        )
    except socket.timeout:
        pass
    except ConnectionError:
        pass
    else:
        raise _assert_error(
            "不可路由目标取回了响应", "请求不成功", "请求成功返回"
        )
    st_final = _status_now(p, diag)
    if st_final.denied_dials != denied_after_restart:
        raise _assert_error(
            "放行后 deniedDials 不再增加",
            str(denied_after_restart),
            str(st_final.denied_dials),
        )

def phase_upgrade(p: Platform, diag: Diag) -> None:

    st_before = _status_now(p, diag)
    env_before = p.config_sha256()
    p.upgrade(p.paths.diag_dir / "msiexec-upgrade.log")
    _assert_cli_version(p, p.version)

    _poll_connected(p, diag, prev_run_id=st_before.run_id)
    env_after = p.config_sha256()
    if env_after != env_before:
        raise _assert_error("升级保留配置（client.env 哈希不变）", env_before, env_after)

def phase_uninstall(p: Platform, diag: Diag) -> None:

    p.uninstall()
    p.assert_unregistered()

def _print_status_snapshot_stderr(diag: Diag) -> None:

    if diag.status is None:
        print("[lifecycle-check] （还没有成功取到任何 status --json）", file=sys.stderr)
        return
    print("[lifecycle-check] 最后一次 status --json 快照：", file=sys.stderr)
    print(json.dumps(_status_snapshot(diag.status), ensure_ascii=False, indent=2), file=sys.stderr)

def _attempt_uninstall_warn_only(p: Platform) -> None:

    try:
        p.uninstall()
    except Exception as exc:  # noqa: BLE001  清理路径：留痕不阻断
        _warn_cleanup("失败路径的兜底卸载", exc)

def _reconfigure_stdio() -> None:

    for stream in (sys.stdout, sys.stderr):
        if isinstance(stream, io.TextIOWrapper):
            stream.reconfigure(encoding="utf-8", errors="replace")

def main(argv: list[str] | None = None) -> int:

    try:
        _reconfigure_stdio()
    except Exception as exc:  # noqa: BLE001  启动期流修复失败：留痕不抛
        try:
            print(f"[lifecycle-check] stdio 重配置失败（继续用原流）：{exc!r}", file=sys.stderr)
        except Exception:  # noqa: BLE001  流坏到打印也失败：无处可写，只能吞
            pass

    try:
        paths = load_paths()
        kind, arch = detect_kind_arch()
        paths = replace(paths, prev_pkg=load_prev_package(kind, arch))
        pkg = package_name(kind, arch, paths.packages_dir)
        version = package_version(pkg, kind)
        verify_checksum(pkg, paths.packages_dir)
        p = make_platform(paths, pkg, version)
    except CheckError as exc:
        print(exc, file=sys.stderr)
        return exc.exit_code
    except Exception as exc:  # noqa: BLE001  泛异常兜底：归驱动自身异常
        print(f"[lifecycle-check] 载入段驱动自身异常：{exc!r}", file=sys.stderr)
        traceback.print_exc(file=sys.stderr)
        return EXIT_DRIVER

    try:
        p.preflight()
    except CheckError as exc:
        if exc.exit_code != EXIT_PREFLIGHT:

            print(
                f"[lifecycle-check] preflight 阶段检查失败（退出码 {exc.exit_code}）：{exc}",
                file=sys.stderr,
            )
            return exc.exit_code
        print("PREFLIGHT: runner does not satisfy prerequisites")
        print(exc)
        return EXIT_PREFLIGHT
    except OSError as exc:
        print("PREFLIGHT: runner does not satisfy prerequisites")

        print(f"探测命令执行不了：{type(exc).__name__}: {exc}")
        traceback.print_exc(file=sys.stderr)
        return EXIT_PREFLIGHT
    except Exception as exc:  # noqa: BLE001  泛异常兜底：归驱动自身异常
        print(f"[lifecycle-check] preflight 阶段驱动自身异常：{exc!r}", file=sys.stderr)
        traceback.print_exc(file=sys.stderr)
        return EXIT_DRIVER
    diag = Diag(steps_log=_steps_log)

    auth_password = secrets.token_hex(12)
    token = f"tok-{secrets.token_hex(8)}"
    try:
        phase_install(p, diag)
        with (
            _chisel_server_for_platform(p, f"{_SMOKE_USER}:{auth_password}") as (chisel_port, _auth),
            loopback_http(token) as (http_port, _),
        ):

            endpoints = SmokeEndpoints(
                chisel_port=chisel_port,
                socks_port=free_port(),
                http_port=http_port,
                password=auth_password,
                token=token,
            )
            phase_smoke(p, diag, endpoints)
            phase_upgrade(p, diag)
        phase_uninstall(p, diag)
        return EXIT_OK
    except CheckError as exc:

        print(f"[lifecycle-check] 检查失败（退出码 {exc.exit_code}）：{exc}", file=sys.stderr)
        _print_status_snapshot_stderr(diag)
        _attempt_uninstall_warn_only(p)
        return exc.exit_code
    except Exception as exc:  # noqa: BLE001  泛异常兜底：归驱动自身异常

        print(f"[lifecycle-check] 驱动自身异常：{exc!r}", file=sys.stderr)
        traceback.print_exc(file=sys.stderr)
        _print_status_snapshot_stderr(diag)
        _attempt_uninstall_warn_only(p)
        return EXIT_DRIVER
    finally:

        diag.write(paths.diag_dir)

if __name__ == "__main__":
    sys.exit(main())
