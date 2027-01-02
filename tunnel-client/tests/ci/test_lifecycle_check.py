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
import signal
import socket
import subprocess
import sys
import tempfile
import textwrap
import threading
import time
import urllib.error
import urllib.request
from contextlib import contextmanager
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from pathlib import Path
from typing import Any, Callable, Iterator, cast

import collect_diagnostics as cd
import lifecycle_check as lc
import pytest

def _host_arch() -> str:

    return lc._MACHINE_TO_ARCH[platform.machine().lower()]

def _host_build_dir() -> Path:

    goos = {"win32": "windows"}.get(sys.platform, sys.platform)
    return Path(__file__).resolve().parents[2] / "dist" / "build" / f"{goos}-{_host_arch()}"

def test_package_name_msi_picks_arch(tmp_path: Path) -> None:
    (tmp_path / "kailash-tunnel-client-0.11.7-win-amd64.msi").write_bytes(b"x")
    (tmp_path / "kailash-tunnel-client-0.11.7-win-arm64.msi").write_bytes(b"x")
    assert lc.package_name("msi", "arm64", tmp_path).name == "kailash-tunnel-client-0.11.7-win-arm64.msi"

def test_package_name_deb_excludes_ui_package(tmp_path: Path) -> None:
    (tmp_path / "kailash-tunnel-client_0.11.7_amd64.deb").write_bytes(b"x")
    (tmp_path / "kailash-tunnel-client-ui_0.11.7_amd64.deb").write_bytes(b"x")
    assert lc.package_name("deb", "amd64", tmp_path).name == "kailash-tunnel-client_0.11.7_amd64.deb"

def test_package_name_no_match_is_check_error(tmp_path: Path) -> None:
    with pytest.raises(lc.CheckError):
        lc.package_name("dmg", "amd64", tmp_path)

def test_package_version_from_name() -> None:
    p = Path("kailash-tunnel-client_0.11.7_arm64.deb")
    assert lc.package_version(p, "deb") == "0.11.7"

def test_verify_checksum_ok_and_mismatch(tmp_path: Path) -> None:
    pkg = tmp_path / "kailash-tunnel-client-0.11.7-win-amd64.msi"
    pkg.write_bytes(b"hello")
    digest = hashlib.sha256(b"hello").hexdigest()
    (tmp_path / "SHA256SUMS.txt").write_text(f"{digest}  {pkg.name}\n", encoding="utf-8")
    lc.verify_checksum(pkg, tmp_path)
    pkg.write_bytes(b"tampered")
    with pytest.raises(lc.CheckError):
        lc.verify_checksum(pkg, tmp_path)

def test_parse_status_reads_fields() -> None:
    raw = json.dumps({"configState": "missing", "serviceState": "stopped",
                      "connectionState": "unconfigured", "runId": "r1",
                      "deniedDials": 0, "lastError": "", "clientVersion": "0.11.7"})
    s = lc.parse_status(raw)
    assert (s.config_state, s.service_state, s.connection_state, s.run_id) == ("missing", "stopped", "unconfigured", "r1")

def test_parse_status_missing_field_is_error() -> None:
    with pytest.raises(lc.CheckError):
        lc.parse_status(json.dumps({"configState": "missing"}))

def test_parse_status_string_field_given_number_is_error() -> None:

    raw = json.dumps({"configState": 123, "serviceState": "stopped",
                      "connectionState": "unconfigured", "runId": "r1",
                      "deniedDials": 0, "lastError": "", "clientVersion": "0.11.7"})
    with pytest.raises(lc.CheckError) as exc_info:
        lc.parse_status(raw)
    message = str(exc_info.value)
    assert "configState" in message
    assert "int" in message

def test_parse_status_int_field_given_string_is_error() -> None:

    raw = json.dumps({"configState": "ok", "serviceState": "running",
                      "connectionState": "connected", "runId": "r1",
                      "deniedDials": "7", "lastError": "", "clientVersion": "0.11.7"})
    with pytest.raises(lc.CheckError) as exc_info:
        lc.parse_status(raw)
    message = str(exc_info.value)
    assert "deniedDials" in message
    assert "str" in message

def test_parse_configure_result() -> None:
    assert lc.parse_configure_result('{"configSaved":true,"restarted":false,"failStep":"","error":""}') == {
        "configSaved": True, "restarted": False, "failStep": "", "error": ""}

_FRESH_INSTALL_LOG = textwrap.dedent("""\
    === preinstall 2027-01-02 10:00:00 ===
    program not found, exit 0
    === postinstall 2027-01-02 10:00:01 ===
    --- version ---
    0.0.1
    [install] 1/9 kill tray: done
    [install] 2/9 record pre-upgrade task state: skipped (fresh install)
    [install] 3/9 import scheduled task: done
    [install] 4/9 write tray autostart value: done
    [install] 5/9 add install directory to user PATH: done
    [install] 6/9 restrict state directory ACL: done
    [install] 7/9 restore task state: skipped (task disabled or not installed)
    [install] 8/9 restore autostart preference: skipped (fresh install)
    [install] 9/9 launch tray: done
    postinstall exit code 0
    """)

def test_install_steps_seen_extracts_step_and_total() -> None:

    assert lc.install_steps_seen(_FRESH_INSTALL_LOG) == [
        (1, 9), (2, 9), (3, 9), (4, 9), (5, 9), (6, 9), (7, 9), (8, 9), (9, 9),
    ]

def test_install_step_total_matches_product_source() -> None:

    source_path = (
        Path(__file__).resolve().parents[2]
        / "go-src" / "internal" / "install" / "install_windows.go"
    )
    source = source_path.read_text(encoding="utf-8")

    assert "func InstallWindowsUser(" in source, "install_windows.go 里找不到 InstallWindowsUser"
    install_body = source.split("func InstallWindowsUser(", 1)[1].split("\nfunc ", 1)[0]
    matched = re.search(r"const total = (\d+)", install_body)
    assert matched is not None, "InstallWindowsUser 里找不到 `const total = N`"
    assert int(matched.group(1)) == lc.INSTALL_STEP_TOTAL

class _ViaSocksHandler(BaseHTTPRequestHandler):

    def do_GET(self) -> None:
        body = b"via-socks-ok"
        self.send_response(200)
        self.send_header("Content-Type", "text/plain")
        self.send_header("Content-Length", str(len(body)))
        self.end_headers()
        self.wfile.write(body)

    def log_message(self, format: str, *args: Any) -> None:
        pass

def _recv_exact(sock: socket.socket, n: int) -> bytes:

    chunks: list[bytes] = []
    remaining = n
    while remaining > 0:
        chunk = sock.recv(remaining)
        if not chunk:
            raise ConnectionError(f"读不够 {n} 字节（只读到 {n - remaining}）")
        chunks.append(chunk)
        remaining -= len(chunk)
    return b"".join(chunks)

def _pipe_both(a: socket.socket, b: socket.socket) -> None:

    def pump(src: socket.socket, dst: socket.socket) -> None:
        try:
            while True:
                data = src.recv(65536)
                if not data:
                    break
                dst.sendall(data)
        except OSError:
            pass
        finally:
            try:
                dst.shutdown(socket.SHUT_WR)
            except OSError:
                pass

    thread_to_b = threading.Thread(target=pump, args=(a, b), daemon=True)
    thread_to_a = threading.Thread(target=pump, args=(b, a), daemon=True)
    thread_to_b.start()
    thread_to_a.start()
    thread_to_b.join(timeout=10)
    thread_to_a.join(timeout=10)

class _MiniSocks5:

    def __init__(self, reply_code: int = 0x00, greet_reply: bytes = b"\x05\x00") -> None:
        self._reply_code = reply_code
        self._greet_reply = greet_reply
        self._listener = socket.socket(socket.AF_INET, socket.SOCK_STREAM)
        self._listener.bind(("127.0.0.1", 0))
        self._listener.listen(1)
        self.port = int(self._listener.getsockname()[1])
        self._thread = threading.Thread(target=self._serve, daemon=True)

    def start(self) -> None:
        self._thread.start()

    def stop(self) -> None:

        self._listener.close()
        self._thread.join(timeout=10)

    def _serve(self) -> None:
        try:
            conn, _ = self._listener.accept()
        except OSError:
            return
        with conn:
            self._handle(conn)

    def _handle(self, conn: socket.socket) -> None:

        greet = _recv_exact(conn, 3)
        if greet[0] != 0x05:
            return
        conn.sendall(self._greet_reply)
        if self._greet_reply != b"\x05\x00":
            return
        head = _recv_exact(conn, 5)
        if head[0] != 0x05 or head[3] != 0x03:
            return
        host = _recv_exact(conn, head[4]).decode("ascii")
        port = int.from_bytes(_recv_exact(conn, 2), "big")
        conn.sendall(
            b"\x05" + bytes([self._reply_code]) + b"\x00\x01" + b"\x00" * 4 + b"\x00" * 2
        )
        if self._reply_code != 0x00:
            return
        upstream = socket.create_connection((host, port), timeout=5)
        _pipe_both(conn, upstream)
        upstream.close()

def test_socks5_http_get_loopback() -> None:

    http_server = ThreadingHTTPServer(("127.0.0.1", 0), _ViaSocksHandler)
    http_thread = threading.Thread(target=http_server.serve_forever, daemon=True)
    http_thread.start()
    http_port = int(http_server.server_address[1])
    socks = _MiniSocks5()
    socks.start()
    reject_socks = _MiniSocks5(reply_code=0x02)
    reject_socks.start()
    try:
        code, body = lc.socks5_http_get("127.0.0.1", socks.port, f"http://127.0.0.1:{http_port}/", 5.0)
        assert code == 200
        assert b"via-socks-ok" in body
        with pytest.raises(ConnectionError):
            lc.socks5_http_get("127.0.0.1", reject_socks.port, f"http://127.0.0.1:{http_port}/", 5.0)
    finally:
        socks.stop()
        reject_socks.stop()
        http_server.shutdown()
        http_server.server_close()

def test_socks5_http_get_non_socks5_greet_is_connection_error() -> None:

    socks = _MiniSocks5(greet_reply=b"\x04\x00")
    socks.start()
    try:
        with pytest.raises(ConnectionError) as exc_info:
            lc.socks5_http_get("127.0.0.1", socks.port, "http://127.0.0.1/x", 5.0)
        assert "非 SOCKS5 服务器" in str(exc_info.value)
    finally:
        socks.stop()

def test_socks5_http_get_non_ascii_host_is_check_error() -> None:

    with pytest.raises(lc.CheckError) as exc_info:
        lc.socks5_http_get("127.0.0.1", 1, "http://例子.invalid/", 5.0)
    assert "非 ASCII" in str(exc_info.value)

def test_socks5_http_get_overlong_host_is_check_error() -> None:

    long_host = "a" * 256
    with pytest.raises(lc.CheckError) as exc_info:
        lc.socks5_http_get("127.0.0.1", 1, f"http://{long_host}/", 5.0)
    message = str(exc_info.value)
    assert "255" in message
    assert "256" in message

_NINE_STEPS: list[tuple[int, int]] = [(n, 9) for n in range(1, 10)]

def test_install_steps_complete_requires_full_nine_step_sequence() -> None:

    assert lc.install_steps_complete(_NINE_STEPS) is True
    assert lc.install_steps_complete(_NINE_STEPS[:8]) is False
    assert lc.install_steps_complete(_NINE_STEPS[1:]) is False
    assert lc.install_steps_complete([_NINE_STEPS[0], _NINE_STEPS[8]]) is False
    assert lc.install_steps_complete([]) is False

def test_install_steps_complete_rejects_wrong_total_and_bad_order() -> None:

    assert lc.install_steps_complete([(n, 8) for n in range(1, 9)]) is False
    assert lc.install_steps_complete([(n, 10) for n in range(1, 10)]) is False
    assert lc.install_steps_complete(_NINE_STEPS[:7] + [(9, 9), (8, 9)]) is False
    assert lc.install_steps_complete(_NINE_STEPS[:8] + [(8, 9), (9, 9)]) is False
    assert lc.install_steps_complete(_NINE_STEPS + [(1, 9)]) is False

def _windows_with_installer_log(
    monkeypatch: pytest.MonkeyPatch, tmp_path: Path, log_text: str
) -> lc.WindowsPlatform:

    monkeypatch.setenv("LOCALAPPDATA", str(tmp_path))
    state_dir = tmp_path / "Kailash Tunnel Client"
    state_dir.mkdir(exist_ok=True)
    (state_dir / "installer.log").write_text(log_text, encoding="utf-8")
    return cast(lc.WindowsPlatform, _platform_for_test(lc.WindowsPlatform, tmp_path))

def test_windows_assert_install_log_accepts_real_nine_step_log(
    monkeypatch: pytest.MonkeyPatch, tmp_path: Path
) -> None:

    win = _windows_with_installer_log(monkeypatch, tmp_path, _FRESH_INSTALL_LOG)
    win._assert_install_log()

def test_windows_assert_install_log_rejects_old_eight_step_log(
    monkeypatch: pytest.MonkeyPatch, tmp_path: Path
) -> None:

    eight_step_log = _FRESH_INSTALL_LOG.replace("/9 ", "/8 ").replace(
        "    [install] 9/8 launch tray: done\n", ""
    )
    win = _windows_with_installer_log(monkeypatch, tmp_path, eight_step_log)
    with pytest.raises(lc.CheckError) as exc_info:
        win._assert_install_log()
    assert exc_info.value.exit_code == lc.EXIT_ASSERT
    message = str(exc_info.value)
    assert "install 9 步步骤行齐全" in message
    assert "(1, 8)" in message

_CHISEL_BIN = _host_build_dir() / ("chisel.exe" if sys.platform == "win32" else "chisel")

def test_loopback_http_serves_token() -> None:

    with lc.loopback_http("tok-1a2b3c") as (port, token):
        assert token == "tok-1a2b3c"
        for path in ("/", "/extra"):
            with urllib.request.urlopen(f"http://127.0.0.1:{port}{path}", timeout=5) as resp:
                assert resp.status == 200
                assert "tok-1a2b3c" in resp.read().decode("utf-8")
        with pytest.raises(urllib.error.HTTPError) as exc_info:
            urllib.request.urlopen(f"http://127.0.0.1:{port}/no-such", timeout=5)
        assert exc_info.value.code == 404

    with pytest.raises(OSError):
        socket.create_connection(("127.0.0.1", port), timeout=1)

def test_chisel_server_starts_and_stops() -> None:

    server_cm = lc.chisel_server
    if not _CHISEL_BIN.is_file():
        pytest.skip(
            f"依赖本机构建产物 {_CHISEL_BIN}（构建步产出，本机未构建），非功能缺失"
        )
    with server_cm(_CHISEL_BIN, "tc-ci:tc-ci-pass") as (port, auth):
        assert auth == "tc-ci:tc-ci-pass"
        with socket.create_connection(("127.0.0.1", port), timeout=2):
            pass
    with pytest.raises(OSError):
        socket.create_connection(("127.0.0.1", port), timeout=1)

def test_read_stderr_bounded_returns_output_on_process_exit() -> None:

    proc = subprocess.Popen(
        [sys.executable, "-c", "import sys; sys.stderr.write('boom-line\\n')"],
        stdout=subprocess.DEVNULL,
        stderr=subprocess.PIPE,
        text=True,
    )
    try:
        out = lc._read_stderr_bounded(proc, timeout_s=5.0)
        assert "boom-line" in out
        assert "timed out" not in out
    finally:
        proc.wait(timeout=5)
        if proc.stderr is not None:
            proc.stderr.close()

def test_read_stderr_bounded_times_out_when_write_end_held() -> None:

    proc = subprocess.Popen(
        [sys.executable, "-c", "import time; time.sleep(60)"],
        stdout=subprocess.DEVNULL,
        stderr=subprocess.PIPE,
        text=True,
    )
    try:
        start = time.monotonic()
        out = lc._read_stderr_bounded(proc, timeout_s=5.0)
        elapsed = time.monotonic() - start
        assert out == "<stderr read timed out after 5s>"
        assert elapsed < 7.0
    finally:
        proc.terminate()
        try:
            proc.wait(timeout=5)
        except subprocess.TimeoutExpired:
            proc.kill()
            proc.wait(timeout=5)
        if proc.stderr is not None:
            proc.stderr.close()

class _BrokenStream:

    def __init__(self, exc: BaseException) -> None:
        self._exc = exc
        self.closed = False

    def read(self) -> str:
        raise self._exc

    def close(self) -> None:
        self.closed = True

class _ProcStub:

    def __init__(self, stream: _BrokenStream) -> None:
        self.stderr = stream

def test_read_stderr_bounded_read_oserror_warns_not_silent(
    capsys: pytest.CaptureFixture[str],
) -> None:

    stream = _BrokenStream(OSError("pipe broken"))
    proc = cast(subprocess.Popen[str], _ProcStub(stream))
    out = lc._read_stderr_bounded(proc, timeout_s=5.0)
    assert out == ""
    assert stream.closed
    err = capsys.readouterr().err
    assert "清理失败" in err
    assert "stderr 管道 read" in err
    assert "OSError" in err

def test_read_stderr_bounded_read_value_error_is_silent(
    capsys: pytest.CaptureFixture[str],
) -> None:

    stream = _BrokenStream(ValueError("I/O operation on closed file"))
    proc = cast(subprocess.Popen[str], _ProcStub(stream))
    out = lc._read_stderr_bounded(proc, timeout_s=5.0)
    assert out == ""
    assert stream.closed
    assert "清理失败" not in capsys.readouterr().err

def test_shutdown_chisel_returns_bounded_when_stderr_write_end_held(tmp_path: Path) -> None:

    grandchild_code = (
        "import os, sys, time\n"
        "with open(sys.argv[1], 'w') as fh:\n"
        "    fh.write(str(os.getpid()))\n"
        "time.sleep(120)\n"
    )
    proc_code = (
        "import subprocess, sys, time\n"
        "subprocess.Popen(\n"
        f"    [sys.executable, '-c', {grandchild_code!r}, sys.argv[1]],\n"
        "    stderr=sys.stderr,\n"
        ")\n"
        "time.sleep(120)\n"
    )
    pid_file = tmp_path / "grandchild.pid"
    proc = subprocess.Popen(
        [sys.executable, "-c", proc_code, str(pid_file)],
        stdout=subprocess.DEVNULL,
        stderr=subprocess.PIPE,
        text=True,
    )
    try:

        deadline = time.monotonic() + 5.0
        while not pid_file.exists() and time.monotonic() < deadline:
            if proc.poll() is not None:
                break
            time.sleep(0.05)
        assert pid_file.exists(), "孙进程没起来（pid 文件缺失），构造不出写端被持有形态"

        start = time.monotonic()
        tail = lc._shutdown_chisel(proc)
        elapsed = time.monotonic() - start
        assert tail == f"<stderr read timed out after {lc._STDERR_READ_TIMEOUT_S:.0f}s>"
        assert elapsed < 10.0

        start = time.monotonic()
        tail_again = lc._shutdown_chisel(proc)
        elapsed_again = time.monotonic() - start
        assert tail_again == f"<stderr read timed out after {lc._STDERR_READ_TIMEOUT_S:.0f}s>"
        assert elapsed_again < 10.0
    finally:

        pid_text = pid_file.read_text(encoding="utf-8") if pid_file.exists() else ""
        if pid_text.strip().isdigit():
            try:
                os.kill(int(pid_text), signal.SIGTERM)
            except OSError as exc:

                print(
                    f"[lifecycle-check] 孙进程清场（不阻断）：pid={pid_text.strip()} "
                    f"SIGTERM 时已自行退出：{exc!r}",
                    file=sys.stderr,
                )
        if proc.poll() is None:
            proc.kill()
        proc.wait(timeout=5)
        if proc.stdout is not None:
            proc.stdout.close()

        deadline = time.monotonic() + 2.0
        while proc.stderr is not None and not proc.stderr.closed and time.monotonic() < deadline:
            time.sleep(0.05)
        if proc.stderr is not None and not proc.stderr.closed:
            proc.stderr.close()

_PREV_MSI_NAME = "kailash-tunnel-client-0.0.1-win-amd64.msi"

def _platform_for_test(cls: type[lc.Platform], tmp_path: Path) -> lc.Platform:

    pkg = tmp_path / "pkg.bin"
    pkg.write_bytes(b"x")
    prev_pkg: Path | None = None
    if cls is lc.WindowsPlatform:
        prev_pkg = tmp_path / _PREV_MSI_NAME
        prev_pkg.write_bytes(b"x")
    return cls(lc.Paths(packages_dir=tmp_path, diag_dir=tmp_path / "diag", prev_pkg=prev_pkg), pkg, "0.11.7")

def test_platform_is_abstract(tmp_path: Path) -> None:

    with pytest.raises(TypeError):

        lc.Platform(  # type: ignore[abstract]
            lc.Paths(packages_dir=tmp_path, diag_dir=tmp_path), tmp_path / "p", "0"
        )

def test_make_platform_dispatch(monkeypatch: pytest.MonkeyPatch, tmp_path: Path) -> None:

    pkg = tmp_path / "kailash-tunnel-client_0.11.7_amd64.deb"
    pkg.write_bytes(b"x")
    prev_pkg = tmp_path / _PREV_MSI_NAME
    prev_pkg.write_bytes(b"x")
    for kind, sys_platform, cls in (
        ("msi", "win32", lc.WindowsPlatform),
        ("dmg", "darwin", lc.MacOSPlatform),
        ("deb", "linux", lc.LinuxDebPlatform),
    ):
        monkeypatch.setenv(lc.ENV_KIND, kind)
        monkeypatch.setattr(sys, "platform", sys_platform)

        paths = lc.Paths(
            packages_dir=tmp_path, diag_dir=tmp_path / "diag",
            prev_pkg=prev_pkg if kind == "msi" else None,
        )
        platform_obj = lc.make_platform(paths, pkg, "0.11.7")
        assert type(platform_obj) is cls
        assert platform_obj.kind == kind
    paths = lc.Paths(packages_dir=tmp_path, diag_dir=tmp_path / "diag", prev_pkg=prev_pkg)
    monkeypatch.setenv(lc.ENV_KIND, "msi")
    monkeypatch.setattr(sys, "platform", "linux")
    with pytest.raises(lc.CheckError) as mismatch_info:
        lc.make_platform(paths, pkg, "0.11.7")
    assert "sys.platform" in str(mismatch_info.value)
    monkeypatch.setenv(lc.ENV_KIND, "exe")
    with pytest.raises(lc.CheckError):
        lc.make_platform(paths, pkg, "0.11.7")

def test_sudo_prefix_deb_only(tmp_path: Path) -> None:

    assert _platform_for_test(lc.LinuxDebPlatform, tmp_path).sudo_prefix() == ["sudo"]
    assert _platform_for_test(lc.MacOSPlatform, tmp_path).sudo_prefix() == []
    assert _platform_for_test(lc.WindowsPlatform, tmp_path).sudo_prefix() == []

def test_platform_registry_constants_match_go_src() -> None:

    assert lc.WIN_TASK_PREFIX == "Kailash Tunnel Client-"
    assert lc.WIN_RUN_KEY == r"Software\Microsoft\Windows\CurrentVersion\Run"
    assert lc.WIN_RUN_VALUE == "kailash-tunnel-client-ui"
    assert lc.MAC_LABEL == "com.wxcount.kailash-tunnel-client"
    assert lc.MAC_UI_LABEL == "com.wxcount.kailash-tunnel-client-ui"
    assert lc.MAC_APP_DIR_NAME == "Kailash Tunnel Client.app"
    assert lc.DEB_PACKAGE == "kailash-tunnel-client"
    assert lc.DEB_UNIT == "kailash-tunnel-client.service"

def test_deb_layout_paths(tmp_path: Path) -> None:

    deb = _platform_for_test(lc.LinuxDebPlatform, tmp_path)
    assert deb.cli() == Path("/usr/bin/kailash-tunnel-client")
    assert deb.chisel() == Path("/usr/lib/kailash-tunnel-client/chisel")
    assert deb.config_file() == Path("/etc/credstore/kailash-tunnel-client.env")

def test_windows_paths_read_env_at_call_time(
    monkeypatch: pytest.MonkeyPatch, tmp_path: Path
) -> None:

    monkeypatch.setenv("LOCALAPPDATA", str(tmp_path))
    win = _platform_for_test(lc.WindowsPlatform, tmp_path)
    assert win.cli() == tmp_path / "Programs" / "Kailash Tunnel Client" / "kailash-tunnel-client.exe"
    assert win.chisel() == tmp_path / "Programs" / "Kailash Tunnel Client" / "chisel.exe"
    assert win.config_file() == tmp_path / "Kailash Tunnel Client" / "client.env"

def test_platform_version_and_paths_readonly_accessors(tmp_path: Path) -> None:

    deb = _platform_for_test(lc.LinuxDebPlatform, tmp_path)
    assert deb.version == "0.11.7"
    assert deb.installed_version == "0.11.7"
    assert deb.paths == lc.Paths(packages_dir=tmp_path, diag_dir=tmp_path / "diag")

def _recording_run(
    commands: list[list[str]],
    returncode_for: Callable[[list[str]], int] | None = None,
    stdout_for: Callable[[list[str]], str] | None = None,
) -> Callable[..., subprocess.CompletedProcess[str]]:

    def fake_run(
        cmd: list[str],
        timeout_s: float,
        stdin: str | None = None,
        env: dict[str, str] | None = None,
    ) -> subprocess.CompletedProcess[str]:
        commands.append(cmd)
        return subprocess.CompletedProcess(
            cmd,
            returncode_for(cmd) if returncode_for is not None else 0,
            stdout=stdout_for(cmd) if stdout_for is not None else "",
            stderr="",
        )

    return fake_run

def test_load_prev_package_ignored_for_non_msi(
    monkeypatch: pytest.MonkeyPatch, tmp_path: Path
) -> None:

    monkeypatch.setenv(lc.ENV_PREV_DIR, str(tmp_path / "nowhere"))
    assert lc.load_prev_package("deb", "amd64") is None
    assert lc.load_prev_package("dmg", "arm64") is None

def test_load_prev_package_required_for_msi(monkeypatch: pytest.MonkeyPatch) -> None:

    monkeypatch.delenv(lc.ENV_PREV_DIR, raising=False)
    with pytest.raises(lc.CheckError) as exc_info:
        lc.load_prev_package("msi", "amd64")
    assert exc_info.value.exit_code == lc.EXIT_ARGS
    assert lc.ENV_PREV_DIR in str(exc_info.value)

def test_load_prev_package_default_version_and_arch(
    monkeypatch: pytest.MonkeyPatch, tmp_path: Path
) -> None:

    prev_dir = tmp_path / "prev"
    prev_dir.mkdir()
    prev = prev_dir / "kailash-tunnel-client-0.0.1-win-arm64.msi"
    prev.write_bytes(b"x")
    monkeypatch.setenv(lc.ENV_PREV_DIR, str(prev_dir))
    monkeypatch.delenv(lc.ENV_PREV_VERSION, raising=False)
    assert lc.load_prev_package("msi", "arm64") == prev
    with pytest.raises(lc.CheckError) as missing_info:
        lc.load_prev_package("msi", "amd64")
    assert missing_info.value.exit_code == lc.EXIT_ARGS
    assert "kailash-tunnel-client-0.0.1-win-amd64.msi" in str(missing_info.value)

def test_load_prev_package_version_override_and_shape(
    monkeypatch: pytest.MonkeyPatch, tmp_path: Path
) -> None:

    prev_dir = tmp_path / "prev"
    prev_dir.mkdir()
    prev = prev_dir / "kailash-tunnel-client-0.0.2-win-amd64.msi"
    prev.write_bytes(b"x")
    monkeypatch.setenv(lc.ENV_PREV_DIR, str(prev_dir))
    monkeypatch.setenv(lc.ENV_PREV_VERSION, "0.0.2")
    assert lc.load_prev_package("msi", "amd64") == prev
    monkeypatch.setenv(lc.ENV_PREV_VERSION, "../x")
    with pytest.raises(lc.CheckError) as shape_info:
        lc.load_prev_package("msi", "amd64")
    assert shape_info.value.exit_code == lc.EXIT_ARGS

def test_windows_platform_requires_prev_pkg(tmp_path: Path) -> None:

    (tmp_path / "pkg.bin").write_bytes(b"x")
    with pytest.raises(lc.CheckError) as exc_info:
        lc.WindowsPlatform(
            lc.Paths(packages_dir=tmp_path, diag_dir=tmp_path / "diag"),
            tmp_path / "pkg.bin",
            "0.11.7",
        )
    assert exc_info.value.exit_code == lc.EXIT_ARGS
    assert lc.ENV_PREV_DIR in str(exc_info.value)

def test_windows_installed_version_is_prev_version(tmp_path: Path) -> None:

    win = _platform_for_test(lc.WindowsPlatform, tmp_path)
    assert win.installed_version == "0.0.1"
    assert win.version == "0.11.7"
    mac = _platform_for_test(lc.MacOSPlatform, tmp_path)
    assert mac.installed_version == mac.version == "0.11.7"

def test_windows_install_prev_upgrade_current_uninstall_current(
    monkeypatch: pytest.MonkeyPatch, tmp_path: Path
) -> None:

    monkeypatch.setenv("LOCALAPPDATA", str(tmp_path))
    state_dir = tmp_path / "Kailash Tunnel Client"
    state_dir.mkdir()
    log = state_dir / "installer.log"
    log.write_text("=== preinstall ===\n=== postinstall ===\n", encoding="utf-8")
    win = cast(lc.WindowsPlatform, _platform_for_test(lc.WindowsPlatform, tmp_path))
    prev_pkg = win.paths.prev_pkg
    assert prev_pkg is not None
    current_pkg = tmp_path / "pkg.bin"
    commands: list[list[str]] = []

    def fake_run(
        cmd: list[str],
        timeout_s: float,
        stdin: str | None = None,
        env: dict[str, str] | None = None,
    ) -> subprocess.CompletedProcess[str]:
        commands.append(cmd)
        if cmd[:2] == ["msiexec", "/i"]:
            with log.open("a", encoding="utf-8") as fh:
                fh.write("=== preinstall ===\n=== postinstall ===\n")
        return subprocess.CompletedProcess(cmd, 0, stdout="", stderr="")

    monkeypatch.setattr(lc, "run", fake_run)
    win.install(tmp_path / "msiexec-install.log")
    win.upgrade(tmp_path / "msiexec-upgrade.log")
    win.uninstall()
    assert commands == [
        ["msiexec", "/i", str(prev_pkg), "/qn", "/l*v", str(tmp_path / "msiexec-install.log")],
        ["msiexec", "/i", str(current_pkg), "/qn", "/l*v", str(tmp_path / "msiexec-upgrade.log")],

        ["msiexec", "/x", str(current_pkg), "/qn", "/l*v", str(tmp_path / "diag" / "msiexec-uninstall.log")],
    ]

def test_windows_msiexec_3010_is_assert_error_with_package_name(
    monkeypatch: pytest.MonkeyPatch, tmp_path: Path
) -> None:

    monkeypatch.setenv("LOCALAPPDATA", str(tmp_path))
    win = cast(lc.WindowsPlatform, _platform_for_test(lc.WindowsPlatform, tmp_path))
    monkeypatch.setattr(lc, "run", _recording_run([], returncode_for=lambda cmd: 3010))
    with pytest.raises(lc.CheckError) as exc_info:
        win.install(tmp_path / "msiexec-install.log")
    assert exc_info.value.exit_code == lc.EXIT_ASSERT
    assert _PREV_MSI_NAME in str(exc_info.value)
    assert "3010" in str(exc_info.value)

def _mac_with_fake_home(
    monkeypatch: pytest.MonkeyPatch, tmp_path: Path
) -> tuple[lc.MacOSPlatform, Path]:

    monkeypatch.setattr(Path, "home", lambda: tmp_path)
    mount_dir = tmp_path / "mount"
    mount_dir.mkdir()

    monkeypatch.setattr(tempfile, "mkdtemp", lambda **kwargs: str(mount_dir))
    mac = cast(lc.MacOSPlatform, _platform_for_test(lc.MacOSPlatform, tmp_path))
    return mac, mount_dir

def test_macos_install_dittos_app_to_full_app_path(
    monkeypatch: pytest.MonkeyPatch, tmp_path: Path
) -> None:

    mac, mount_dir = _mac_with_fake_home(monkeypatch, tmp_path)
    commands: list[list[str]] = []
    monkeypatch.setattr(lc, "run", _recording_run(commands))
    mac.install(tmp_path / "unused.log")
    app = tmp_path / "Applications" / "Kailash Tunnel Client.app"
    assert commands == [
        [
            "hdiutil", "attach", str(tmp_path / "pkg.bin"),
            "-nobrowse", "-mountpoint", str(mount_dir),
        ],
        ["ditto", str(mount_dir / "Kailash Tunnel Client.app"), str(app)],
        ["hdiutil", "detach", str(mount_dir)],
        [str(app / "Contents" / "MacOS" / "kailash-tunnel-client"), "install", "--user"],
    ]
    assert (tmp_path / "Applications").is_dir()
    assert not mount_dir.exists()

def test_macos_install_ditto_failure_detaches_and_is_assert_error(
    monkeypatch: pytest.MonkeyPatch, tmp_path: Path
) -> None:

    mac, mount_dir = _mac_with_fake_home(monkeypatch, tmp_path)
    commands: list[list[str]] = []
    monkeypatch.setattr(lc, "run", _recording_run(commands, returncode_for=lambda cmd: 1 if cmd[0] == "ditto" else 0))
    with pytest.raises(lc.CheckError) as exc_info:
        mac.install(tmp_path / "unused.log")
    assert exc_info.value.exit_code == lc.EXIT_ASSERT
    assert "ditto" in str(exc_info.value)
    assert ["hdiutil", "detach", str(mount_dir)] in commands
    assert all("install" not in cmd for cmd in commands)

def test_macos_install_applications_dir_uncreatable_detaches_mount(
    monkeypatch: pytest.MonkeyPatch, tmp_path: Path
) -> None:

    (tmp_path / "Applications").write_text("占位文件，不是目录", encoding="utf-8")
    mac, mount_dir = _mac_with_fake_home(monkeypatch, tmp_path)
    commands: list[list[str]] = []
    monkeypatch.setattr(lc, "run", _recording_run(commands))
    with pytest.raises(lc.CheckError) as exc_info:
        mac.install(tmp_path / "unused.log")
    assert exc_info.value.exit_code == lc.EXIT_ASSERT
    assert "Applications" in str(exc_info.value)
    assert ["hdiutil", "detach", str(mount_dir)] in commands
    assert all(cmd[0] != "ditto" for cmd in commands)

def test_macos_install_attach_failure_removes_mount_dir(
    monkeypatch: pytest.MonkeyPatch, tmp_path: Path
) -> None:

    mac, mount_dir = _mac_with_fake_home(monkeypatch, tmp_path)
    commands: list[list[str]] = []
    monkeypatch.setattr(
        lc, "run",
        _recording_run(commands, returncode_for=lambda cmd: 1 if cmd[0] == "hdiutil" else 0),
    )
    with pytest.raises(lc.CheckError) as exc_info:
        mac.install(tmp_path / "unused.log")
    assert exc_info.value.exit_code == lc.EXIT_ASSERT
    assert "attach" in str(exc_info.value)
    assert not mount_dir.exists()
    assert all("detach" not in cmd for cmd in commands)

def _write_installed_app(tmp_path: Path, version: str = "0.11.7") -> None:

    contents = tmp_path / "Applications" / lc.MAC_APP_DIR_NAME / "Contents"
    contents.mkdir(parents=True)
    (contents / "Info.plist").write_bytes(
        plistlib.dumps({"CFBundleShortVersionString": version})
    )
    agents_dir = tmp_path / "Library" / "LaunchAgents"
    agents_dir.mkdir(parents=True)
    for label in (lc.MAC_LABEL, lc.MAC_UI_LABEL):
        (agents_dir / f"{label}.plist").write_bytes(b"plist")

def test_macos_assert_registered_checks_files_only(
    monkeypatch: pytest.MonkeyPatch, tmp_path: Path
) -> None:

    monkeypatch.setattr(Path, "home", lambda: tmp_path)
    _write_installed_app(tmp_path)
    mac = cast(lc.MacOSPlatform, _platform_for_test(lc.MacOSPlatform, tmp_path))
    commands: list[list[str]] = []
    monkeypatch.setattr(lc, "run", _recording_run(commands, returncode_for=lambda cmd: 113))
    mac.assert_registered()
    assert commands == []

def test_macos_assert_registered_missing_plist_is_assert_error(
    monkeypatch: pytest.MonkeyPatch, tmp_path: Path
) -> None:

    monkeypatch.setattr(Path, "home", lambda: tmp_path)
    _write_installed_app(tmp_path)
    (tmp_path / "Library" / "LaunchAgents" / f"{lc.MAC_UI_LABEL}.plist").unlink()
    mac = cast(lc.MacOSPlatform, _platform_for_test(lc.MacOSPlatform, tmp_path))
    monkeypatch.setattr(lc, "run", _recording_run([]))
    with pytest.raises(lc.CheckError) as exc_info:
        mac.assert_registered()
    assert exc_info.value.exit_code == lc.EXIT_ASSERT
    assert lc.MAC_UI_LABEL in str(exc_info.value)

@pytest.mark.parametrize(
    "print_exit_code, passes",
    [(0, True), (113, False)],
    ids=["loaded-exit-0", "not-loaded-nonzero"],
)
def test_macos_assert_service_registered_after_start(
    monkeypatch: pytest.MonkeyPatch, tmp_path: Path, print_exit_code: int, passes: bool
) -> None:

    mac = cast(lc.MacOSPlatform, _platform_for_test(lc.MacOSPlatform, tmp_path))
    commands: list[list[str]] = []
    monkeypatch.setattr(
        lc,
        "run",
        _recording_run(
            commands,
            returncode_for=lambda cmd: 0 if cmd[0] == "id" else print_exit_code,
            stdout_for=lambda cmd: "501\n" if cmd[0] == "id" else "",
        ),
    )
    if passes:
        mac.assert_service_registered()
    else:
        with pytest.raises(lc.CheckError) as exc_info:
            mac.assert_service_registered()
        assert exc_info.value.exit_code == lc.EXIT_ASSERT
        assert "gui 域" in str(exc_info.value)
    assert ["launchctl", "print", f"gui/501/{lc.MAC_LABEL}"] in commands

def test_other_platforms_assert_service_registered_run_nothing(
    monkeypatch: pytest.MonkeyPatch, tmp_path: Path
) -> None:

    commands: list[list[str]] = []
    monkeypatch.setattr(lc, "run", _recording_run(commands))
    _platform_for_test(lc.WindowsPlatform, tmp_path).assert_service_registered()
    _platform_for_test(lc.LinuxDebPlatform, tmp_path).assert_service_registered()
    assert commands == []

def test_windows_upgrade_requires_install_log_round_added(
    monkeypatch: pytest.MonkeyPatch, tmp_path: Path
) -> None:

    monkeypatch.setenv("LOCALAPPDATA", str(tmp_path))
    win = _platform_for_test(lc.WindowsPlatform, tmp_path)
    state_dir = tmp_path / "Kailash Tunnel Client"
    state_dir.mkdir()
    log = state_dir / "installer.log"
    log.write_text(
        "=== preinstall 2027-01-01 ===\n=== postinstall 2027-01-01 ===\n", encoding="utf-8"
    )
    msi_log = tmp_path / "msiexec-upgrade.log"

    def fake_run_no_append(
        cmd: list[str],
        timeout_s: float,
        stdin: str | None = None,
        env: dict[str, str] | None = None,
    ) -> subprocess.CompletedProcess[str]:
        return subprocess.CompletedProcess(cmd, 0, stdout="", stderr="")

    monkeypatch.setattr(lc, "run", fake_run_no_append)
    with pytest.raises(lc.CheckError) as exc_info:
        win.upgrade(msi_log)
    assert exc_info.value.exit_code == lc.EXIT_ASSERT

    def fake_run_appends(
        cmd: list[str],
        timeout_s: float,
        stdin: str | None = None,
        env: dict[str, str] | None = None,
    ) -> subprocess.CompletedProcess[str]:
        with log.open("a", encoding="utf-8") as fh:
            fh.write("=== preinstall 2027-01-02 ===\n=== postinstall 2027-01-02 ===\n")
        return subprocess.CompletedProcess(cmd, 0, stdout="", stderr="")

    monkeypatch.setattr(lc, "run", fake_run_appends)
    win.upgrade(msi_log)

def test_windows_upgrade_install_log_missing_before_is_still_required_after(
    monkeypatch: pytest.MonkeyPatch, tmp_path: Path
) -> None:

    monkeypatch.setenv("LOCALAPPDATA", str(tmp_path))
    win = _platform_for_test(lc.WindowsPlatform, tmp_path)
    (tmp_path / "Kailash Tunnel Client").mkdir()

    def fake_run(
        cmd: list[str],
        timeout_s: float,
        stdin: str | None = None,
        env: dict[str, str] | None = None,
    ) -> subprocess.CompletedProcess[str]:
        return subprocess.CompletedProcess(cmd, 0, stdout="", stderr="")

    monkeypatch.setattr(lc, "run", fake_run)
    with pytest.raises(lc.CheckError):
        win.upgrade(tmp_path / "msiexec-upgrade.log")

def test_windows_upgrade_missing_postinstall_block_is_assert_error(
    monkeypatch: pytest.MonkeyPatch, tmp_path: Path
) -> None:

    monkeypatch.setenv("LOCALAPPDATA", str(tmp_path))
    win = _platform_for_test(lc.WindowsPlatform, tmp_path)
    state_dir = tmp_path / "Kailash Tunnel Client"
    state_dir.mkdir()
    log = state_dir / "installer.log"
    log.write_text(
        "=== preinstall 2027-01-01 ===\n=== postinstall 2027-01-01 ===\n", encoding="utf-8"
    )

    def fake_run_appends_pre_only(
        cmd: list[str],
        timeout_s: float,
        stdin: str | None = None,
        env: dict[str, str] | None = None,
    ) -> subprocess.CompletedProcess[str]:
        with log.open("a", encoding="utf-8") as fh:
            fh.write("=== preinstall 2027-01-02 ===\n")
        return subprocess.CompletedProcess(cmd, 0, stdout="", stderr="")

    monkeypatch.setattr(lc, "run", fake_run_appends_pre_only)
    with pytest.raises(lc.CheckError) as exc_info:
        win.upgrade(tmp_path / "msiexec-upgrade.log")
    assert exc_info.value.exit_code == lc.EXIT_ASSERT

def test_config_sha256_windows_reads_user_file(
    monkeypatch: pytest.MonkeyPatch, tmp_path: Path
) -> None:

    monkeypatch.setenv("LOCALAPPDATA", str(tmp_path))
    win = _platform_for_test(lc.WindowsPlatform, tmp_path)
    env_file = tmp_path / "Kailash Tunnel Client" / "client.env"
    env_file.parent.mkdir()
    env_file.write_bytes(b"server=1.2.3.4:49100\n")
    assert win.config_sha256() == hashlib.sha256(b"server=1.2.3.4:49100\n").hexdigest()

def test_config_sha256_macos_reads_user_file(
    monkeypatch: pytest.MonkeyPatch, tmp_path: Path
) -> None:

    monkeypatch.setattr(Path, "home", lambda: tmp_path)
    mac = _platform_for_test(lc.MacOSPlatform, tmp_path)
    env_file = tmp_path / "Library" / "Application Support" / "Kailash Tunnel Client" / "client.env"
    env_file.parent.mkdir(parents=True)
    env_file.write_bytes(b"server=1.2.3.4:49100")
    assert mac.config_sha256() == hashlib.sha256(b"server=1.2.3.4:49100").hexdigest()

def test_config_sha256_windows_missing_file_is_assert_error(
    monkeypatch: pytest.MonkeyPatch, tmp_path: Path
) -> None:

    monkeypatch.setenv("LOCALAPPDATA", str(tmp_path))
    win = _platform_for_test(lc.WindowsPlatform, tmp_path)
    with pytest.raises(lc.CheckError) as exc_info:
        win.config_sha256()
    assert exc_info.value.exit_code == lc.EXIT_ASSERT

def test_config_sha256_deb_parses_sha256sum_output(
    monkeypatch: pytest.MonkeyPatch, tmp_path: Path
) -> None:

    deb = _platform_for_test(lc.LinuxDebPlatform, tmp_path)
    digest = "ab" * 32
    commands: list[list[str]] = []

    def fake_run(
        cmd: list[str],
        timeout_s: float,
        stdin: str | None = None,
        env: dict[str, str] | None = None,
    ) -> subprocess.CompletedProcess[str]:
        commands.append(cmd)
        return subprocess.CompletedProcess(
            cmd, 0, stdout=f"{digest}  /etc/credstore/kailash-tunnel-client.env\n", stderr=""
        )

    monkeypatch.setattr(lc, "run", fake_run)
    assert deb.config_sha256() == digest
    assert commands == [["sudo", "sha256sum", "/etc/credstore/kailash-tunnel-client.env"]]

def test_config_sha256_deb_command_failure_is_assert_error(
    monkeypatch: pytest.MonkeyPatch, tmp_path: Path
) -> None:

    deb = _platform_for_test(lc.LinuxDebPlatform, tmp_path)

    def fake_run(
        cmd: list[str],
        timeout_s: float,
        stdin: str | None = None,
        env: dict[str, str] | None = None,
    ) -> subprocess.CompletedProcess[str]:
        return subprocess.CompletedProcess(cmd, 1, stdout="", stderr="No such file\n")

    monkeypatch.setattr(lc, "run", fake_run)
    with pytest.raises(lc.CheckError) as exc_info:
        deb.config_sha256()
    assert exc_info.value.exit_code == lc.EXIT_ASSERT

def test_config_sha256_deb_unparseable_output_is_driver_error(
    monkeypatch: pytest.MonkeyPatch, tmp_path: Path
) -> None:

    deb = _platform_for_test(lc.LinuxDebPlatform, tmp_path)

    def fake_run(
        cmd: list[str],
        timeout_s: float,
        stdin: str | None = None,
        env: dict[str, str] | None = None,
    ) -> subprocess.CompletedProcess[str]:
        return subprocess.CompletedProcess(cmd, 0, stdout="garbage\n", stderr="")

    monkeypatch.setattr(lc, "run", fake_run)
    with pytest.raises(lc.CheckError) as exc_info:
        deb.config_sha256()
    assert exc_info.value.exit_code == lc.EXIT_DRIVER

def test_deb_assert_unregistered_checks_config_via_sudo(
    monkeypatch: pytest.MonkeyPatch, tmp_path: Path
) -> None:

    deb = _platform_for_test(lc.LinuxDebPlatform, tmp_path)
    commands: list[list[str]] = []

    def fake_run(
        cmd: list[str],
        timeout_s: float,
        stdin: str | None = None,
        env: dict[str, str] | None = None,
    ) -> subprocess.CompletedProcess[str]:
        commands.append(cmd)
        if cmd[:2] == ["sudo", "test"]:
            return subprocess.CompletedProcess(cmd, 0, stdout="", stderr="")
        if "is-enabled" in cmd:
            return subprocess.CompletedProcess(cmd, 1, stdout="", stderr="")
        if cmd[:1] == ["dpkg"]:
            return subprocess.CompletedProcess(
                cmd, 0, stdout="Status: deinstall ok config-files\n", stderr=""
            )
        return subprocess.CompletedProcess(cmd, 0, stdout="", stderr="")

    monkeypatch.setattr(lc, "run", fake_run)
    deb.assert_unregistered()
    assert ["sudo", "test", "-f", "/etc/credstore/kailash-tunnel-client.env"] in commands

def test_deb_assert_unregistered_missing_config_is_assert_error(
    monkeypatch: pytest.MonkeyPatch, tmp_path: Path
) -> None:

    deb = _platform_for_test(lc.LinuxDebPlatform, tmp_path)

    def fake_run(
        cmd: list[str],
        timeout_s: float,
        stdin: str | None = None,
        env: dict[str, str] | None = None,
    ) -> subprocess.CompletedProcess[str]:
        if cmd[:2] == ["sudo", "test"]:
            return subprocess.CompletedProcess(cmd, 1, stdout="", stderr="")
        if "is-enabled" in cmd:
            return subprocess.CompletedProcess(cmd, 1, stdout="", stderr="")
        if cmd[:1] == ["dpkg"]:
            return subprocess.CompletedProcess(cmd, 0, stdout="Status: deinstall ok config-files\n", stderr="")
        return subprocess.CompletedProcess(cmd, 0, stdout="", stderr="")

    monkeypatch.setattr(lc, "run", fake_run)
    with pytest.raises(lc.CheckError) as exc_info:
        deb.assert_unregistered()
    assert exc_info.value.exit_code == lc.EXIT_ASSERT

def test_parse_status_unparseable_output_exits_driver() -> None:

    with pytest.raises(lc.CheckError) as exc_info:
        lc.parse_status("totally not json")
    assert exc_info.value.exit_code == lc.EXIT_DRIVER

def test_socks5_http_get_garbage_http_is_driver_error() -> None:

    garbage = socket.socket(socket.AF_INET, socket.SOCK_STREAM)
    garbage.bind(("127.0.0.1", 0))
    garbage.listen(1)
    garbage_port = int(garbage.getsockname()[1])
    serve_done = threading.Event()

    def serve_garbage() -> None:
        conn, _ = garbage.accept()
        with conn:
            conn.sendall(b"definitely-not-http\r\n\r\n")
        serve_done.set()

    thread = threading.Thread(target=serve_garbage, daemon=True)
    thread.start()
    socks = _MiniSocks5()
    socks.start()
    try:
        with pytest.raises(lc.CheckError) as exc_info:
            lc.socks5_http_get("127.0.0.1", socks.port, f"http://127.0.0.1:{garbage_port}/", 5.0)
        assert exc_info.value.exit_code == lc.EXIT_DRIVER
    finally:
        socks.stop()
        serve_done.wait(timeout=5)
        thread.join(timeout=5)
        garbage.close()

def test_socks5_http_get_no_header_separator_is_driver_error() -> None:

    garbage = socket.socket(socket.AF_INET, socket.SOCK_STREAM)
    garbage.bind(("127.0.0.1", 0))
    garbage.listen(1)
    garbage_port = int(garbage.getsockname()[1])
    serve_done = threading.Event()

    def serve_garbage() -> None:
        conn, _ = garbage.accept()
        with conn:
            conn.sendall(b"no-separator")
        serve_done.set()

    thread = threading.Thread(target=serve_garbage, daemon=True)
    thread.start()
    socks = _MiniSocks5()
    socks.start()
    try:
        with pytest.raises(lc.CheckError) as exc_info:
            lc.socks5_http_get("127.0.0.1", socks.port, f"http://127.0.0.1:{garbage_port}/", 5.0)
        assert exc_info.value.exit_code == lc.EXIT_DRIVER
    finally:
        socks.stop()
        serve_done.wait(timeout=5)
        thread.join(timeout=5)
        garbage.close()

def test_diag_write_steps_log_and_status_json(tmp_path: Path) -> None:

    diag_dir = tmp_path / "nested" / "diag"
    status = lc.Status(
        config_state="valid",
        service_state="running",
        connection_state="connected",
        run_id="run-7",
        denied_dials=3,
        last_error="",
        client_version="0.11.7",
    )
    diag = lc.Diag(steps_log=["$ fake-cmd version\n退出码 0", "$ fake-cmd status --json\n退出码 0"],
                   status=status)
    diag.write(diag_dir)
    steps_text = (diag_dir / "steps.log").read_text(encoding="utf-8")
    assert "$ fake-cmd version" in steps_text
    assert "$ fake-cmd status --json" in steps_text
    snapshot = json.loads((diag_dir / "status.json").read_text(encoding="utf-8"))
    assert snapshot == {
        "configState": "valid",
        "serviceState": "running",
        "connectionState": "connected",
        "runId": "run-7",
        "deniedDials": 3,
        "lastError": "",
        "clientVersion": "0.11.7",
    }

def test_diag_write_status_none_writes_empty_object(tmp_path: Path) -> None:

    diag_dir = tmp_path / "diag"
    lc.Diag(steps_log=[], status=None).write(diag_dir)
    assert (diag_dir / "steps.log").read_text(encoding="utf-8") == ""
    assert json.loads((diag_dir / "status.json").read_text(encoding="utf-8")) == {}

def test_diag_write_failure_warns_and_does_not_raise(
    tmp_path: Path, capsys: pytest.CaptureFixture[str]
) -> None:

    diag_dir = tmp_path / "diag"
    diag_dir.write_text("占位文件，不是目录", encoding="utf-8")
    diag = lc.Diag(steps_log=["$ fake-cmd version\n退出码 0"], status=None)
    diag.write(diag_dir)
    err = capsys.readouterr().err
    assert "清理失败" in err
    assert str(diag_dir) in err

def _connected_status(run_id: str) -> lc.Status:

    return lc.Status(
        config_state="valid",
        service_state="running",
        connection_state="connected",
        run_id=run_id,
        denied_dials=0,
        last_error="",
        client_version="0.11.7",
    )

def test_status_now_records_snapshot_into_diag(
    monkeypatch: pytest.MonkeyPatch, tmp_path: Path
) -> None:

    deb = _platform_for_test(lc.LinuxDebPlatform, tmp_path)
    diag = lc.Diag(steps_log=[])

    def fake_run(
        cmd: list[str],
        timeout_s: float,
        stdin: str | None = None,
        env: dict[str, str] | None = None,
    ) -> subprocess.CompletedProcess[str]:
        assert cmd == ["sudo", "/usr/bin/kailash-tunnel-client", "status", "--json"]
        return subprocess.CompletedProcess(
            cmd, 0,
            stdout=json.dumps({
                "configState": "valid", "serviceState": "running",
                "connectionState": "connected", "runId": "run-9",
                "deniedDials": 2, "lastError": "", "clientVersion": "0.11.7",
            }) + "\n",
            stderr="",
        )

    monkeypatch.setattr(lc, "run", fake_run)
    st = lc._status_now(deb, diag)
    assert st.run_id == "run-9"
    assert diag.status is st

def test_poll_connected_returns_first_connected_status(
    monkeypatch: pytest.MonkeyPatch, tmp_path: Path
) -> None:

    deb = _platform_for_test(lc.LinuxDebPlatform, tmp_path)
    diag = lc.Diag(steps_log=[])
    st = _connected_status("run-1")
    monkeypatch.setattr(lc, "_status_now", lambda platform_obj, d: st)
    assert lc._poll_connected(deb, diag) is st

def test_poll_connected_requires_new_run_id_when_given(
    monkeypatch: pytest.MonkeyPatch, tmp_path: Path
) -> None:

    deb = _platform_for_test(lc.LinuxDebPlatform, tmp_path)
    diag = lc.Diag(steps_log=[])
    old = _connected_status("run-1")
    new = _connected_status("run-2")
    statuses = iter([old, old, new])
    monkeypatch.setattr(lc, "_status_now", lambda platform_obj, d: next(statuses))
    returned = lc._poll_connected(deb, diag, prev_run_id="run-1")
    assert returned is new

def test_poll_connected_timeout_is_assert_error(
    monkeypatch: pytest.MonkeyPatch, tmp_path: Path
) -> None:

    deb = _platform_for_test(lc.LinuxDebPlatform, tmp_path)
    diag = lc.Diag(steps_log=[])
    monkeypatch.setattr(lc, "_CONNECT_WAIT_TIMEOUT_S", 0.3)
    monkeypatch.setattr(lc, "_CONNECT_POLL_INTERVAL_S", 0.05)
    disconnected = lc.Status(
        config_state="valid", service_state="running", connection_state="starting",
        run_id="run-1", denied_dials=0, last_error="", client_version="0.11.7",
    )
    monkeypatch.setattr(lc, "_status_now", lambda platform_obj, d: disconnected)
    start = time.monotonic()
    with pytest.raises(lc.CheckError) as exc_info:
        lc._poll_connected(deb, diag)
    assert time.monotonic() - start < 5.0
    assert exc_info.value.exit_code == lc.EXIT_ASSERT

def _smoke_status(run_id: str, denied_dials: int) -> lc.Status:

    return lc.Status(
        config_state="valid",
        service_state="running",
        connection_state="connected",
        run_id=run_id,
        denied_dials=denied_dials,
        last_error="",
        client_version="0.11.7",
    )

def _setup_smoke_fakes(
    monkeypatch: pytest.MonkeyPatch,
    endpoints: lc.SmokeEndpoints,
    statuses: list[lc.Status],
    polls: list[lc.Status],
    get_errors: dict[int, Exception],
) -> list[str]:

    monkeypatch.setattr(
        lc, "_configure", lambda *args, **kwargs: {"configSaved": True, "restarted": True}
    )
    monkeypatch.setattr(
        lc,
        "run",
        lambda cmd, timeout_s, stdin=None, env=None: subprocess.CompletedProcess(
            cmd, 0, stdout="", stderr=""
        ),
    )
    polls_iter = iter(polls)
    monkeypatch.setattr(lc, "_poll_connected", lambda *args, **kwargs: next(polls_iter))
    statuses_iter = iter(statuses)
    monkeypatch.setattr(lc, "_status_now", lambda *args, **kwargs: next(statuses_iter))
    urls: list[str] = []

    def fake_get(
        socks_host: str, socks_port: int, url: str, timeout_s: float
    ) -> tuple[int, bytes]:
        urls.append(url)
        error = get_errors.get(len(urls) - 1)
        if error is not None:
            raise error
        return 200, f"loopback-ok token={endpoints.token}".encode("utf-8")

    monkeypatch.setattr(lc, "socks5_http_get", fake_get)
    return urls

@pytest.mark.parametrize(
    "tunnel_error",
    [
        ConnectionError("对端在读满 4 字节前关闭连接"),
        socket.timeout("挂起直到超时"),
    ],
    ids=["conn-broken-form", "hang-timeout-form"],
)
def test_phase_smoke_step4_tunnel_failure_is_assert_error(
    monkeypatch: pytest.MonkeyPatch, tmp_path: Path, tunnel_error: Exception
) -> None:

    p = _platform_for_test(lc.LinuxDebPlatform, tmp_path)
    diag = lc.Diag(steps_log=[])
    endpoints = lc.SmokeEndpoints(
        chisel_port=1, socks_port=2, http_port=3, password="pw", token="tok-x"
    )
    baseline = _smoke_status("run-1", 0)
    _setup_smoke_fakes(
        monkeypatch,
        endpoints,
        statuses=[baseline],
        polls=[baseline],
        get_errors={0: tunnel_error},
    )
    with pytest.raises(lc.CheckError) as exc_info:
        lc.phase_smoke(p, diag, endpoints)
    assert exc_info.value.exit_code == lc.EXIT_ASSERT
    assert "回环取页失败" in str(exc_info.value)

def test_phase_smoke_step5_hang_timeout_without_rejection_is_assert_error(
    monkeypatch: pytest.MonkeyPatch, tmp_path: Path
) -> None:

    p = _platform_for_test(lc.LinuxDebPlatform, tmp_path)
    diag = lc.Diag(steps_log=[])
    endpoints = lc.SmokeEndpoints(
        chisel_port=1, socks_port=2, http_port=3, password="pw", token="tok-x"
    )
    baseline = _smoke_status("run-1", 0)
    _setup_smoke_fakes(
        monkeypatch,
        endpoints,
        statuses=[_smoke_status("run-1", 0)],
        polls=[baseline],
        get_errors={1: socket.timeout("拨号挂起直到 15s 超时")},
    )
    with pytest.raises(lc.CheckError) as exc_info:
        lc.phase_smoke(p, diag, endpoints)
    assert exc_info.value.exit_code == lc.EXIT_ASSERT
    message = str(exc_info.value)
    assert "挂起超时" in message
    assert "0 → 0" in message

def test_phase_smoke_step5_hang_timeout_with_rejection_recorded_keeps_flow(
    monkeypatch: pytest.MonkeyPatch, tmp_path: Path
) -> None:

    p = _platform_for_test(lc.LinuxDebPlatform, tmp_path)
    diag = lc.Diag(steps_log=[])
    endpoints = lc.SmokeEndpoints(
        chisel_port=1, socks_port=2, http_port=3, password="pw", token="tok-x"
    )
    baseline = _smoke_status("run-1", 0)
    _setup_smoke_fakes(
        monkeypatch,
        endpoints,
        statuses=[
            _smoke_status("run-1", 4),
            _smoke_status("run-1", 4),
            _smoke_status("run-2", 0),
        ],
        polls=[baseline, _smoke_status("run-2", 0)],
        get_errors={1: socket.timeout("拨号挂起"), 2: socket.timeout("放行后挂起")},
    )
    lc.phase_smoke(p, diag, endpoints)

class _FakePlatform(lc.Platform):

    kind = "deb"

    def __init__(self, paths: lc.Paths, pkg: Path, version: str) -> None:
        super().__init__(paths, pkg, version)
        self.calls: list[str] = []
        self.preflight_error: Exception | None = None
        self.install_error: Exception | None = None

    def preflight(self) -> None:
        self.calls.append("preflight")
        if self.preflight_error is not None:
            raise self.preflight_error

    def install(self, msi_log: Path) -> None:
        self.calls.append("install")
        if self.install_error is not None:
            raise self.install_error

    def upgrade(self, msi_log: Path) -> None:
        self.calls.append("upgrade")

    def uninstall(self) -> None:
        self.calls.append("uninstall")

    def cli(self) -> Path:
        return Path("/fake/kailash-tunnel-client")

    def chisel(self) -> Path:
        return Path("/fake/chisel")

    def sudo_prefix(self) -> list[str]:
        return ["sudo"]

    def assert_registered(self) -> None:
        self.calls.append("assert_registered")

    def assert_service_registered(self) -> None:
        self.calls.append("assert_service_registered")

    def assert_unregistered(self) -> None:
        self.calls.append("assert_unregistered")

    def config_file(self) -> Path:
        return Path("/fake/client.env")

    def config_sha256(self) -> str:
        return "ab" * 32

class _FakePlatformInstalledPrev(_FakePlatform):

    @property
    def installed_version(self) -> str:
        return "0.0.1"

def _setup_main_env(monkeypatch: pytest.MonkeyPatch, tmp_path: Path, fake: _FakePlatform) -> None:

    host_arch = _host_arch()
    pkg_dir = tmp_path / "packages"
    pkg_dir.mkdir()
    pkg = pkg_dir / f"kailash-tunnel-client_0.11.7_{host_arch}.deb"
    pkg.write_bytes(b"pkg-bytes")
    digest = hashlib.sha256(b"pkg-bytes").hexdigest()
    (pkg_dir / "SHA256SUMS.txt").write_text(f"{digest}  {pkg.name}\n", encoding="utf-8")
    monkeypatch.setenv(lc.ENV_PACKAGES_DIR, str(pkg_dir))
    monkeypatch.setenv(lc.ENV_KIND, "deb")
    monkeypatch.setenv(lc.ENV_ARCH, host_arch)
    monkeypatch.setenv(lc.ENV_DIAG_DIR, str(tmp_path / "diag"))
    monkeypatch.setattr(lc, "make_platform", lambda paths, p, v: fake)

def _setup_main_env_msi(monkeypatch: pytest.MonkeyPatch, tmp_path: Path, *, with_prev: bool) -> None:

    host_arch = _host_arch()
    monkeypatch.setattr(sys, "platform", "win32")
    pkg_dir = tmp_path / "packages"
    pkg_dir.mkdir()
    pkg = pkg_dir / f"kailash-tunnel-client-0.11.7-win-{host_arch}.msi"
    pkg.write_bytes(b"pkg-bytes")
    digest = hashlib.sha256(b"pkg-bytes").hexdigest()
    (pkg_dir / "SHA256SUMS.txt").write_text(f"{digest}  {pkg.name}\n", encoding="utf-8")
    monkeypatch.setenv(lc.ENV_PACKAGES_DIR, str(pkg_dir))
    monkeypatch.setenv(lc.ENV_KIND, "msi")
    monkeypatch.setenv(lc.ENV_ARCH, host_arch)
    monkeypatch.setenv(lc.ENV_DIAG_DIR, str(tmp_path / "diag"))
    if with_prev:
        prev_dir = tmp_path / "prev"
        prev_dir.mkdir()
        (prev_dir / f"kailash-tunnel-client-0.0.1-win-{host_arch}.msi").write_bytes(b"prev")
        monkeypatch.setenv(lc.ENV_PREV_DIR, str(prev_dir))
    else:
        monkeypatch.delenv(lc.ENV_PREV_DIR, raising=False)

def test_main_preflight_failure_exits_3_with_marker(
    monkeypatch: pytest.MonkeyPatch, tmp_path: Path, capsys: pytest.CaptureFixture[str]
) -> None:

    fake = _FakePlatform(
        lc.Paths(packages_dir=tmp_path, diag_dir=tmp_path / "diag"), tmp_path / "p", "0.11.7"
    )
    fake.preflight_error = lc.CheckError(
        "runner 前置探测不过：systemctl is-system-running 退出码 1，stdout：'degraded'",
        lc.EXIT_PREFLIGHT,
    )
    _setup_main_env(monkeypatch, tmp_path, fake)
    assert lc.main() == lc.EXIT_PREFLIGHT
    out = capsys.readouterr().out
    assert out.splitlines()[0] == "PREFLIGHT: runner does not satisfy prerequisites"
    assert "degraded" in out
    assert "uninstall" not in fake.calls

@pytest.mark.parametrize(
    "exit_code", [lc.EXIT_DRIVER, lc.EXIT_ARGS], ids=["driver-timeout-4", "args-2"]
)
def test_main_preflight_other_check_errors_passthrough_not_3(
    monkeypatch: pytest.MonkeyPatch,
    tmp_path: Path,
    capsys: pytest.CaptureFixture[str],
    exit_code: int,
) -> None:

    fake = _FakePlatform(
        lc.Paths(packages_dir=tmp_path, diag_dir=tmp_path / "diag"), tmp_path / "p", "0.11.7"
    )
    fake.preflight_error = lc.CheckError(
        "命令超时（上限 60s）：sudo systemctl is-system-running", exit_code
    )
    _setup_main_env(monkeypatch, tmp_path, fake)
    assert lc.main() == exit_code
    captured = capsys.readouterr()
    assert "PREFLIGHT" not in captured.out
    assert "preflight 阶段检查失败" in captured.err
    assert f"退出码 {exit_code}" in captured.err
    assert "uninstall" not in fake.calls

def test_main_msi_without_prev_dir_exits_2(
    monkeypatch: pytest.MonkeyPatch, tmp_path: Path, capsys: pytest.CaptureFixture[str]
) -> None:

    _setup_main_env_msi(monkeypatch, tmp_path, with_prev=False)
    constructed: list[lc.Platform] = []
    real_make = lc.make_platform

    def spy_make(paths: lc.Paths, pkg: Path, version: str) -> lc.Platform:
        constructed.append(real_make(paths, pkg, version))
        return constructed[-1]

    monkeypatch.setattr(lc, "make_platform", spy_make)
    assert lc.main() == lc.EXIT_ARGS
    assert constructed == []
    assert lc.ENV_PREV_DIR in capsys.readouterr().err

def test_main_msi_with_prev_dir_builds_windows_platform(
    monkeypatch: pytest.MonkeyPatch, tmp_path: Path
) -> None:

    def fake_preflight(self: lc.WindowsPlatform) -> None:
        raise lc.CheckError("runner 前置探测不过：whoami /groups 退出码 1", lc.EXIT_PREFLIGHT)

    monkeypatch.setattr(lc.WindowsPlatform, "preflight", fake_preflight)
    _setup_main_env_msi(monkeypatch, tmp_path, with_prev=True)
    constructed: list[lc.Platform] = []
    real_make = lc.make_platform

    def spy_make(paths: lc.Paths, pkg: Path, version: str) -> lc.Platform:
        constructed.append(real_make(paths, pkg, version))
        return constructed[-1]

    monkeypatch.setattr(lc, "make_platform", spy_make)
    assert lc.main() == lc.EXIT_PREFLIGHT
    assert len(constructed) == 1
    assert isinstance(constructed[0], lc.WindowsPlatform)
    assert constructed[0].installed_version == "0.0.1"

def test_load_paths_creates_diag_dir_at_load(
    monkeypatch: pytest.MonkeyPatch, tmp_path: Path
) -> None:

    monkeypatch.setenv(lc.ENV_PACKAGES_DIR, str(tmp_path / "packages"))
    monkeypatch.setenv(lc.ENV_DIAG_DIR, str(tmp_path / "nested" / "diag"))
    paths = lc.load_paths()
    assert paths.diag_dir.is_dir()
    assert paths.prev_pkg is None

def test_load_paths_default_diag_dir_next_to_packages(
    monkeypatch: pytest.MonkeyPatch, tmp_path: Path
) -> None:

    monkeypatch.setenv(lc.ENV_PACKAGES_DIR, str(tmp_path / "packages"))
    monkeypatch.delenv(lc.ENV_DIAG_DIR, raising=False)
    paths = lc.load_paths()
    assert paths.diag_dir == tmp_path / "diagnostics"
    assert paths.diag_dir.is_dir()

def test_main_diag_dir_uncreatable_is_args_error(
    monkeypatch: pytest.MonkeyPatch,
    tmp_path: Path,
    capsys: pytest.CaptureFixture[str],
) -> None:

    fake = _FakePlatform(
        lc.Paths(packages_dir=tmp_path, diag_dir=tmp_path / "diag"), tmp_path / "p", "0.11.7"
    )
    _setup_main_env(monkeypatch, tmp_path, fake)
    (tmp_path / "diag").write_text("占位文件，不是目录", encoding="utf-8")
    assert lc.main() == lc.EXIT_ARGS
    assert fake.calls == []
    assert "诊断目录建不了" in capsys.readouterr().err

def test_reconfigure_stdio_utf8_replace(monkeypatch: pytest.MonkeyPatch) -> None:

    out_raw, err_raw = io.BytesIO(), io.BytesIO()
    out = io.TextIOWrapper(out_raw, encoding="cp1252", errors="strict")
    err = io.TextIOWrapper(err_raw, encoding="cp1252", errors="strict")
    monkeypatch.setattr(sys, "stdout", out)
    monkeypatch.setattr(sys, "stderr", err)
    lc._reconfigure_stdio()
    assert (out.encoding, out.errors) == ("utf-8", "replace")
    assert (err.encoding, err.errors) == ("utf-8", "replace")
    print("断言失败", file=sys.stdout)
    print("清理失败", file=sys.stderr)
    out.flush()
    err.flush()
    assert "断言失败".encode("utf-8") in out_raw.getvalue()
    assert "清理失败".encode("utf-8") in err_raw.getvalue()

def test_main_reconfigure_stdio_failure_leaves_trace_and_continues(
    monkeypatch: pytest.MonkeyPatch, capsys: pytest.CaptureFixture[str]
) -> None:

    def broken() -> None:
        raise OSError("stdio 流损坏")

    monkeypatch.setattr(lc, "_reconfigure_stdio", broken)
    monkeypatch.delenv(lc.ENV_PACKAGES_DIR, raising=False)
    assert lc.main() == lc.EXIT_ARGS
    err = capsys.readouterr().err
    assert "stdio 重配置失败" in err
    assert "OSError" in err

def test_run_decodes_non_utf8_output_with_replacement() -> None:

    code = (
        "import sys; sys.stdout.buffer.write(b'\\xd6\\xd0\\xce\\xc4 ok\\n');"
        " sys.stderr.buffer.write(b'\\xff'); sys.exit(3)"
    )
    proc = lc.run([sys.executable, "-c", code], 60.0)
    assert proc.returncode == 3
    assert "ok" in proc.stdout
    assert "\ufffd" in proc.stdout
    assert proc.stderr == "\ufffd"

def test_main_preflight_oserror_exits_3(
    monkeypatch: pytest.MonkeyPatch, tmp_path: Path, capsys: pytest.CaptureFixture[str]
) -> None:

    fake = _FakePlatform(
        lc.Paths(packages_dir=tmp_path, diag_dir=tmp_path / "diag"), tmp_path / "p", "0.11.7"
    )
    fake.preflight_error = FileNotFoundError(2, "No such file or directory", "sudo")
    _setup_main_env(monkeypatch, tmp_path, fake)
    assert lc.main() == lc.EXIT_PREFLIGHT
    out = capsys.readouterr().out
    assert out.splitlines()[0] == "PREFLIGHT: runner does not satisfy prerequisites"
    assert "sudo" in out
    assert "uninstall" not in fake.calls

def test_main_preflight_generic_exception_exits_4(
    monkeypatch: pytest.MonkeyPatch, tmp_path: Path, capsys: pytest.CaptureFixture[str]
) -> None:

    fake = _FakePlatform(
        lc.Paths(packages_dir=tmp_path, diag_dir=tmp_path / "diag"), tmp_path / "p", "0.11.7"
    )
    fake.preflight_error = ValueError("探测结果处理炸了")
    _setup_main_env(monkeypatch, tmp_path, fake)
    assert lc.main() == lc.EXIT_DRIVER
    assert "ValueError" in capsys.readouterr().err

def test_main_assert_failure_attempts_uninstall_and_writes_diag(
    monkeypatch: pytest.MonkeyPatch, tmp_path: Path, capsys: pytest.CaptureFixture[str]
) -> None:

    fake = _FakePlatform(
        lc.Paths(packages_dir=tmp_path, diag_dir=tmp_path / "diag"), tmp_path / "p", "0.11.7"
    )
    fake.install_error = lc.CheckError("dpkg -i 失败：退出码 1", lc.EXIT_ASSERT)
    _setup_main_env(monkeypatch, tmp_path, fake)
    assert lc.main() == lc.EXIT_ASSERT
    assert "uninstall" in fake.calls
    diag_dir = tmp_path / "diag"
    assert (diag_dir / "steps.log").is_file()

    assert json.loads((diag_dir / "status.json").read_text(encoding="utf-8")) == {}
    assert "还没有成功取到" in capsys.readouterr().err

def test_main_check_error_exit_code_passthrough(
    monkeypatch: pytest.MonkeyPatch, tmp_path: Path
) -> None:

    fake = _FakePlatform(
        lc.Paths(packages_dir=tmp_path, diag_dir=tmp_path / "diag"), tmp_path / "p", "0.11.7"
    )
    fake.install_error = lc.CheckError("命令超时（上限 60s）", lc.EXIT_DRIVER)
    _setup_main_env(monkeypatch, tmp_path, fake)
    assert lc.main() == lc.EXIT_DRIVER

def test_main_generic_exception_exits_driver(
    monkeypatch: pytest.MonkeyPatch, tmp_path: Path, capsys: pytest.CaptureFixture[str]
) -> None:

    fake = _FakePlatform(
        lc.Paths(packages_dir=tmp_path, diag_dir=tmp_path / "diag"), tmp_path / "p", "0.11.7"
    )
    fake.install_error = FileNotFoundError("chisel 二进制缺失")
    _setup_main_env(monkeypatch, tmp_path, fake)
    assert lc.main() == lc.EXIT_DRIVER
    err = capsys.readouterr().err
    assert "FileNotFoundError" in err

def test_main_load_unreadable_checksums_exits_4(
    monkeypatch: pytest.MonkeyPatch, tmp_path: Path, capsys: pytest.CaptureFixture[str]
) -> None:

    fake = _FakePlatform(
        lc.Paths(packages_dir=tmp_path, diag_dir=tmp_path / "diag"), tmp_path / "p", "0.11.7"
    )
    _setup_main_env(monkeypatch, tmp_path, fake)
    (tmp_path / "packages" / "SHA256SUMS.txt").write_bytes(b"\xff\xfe not-utf8\n")
    assert lc.main() == lc.EXIT_DRIVER
    assert "UnicodeDecodeError" in capsys.readouterr().err
    assert fake.calls == []

def test_main_missing_packages_dir_is_args_error(
    monkeypatch: pytest.MonkeyPatch, tmp_path: Path
) -> None:

    monkeypatch.delenv(lc.ENV_PACKAGES_DIR, raising=False)
    assert lc.main() == lc.EXIT_ARGS

def test_main_success_path_phases_in_order_and_endpoints_shutdown(
    monkeypatch: pytest.MonkeyPatch, tmp_path: Path
) -> None:

    fake = _FakePlatform(
        lc.Paths(packages_dir=tmp_path, diag_dir=tmp_path / "diag"), tmp_path / "p", "0.11.7"
    )
    _setup_main_env(monkeypatch, tmp_path, fake)
    events: list[str] = []
    auth_seen: list[str] = []
    token_seen: list[str] = []
    endpoints_seen: list[lc.SmokeEndpoints] = []

    @contextmanager
    def fake_chisel_server(platform_obj: lc.Platform, auth: str) -> Iterator[tuple[int, str]]:
        events.append("chisel-enter")
        auth_seen.append(auth)
        try:
            yield 49000, auth
        finally:
            events.append("chisel-exit")

    @contextmanager
    def fake_loopback(token: str) -> Iterator[tuple[int, str]]:
        events.append("loopback-enter")
        token_seen.append(token)
        try:
            yield 49152, token
        finally:
            events.append("loopback-exit")

    def fake_phase_install(p: lc.Platform, diag: lc.Diag) -> None:
        events.append("install")

    def fake_phase_smoke(p: lc.Platform, diag: lc.Diag, endpoints: lc.SmokeEndpoints) -> None:
        events.append("smoke")
        endpoints_seen.append(endpoints)

    def fake_phase_upgrade(p: lc.Platform, diag: lc.Diag) -> None:
        events.append("upgrade")

    def fake_phase_uninstall(p: lc.Platform, diag: lc.Diag) -> None:
        events.append("uninstall")

    monkeypatch.setattr(lc, "_chisel_server_for_platform", fake_chisel_server)
    monkeypatch.setattr(lc, "loopback_http", fake_loopback)
    monkeypatch.setattr(lc, "phase_install", fake_phase_install)
    monkeypatch.setattr(lc, "phase_smoke", fake_phase_smoke)
    monkeypatch.setattr(lc, "phase_upgrade", fake_phase_upgrade)
    monkeypatch.setattr(lc, "phase_uninstall", fake_phase_uninstall)

    assert lc.main() == lc.EXIT_OK
    assert events == [
        "install",
        "chisel-enter",
        "loopback-enter",
        "smoke",
        "upgrade",
        "loopback-exit",
        "chisel-exit",
        "uninstall",
    ]
    endpoints = endpoints_seen[0]
    assert endpoints.chisel_port == 49000
    assert endpoints.http_port == 49152
    assert endpoints.token == token_seen[0]
    assert endpoints.password == auth_seen[0].split(":", 1)[1]

def test_chisel_server_for_platform_runs_from_copied_binary_not_install_dir(
    monkeypatch: pytest.MonkeyPatch, tmp_path: Path
) -> None:

    fake = _FakePlatform(
        lc.Paths(packages_dir=tmp_path, diag_dir=tmp_path / "diag"), tmp_path / "p", "0.11.7"
    )
    install_chisel = tmp_path / "install-dir" / "chisel"
    install_chisel.parent.mkdir()
    install_chisel.write_bytes(b"chisel-bytes")
    install_chisel.chmod(0o755)

    monkeypatch.setattr(fake, "chisel", lambda: install_chisel)
    runner_temp = tmp_path / "runner-temp"
    runner_temp.mkdir()
    monkeypatch.setenv("RUNNER_TEMP", str(runner_temp))
    started: list[Path] = []

    @contextmanager
    def fake_chisel_server(chisel_path: Path, auth: str) -> Iterator[tuple[int, str]]:
        started.append(chisel_path)
        yield 49000, auth

    monkeypatch.setattr(lc, "chisel_server", fake_chisel_server)
    with lc._chisel_server_for_platform(fake, "ci:pw") as (port, auth):
        assert (port, auth) == (49000, "ci:pw")
        assert started[0] != install_chisel
        assert started[0].read_bytes() == b"chisel-bytes"
        assert started[0].stat().st_mode & 0o111
        assert started[0].parent.parent == runner_temp
        assert started[0].parent.name.startswith("ktc-chisel-run-")
    assert not started[0].parent.exists()

def test_chisel_run_base_priority(monkeypatch: pytest.MonkeyPatch, tmp_path: Path) -> None:

    fake = _FakePlatform(
        lc.Paths(packages_dir=tmp_path, diag_dir=tmp_path / "diag"), tmp_path / "p", "0.11.7"
    )
    monkeypatch.setenv("RUNNER_TEMP", str(tmp_path / "runner-temp"))
    assert lc._chisel_run_base(fake.paths) == tmp_path / "runner-temp"
    monkeypatch.delenv("RUNNER_TEMP")

    assert lc._chisel_run_base(fake.paths) == tmp_path

    orphan = lc.Paths(packages_dir=tmp_path, diag_dir=tmp_path / "no-such" / "diag")
    assert lc._chisel_run_base(orphan) == Path(tempfile.gettempdir())

def test_phase_install_and_upgrade_version_bases(
    monkeypatch: pytest.MonkeyPatch, tmp_path: Path
) -> None:

    fake = _FakePlatformInstalledPrev(
        lc.Paths(packages_dir=tmp_path, diag_dir=tmp_path / "diag"), tmp_path / "p", "0.11.7"
    )
    diag = lc.Diag(steps_log=[])
    expected_seen: list[str] = []
    monkeypatch.setattr(
        lc, "_assert_cli_version", lambda p, expected: expected_seen.append(expected)
    )
    just_installed = lc.Status(
        config_state="missing", service_state="stopped", connection_state="unconfigured",
        run_id="run-0", denied_dials=0, last_error="", client_version="0.0.1",
    )
    monkeypatch.setattr(lc, "_status_now", lambda p, d: just_installed)
    lc.phase_install(fake, diag)
    assert expected_seen == ["0.0.1"]
    monkeypatch.setattr(lc, "_poll_connected", lambda *args, **kwargs: _smoke_status("run-2", 0))
    lc.phase_upgrade(fake, diag)
    assert expected_seen == ["0.0.1", "0.11.7"]
    assert fake.calls == [
        "install", "assert_registered", "upgrade",
    ]

def test_phase_smoke_asserts_service_registered_between_start_and_poll(
    monkeypatch: pytest.MonkeyPatch, tmp_path: Path
) -> None:

    fake = _FakePlatform(
        lc.Paths(packages_dir=tmp_path, diag_dir=tmp_path / "diag"), tmp_path / "p", "0.11.7"
    )
    diag = lc.Diag(steps_log=[])
    endpoints = lc.SmokeEndpoints(
        chisel_port=1, socks_port=2, http_port=3, password="pw", token="tok-x"
    )
    baseline = _smoke_status("run-1", 0)
    _setup_smoke_fakes(
        monkeypatch,
        endpoints,
        statuses=[_smoke_status("run-1", 1), _smoke_status("run-2", 0)],
        polls=[baseline, _smoke_status("run-2", 0)],
        get_errors={1: ConnectionError("策略拒绝"), 2: socket.timeout("放行后挂起")},
    )
    stubbed_poll = lc._poll_connected
    stubbed_run = lc.run

    def recording_poll(*args: Any, **kwargs: Any) -> lc.Status:
        fake.calls.append("poll")
        return stubbed_poll(*args, **kwargs)

    def recording_run(
        cmd: list[str],
        timeout_s: float,
        stdin: str | None = None,
        env: dict[str, str] | None = None,
    ) -> subprocess.CompletedProcess[str]:
        if cmd[-1] == "start":
            fake.calls.append("start")
        return stubbed_run(cmd, timeout_s, stdin=stdin, env=env)

    monkeypatch.setattr(lc, "_poll_connected", recording_poll)
    monkeypatch.setattr(lc, "run", recording_run)
    lc.phase_smoke(fake, diag, endpoints)
    assert fake.calls.index("start") < fake.calls.index("assert_service_registered")
    assert fake.calls.index("assert_service_registered") < fake.calls.index("poll")

def test_diag_sources_table_matches_design() -> None:

    assert set(cd.DIAG_SOURCES) == {"msi", "dmg", "deb"}

    for sources in cd.DIAG_SOURCES.values():
        for src, target in sources:
            assert src.name == target
    assert len(cd.DIAG_SOURCES["msi"]) == 2
    for src, target in cd.DIAG_SOURCES["msi"]:
        assert target in ("installer.log", "client.log")
        assert "%LOCALAPPDATA%" in str(src)
        assert "Kailash Tunnel Client" in str(src)
    dmg_src, dmg_target = cd.DIAG_SOURCES["dmg"][0]
    assert dmg_target == "client.log"
    assert dmg_src == Path.home() / "Library" / "Logs" / "kailash-tunnel-client" / "client.log"
    assert cd.DIAG_SOURCES["deb"] == [
        (Path("/var/log/kailash-tunnel-client/client.log"), "client.log")
    ]

def test_collect_skips_missing_sources(
    monkeypatch: pytest.MonkeyPatch, tmp_path: Path
) -> None:

    monkeypatch.setattr(
        cd, "DIAG_SOURCES", {"dmg": [(tmp_path / "no-such-dir" / "client.log", "client.log")]}
    )
    assert cd.collect("dmg", tmp_path / "diag") == []

def test_collect_copies_existing(
    monkeypatch: pytest.MonkeyPatch, tmp_path: Path
) -> None:

    src_dir = tmp_path / "Logs" / "kailash-tunnel-client"
    src_dir.mkdir(parents=True)
    src = src_dir / "client.log"
    src.write_text("client-log-line\n", encoding="utf-8")
    monkeypatch.setattr(cd, "DIAG_SOURCES", {"dmg": [(src, "client.log")]})
    diag_dir = tmp_path / "diag"
    assert cd.collect("dmg", diag_dir) == ["client.log"]
    assert (diag_dir / "client.log").read_text(encoding="utf-8") == "client-log-line\n"

def test_journalctl_output_captured_for_deb(
    monkeypatch: pytest.MonkeyPatch, tmp_path: Path
) -> None:

    commands: list[list[str]] = []

    def fake_run(cmd: list[str], timeout_s: float) -> subprocess.CompletedProcess[str]:
        commands.append(cmd)
        if cmd[:2] == ["sudo", "cat"]:
            return subprocess.CompletedProcess(cmd, 1, stdout="", stderr="cat: 没有该文件\n")
        return subprocess.CompletedProcess(
            cmd, 0, stdout="journal-line-1\njournal-line-2\n", stderr=""
        )

    monkeypatch.setattr(cd, "run", fake_run)
    monkeypatch.setattr(
        cd,
        "DIAG_SOURCES",
        {"deb": [(Path("/var/log/kailash-tunnel-client/client.log"), "client.log")]},
    )
    diag_dir = tmp_path / "diag"
    collected = cd.collect("deb", diag_dir)
    assert ["sudo", "cat", "/var/log/kailash-tunnel-client/client.log"] in commands
    assert ["sudo", "journalctl", "-u", "kailash-tunnel-client", "--no-pager"] in commands
    assert (diag_dir / "journalctl.log").read_text(
        encoding="utf-8"
    ) == "journal-line-1\njournal-line-2\n"
    assert collected == ["journalctl.log"]

def test_deb_client_log_collected_via_sudo_cat(
    monkeypatch: pytest.MonkeyPatch, tmp_path: Path
) -> None:

    commands: list[list[str]] = []

    def fake_run(cmd: list[str], timeout_s: float) -> subprocess.CompletedProcess[str]:
        commands.append(cmd)
        return subprocess.CompletedProcess(cmd, 0, stdout="deb-client-log\n", stderr="")

    monkeypatch.setattr(cd, "run", fake_run)
    monkeypatch.setattr(
        cd,
        "DIAG_SOURCES",
        {"deb": [(Path("/var/log/kailash-tunnel-client/client.log"), "client.log")]},
    )
    diag_dir = tmp_path / "diag"
    assert cd.collect("deb", diag_dir) == ["client.log", "journalctl.log"]
    assert commands[0] == ["sudo", "cat", "/var/log/kailash-tunnel-client/client.log"]
    assert (diag_dir / "client.log").read_text(encoding="utf-8") == "deb-client-log\n"

def test_collect_unwritable_diag_dir_warns_and_returns_empty(
    monkeypatch: pytest.MonkeyPatch, tmp_path: Path, capsys: pytest.CaptureFixture[str]
) -> None:

    occupied = tmp_path / "occupied"
    occupied.write_text("占位文件，不是目录", encoding="utf-8")
    monkeypatch.setattr(
        cd, "DIAG_SOURCES", {"dmg": [(tmp_path / "absent.log", "client.log")]}
    )
    assert cd.collect("dmg", occupied) == []
    err = capsys.readouterr().err
    assert "跳过" in err
    assert str(occupied) in err

def test_main_collects_and_exits_0(monkeypatch: pytest.MonkeyPatch, tmp_path: Path) -> None:

    monkeypatch.setenv(cd.ENV_KIND, "dmg")
    monkeypatch.setenv(cd.ENV_DIAG_DIR, str(tmp_path / "diag"))
    monkeypatch.setattr(cd, "DIAG_SOURCES", {"dmg": [(tmp_path / "absent.log", "client.log")]})
    assert cd.main() == cd.EXIT_OK
    assert (tmp_path / "diag").is_dir()

def test_main_bad_kind_exits_2(
    monkeypatch: pytest.MonkeyPatch, tmp_path: Path, capsys: pytest.CaptureFixture[str]
) -> None:

    monkeypatch.setenv(cd.ENV_KIND, "exe")
    monkeypatch.setenv(cd.ENV_DIAG_DIR, str(tmp_path))
    assert cd.main() == cd.EXIT_ARGS
    assert cd.ENV_KIND in capsys.readouterr().err

def test_main_missing_diag_dir_exits_2(
    monkeypatch: pytest.MonkeyPatch, capsys: pytest.CaptureFixture[str]
) -> None:

    monkeypatch.setenv(cd.ENV_KIND, "dmg")
    monkeypatch.delenv(cd.ENV_DIAG_DIR, raising=False)
    assert cd.main() == cd.EXIT_ARGS
    assert cd.ENV_DIAG_DIR in capsys.readouterr().err
