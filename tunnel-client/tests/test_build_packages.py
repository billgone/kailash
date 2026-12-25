#
# Copyright (c) 2026 Yiting Qiang
# SPDX-License-Identifier: BUSL-1.1
#

from __future__ import annotations

import argparse
import ast
import base64
from collections.abc import Iterator
import gzip
import hashlib
import importlib.util
import io
import lzma
import os
import plistlib
import re
from dataclasses import dataclass
from importlib.machinery import ModuleSpec
from pathlib import Path
from types import ModuleType
from typing import TYPE_CHECKING, Any, Callable, Mapping, Protocol, Sequence, cast
import shutil
import struct
import subprocess
import sys
import tarfile

import pytest

if TYPE_CHECKING:
    import msi_reader as _msi_reader

BUILD_PACKAGES_PATH: Path = Path(__file__).resolve().parents[1] / "build-packages.py"

REPO_ROOT_FOR_TESTS: Path = Path(__file__).resolve().parents[2]

class Downloader(Protocol):

    def __call__(self, url: str, destination: Path) -> None: ...

class CommandRunner(Protocol):

    def __call__(self, argv: Sequence[str], cwd: Path, env: Mapping[str, str]) -> None: ...

class OutputCapture(Protocol):

    def __call__(self, argv: Sequence[str], cwd: Path, env: Mapping[str, str]) -> str: ...

PythonVersionInfo = tuple[int, int, int, str, int]

class BuildPackages(Protocol):

    TARGETS: Sequence[Any]

    CHISEL_FORK_VERSION: str
    CHISEL_FORK_SHA256: Mapping[str, str]
    MSI_UPGRADE_CODES: Mapping[str, str]
    CHISEL_LICENSE_NAME: str

    NFPM_VERSION: str
    ZAPP_VERSION: str
    RSRC_VERSION: str
    GO_LINUX_SHA256: Mapping[str, str]
    NFPM_LINUX_AMD64_SHA256: str
    NFPM_LINUX_ARM64_SHA256: str
    ZAPP_LINUX_AMD64_SHA256: str
    ZAPP_LINUX_ARM64_SHA256: str
    RSRC_LINUX_AMD64_SHA256: str
    RSRC_LINUX_ARM64_SHA256: str
    GO_MOD_DIRECTIVE_RE: re.Pattern[str]
    TRAY_ICON_STATES: Sequence[str]
    TRAY_ICON_SUFFIXES: Sequence[str]
    APP_ICON_SIZES: Sequence[int]
    TRAY_ASSETS_DIR: Path
    ICON_DIST_DIR: Path
    TUNNEL_ROOT: Path
    ICON_FILE_NAME: str

    MSI_PACKAGE_EXES: Sequence[str]

    MSI_CONFIG_DIR: Path

    def fetch(
        self,
        name: str,
        url: str,
        sha256: str,
        stage_dir: Path,
        *,
        download: Downloader,
    ) -> Path: ...

    def host_arch(self) -> str: ...

    def chisel_spec(self, target: Any) -> tuple[str, str, str]: ...

    def install_chisel(
        self,
        target: Any,
        stage_dir: Path,
        out_dir: Path,
        *,
        download: Downloader,
    ) -> Path: ...

    def syso_machine(self, data: bytes) -> int: ...

    def generate_windows_syso(
        self,
        goarch: str,
        dist_dir: Path,
        *,
        runner: CommandRunner = ...,
    ) -> Path: ...

    def go_build_command(
        self,
        go_bin: Path,
        target: Any,
        package: str,
        output: Path,
        version: str,
        *,
        windowsgui: bool,
        commit: str = ...,
        build_stamp: str = ...,
    ) -> list[str]: ...

    def compile_all(
        self,
        version: str,
        *,
        commit: str = ...,
        build_stamp: str | None = ...,
        stage_dir: Path = ...,
        dist_dir: Path = ...,
        go_src_dir: Path = ...,
        runner: CommandRunner = ...,
        download: Downloader = ...,
    ) -> None: ...

    DEB_BASE_EXPECTED_FILES: Mapping[str, str]
    DEB_UI_EXPECTED_FILES: Mapping[str, str]
    TARBALL_TOP_DIR: str
    TARBALL_EXECUTABLE_NAMES: Sequence[str]
    TARBALL_README_NAMES: Sequence[str]
    TARBALL_README_SOURCES: dict[str, Path]

    def deb_output_name(self, package_name: str, version: str, arch: str) -> str: ...

    def deb_data_members(self, deb: Path) -> dict[str, str]: ...

    def deb_control_field(self, deb: Path, field: str) -> str: ...

    def deb_verify_contents(
        self,
        deb: Path,
        package_name: str,
        version: str,
        arch: str,
    ) -> None: ...

    def extract_deb_data(self, deb: Path, root: Path) -> None: ...

    def deb_verify_systemd_unit(self, deb: Path, *, runner: CommandRunner = ...) -> None: ...

    def package_deb(
        self,
        config_name: str,
        package_name: str,
        version: str,
        arch: str,
        nfpm_bin: Path,
        dist_dir: Path,
        *,
        runner: CommandRunner = ...,
    ) -> Path: ...

    def package_all_debs(
        self,
        version: str,
        *,
        dist_dir: Path = ...,
        runner: CommandRunner = ...,
    ) -> list[Path]: ...

    def targz_output_name(self, version: str, arch: str) -> str: ...

    def package_linux_targz(
        self,
        version: str,
        arch: str,
        dist_dir: Path = ...,
        output_dir: Path = ...,
    ) -> Path: ...

    def package_all_targzs(
        self,
        version: str,
        *,
        dist_dir: Path = ...,
        output_dir: Path = ...,
    ) -> list[Path]: ...

    def msi_render_config(
        self,
        arch: str,
        *,
        template: Path = ...,
        render_dir: Path = ...,
    ) -> Path: ...

    def msi_package(
        self,
        target: Any,
        version: str,
        *,
        dist_dir: Path = ...,
        output_dir: Path = ...,
        render_dir: Path = ...,
        runner: CommandRunner = ...,
    ) -> Path: ...

    PLATFORMS: Sequence[str]
    MAVEN_CONFIG_PATH: Path
    CHECKSUMS_FILE_NAME: str

    def read_maven_version(self, path: Path) -> str: ...

    def compile_platforms(
        self,
        platforms: Sequence[str],
        version: str,
        *,
        stage_dir: Path = ...,
        dist_dir: Path = ...,
        go_src_dir: Path = ...,
        runner: CommandRunner = ...,
        download: Downloader = ...,
    ) -> None: ...

    def platform_input_files(
        self,
        platform: str,
        *,
        tunnel_root: Path = ...,
        repo_root: Path = ...,
    ) -> list[Path]: ...

    def compute_platform_fingerprint(
        self,
        platform: str,
        version: str,
        *,
        commit: str = ...,
        supply_mode: str = ...,
        tunnel_root: Path = ...,
        repo_root: Path = ...,
    ) -> str: ...

    def fingerprint_file_path(self, platform: str, dist_dir: Path) -> Path: ...

    def platform_artifact_names(self, platform: str, version: str) -> list[str]: ...

    def msi_output_name(self, version: str, arch: str) -> str: ...

    def msi_verify_package(
        self,
        msi_path: Path,
        *,
        version: str,
        arch: str,
        license_path: Path,
        scripts_dir: Path = ...,
    ) -> None: ...

    def msi_license_summary(self, license_text: str) -> str: ...

    def all_artifact_names(self, version: str) -> list[str]: ...

    def platform_artifacts_present(
        self, platform: str, version: str, dist_dir: Path
    ) -> bool: ...

    def assert_built_cli_version(
        self, version: str, *, capture: OutputCapture = ...
    ) -> None: ...

    def assert_app_plist_versions(self, version: str) -> None: ...

    def package_platform(
        self,
        platform: str,
        version: str,
        *,
        runner: CommandRunner = ...,
        output_dir: Path = ...,
    ) -> None: ...

    def build_selected_platforms(
        self,
        selected: Sequence[str],
        version: str,
        *,
        commit: str = ...,
        runner: CommandRunner = ...,
        download: Downloader = ...,
        dist_dir: Path = ...,
    ) -> list[str]: ...

    def write_checksums(
        self, artifact_names: Sequence[str], output_dir: Path
    ) -> Path: ...

    def assert_release_files_complete(
        self,
        selected: Sequence[str],
        version: str,
        output_dir: Path,
        *,
        include_checksums: bool,
    ) -> None: ...

    def finalize_outputs(
        self, selected: Sequence[str], version: str, *, output_dir: Path = ...
    ) -> None: ...

    def make_arg_parser(self) -> argparse.ArgumentParser: ...

    def selected_platforms(self, args: argparse.Namespace) -> list[str]: ...

    def assert_prerequisites(
        self,
        platforms: Sequence[str],
        *,
        compile_only: bool,
        version_info: PythonVersionInfo = ...,
        path: str | None = ...,
    ) -> None: ...

    def main(self, argv: Sequence[str] | None = None) -> None: ...

    def pinned_go_version(self) -> str: ...

    def committed_icon_paths(self) -> tuple[Path, ...]: ...

    def verify_committed_icons(self) -> None: ...

    def _ensure_go_toolchain(self, stage_dir: Path, *, download: Downloader) -> Path: ...

    def _ensure_nfpm(self, stage_dir: Path, *, download: Downloader) -> Path: ...

    def _ensure_zapp(self, stage_dir: Path, *, download: Downloader) -> Path: ...

    def _ensure_rsrc(self, stage_dir: Path, *, download: Downloader) -> Path: ...

def load_module() -> ModuleType:

    spec: ModuleSpec | None = importlib.util.spec_from_file_location(
        "tunnel_client_build_packages_under_test", BUILD_PACKAGES_PATH
    )
    assert spec is not None and spec.loader is not None
    module: ModuleType = importlib.util.module_from_spec(spec)
    sys.modules[spec.name] = module
    spec.loader.exec_module(module)
    return module

class FakeDownloader:

    def __init__(self, content: bytes, error: OSError | None = None) -> None:
        self.content: bytes = content
        self.error: OSError | None = error
        self.calls: list[tuple[str, Path]] = []

    def __call__(self, url: str, destination: Path) -> None:

        self.calls.append((url, destination))
        if self.error is not None:
            raise self.error
        destination.write_bytes(self.content)

def sha256(content: bytes) -> str:

    return hashlib.sha256(content).hexdigest()

def test_cache_hit_does_not_download(tmp_path: Path) -> None:

    build: BuildPackages = cast(BuildPackages, load_module())
    stage: Path = tmp_path / "stage"
    stage.mkdir()
    cached: Path = stage / "tool-1.0.tar.gz"
    cached.write_bytes(b"cached")
    downloader: FakeDownloader = FakeDownloader(b"replacement")

    result: Path = build.fetch(
        "tool-1.0.tar.gz", "https://example.test/tool", sha256(b"cached"), stage, download=downloader
    )

    assert result == cached
    assert cached.read_bytes() == b"cached"
    assert downloader.calls == []

def test_bad_cache_is_deleted_and_downloaded_again(tmp_path: Path) -> None:

    build: BuildPackages = cast(BuildPackages, load_module())
    stage: Path = tmp_path / "stage"
    stage.mkdir()
    cached: Path = stage / "tool-1.0.tar.gz"
    cached.write_bytes(b"bad cache")
    downloader: FakeDownloader = FakeDownloader(b"good")
    calls: list[tuple[str, Path]] = []

    def download(url: str, destination: Path) -> None:

        assert not cached.exists()
        calls.append((url, destination))
        downloader(url, destination)

    result: Path = build.fetch(
        "tool-1.0.tar.gz", "https://example.test/tool", sha256(b"good"), stage, download=download
    )

    assert result == cached
    assert cached.read_bytes() == b"good"
    assert len(calls) == 1
    assert len(downloader.calls) == 1

def test_cache_miss_downloads(tmp_path: Path) -> None:

    build: BuildPackages = cast(BuildPackages, load_module())
    stage: Path = tmp_path / "stage"
    downloader: FakeDownloader = FakeDownloader(b"good")

    result: Path = build.fetch(
        "tool-1.0.tar.gz", "https://example.test/tool", sha256(b"good"), stage, download=downloader
    )

    assert result == stage / "tool-1.0.tar.gz"
    assert result.read_bytes() == b"good"
    assert len(downloader.calls) == 1

def test_bad_download_reports_context_and_cleans_temporary_file(tmp_path: Path) -> None:

    build: BuildPackages = cast(BuildPackages, load_module())
    stage: Path = tmp_path / "stage"
    downloader: FakeDownloader = FakeDownloader(b"bad")
    expected: str = sha256(b"good")

    with pytest.raises(RuntimeError) as error:
        build.fetch(
            "tool-1.0.tar.gz", "https://example.test/tool", expected, stage, download=downloader
        )

    message: str = str(error.value)
    assert "tool-1.0.tar.gz" in message
    assert "https://example.test/tool" in message
    assert expected in message
    assert sha256(b"bad") in message
    assert list(stage.iterdir()) == []

def test_download_failure_reports_expected_hash_and_cleans_partial_write(tmp_path: Path) -> None:

    build: BuildPackages = cast(BuildPackages, load_module())
    stage: Path = tmp_path / "stage"
    expected: str = sha256(b"good")

    def partial_download(url: str, destination: Path) -> None:

        destination.write_bytes(b"partial")
        raise OSError("connection reset")

    with pytest.raises(RuntimeError) as error:
        build.fetch(
            "tool-1.0.tar.gz",
            "https://example.test/tool",
            expected,
            stage,
            download=partial_download,
        )

    message: str = str(error.value)
    assert "tool-1.0.tar.gz" in message
    assert "https://example.test/tool" in message
    assert expected in message
    assert "connection reset" in message
    assert list(stage.iterdir()) == []

@pytest.mark.parametrize("name", ["../outside.bin", "sub/tool.bin", "sub\\tool.bin", "", ".", ".."])
def test_fetch_rejects_names_outside_stage(tmp_path: Path, name: str) -> None:

    build: BuildPackages = cast(BuildPackages, load_module())
    stage: Path = tmp_path / "stage"
    stage.mkdir()
    outside: Path = tmp_path / "outside.bin"
    outside.write_bytes(b"outside")
    downloader: FakeDownloader = FakeDownloader(b"good")

    with pytest.raises(ValueError, match="name"):
        build.fetch(name, "https://example.test/tool", sha256(b"good"), stage, download=downloader)

    assert outside.read_bytes() == b"outside"
    assert downloader.calls == []

def test_fetch_rejects_absolute_name(tmp_path: Path) -> None:

    build: BuildPackages = cast(BuildPackages, load_module())
    stage: Path = tmp_path / "stage"
    outside: Path = tmp_path / "outside.bin"
    outside.write_bytes(b"outside")
    downloader: FakeDownloader = FakeDownloader(b"good")

    with pytest.raises(ValueError, match="name"):
        build.fetch(str(outside), "https://example.test/tool", sha256(b"good"), stage, download=downloader)

    assert outside.read_bytes() == b"outside"
    assert downloader.calls == []

CHISEL_FAKE_BYTES: bytes = b"fake-chisel-binary"

RSRC_FAKE_BYTES: bytes = b"fake-rsrc-binary"

VERSION_UNDER_TEST: str = "9.9.9"

FAKE_SYSO_MACHINES: dict[str, int] = {"amd64": 0x8664, "arm64": 0xAA64}

class FakeRunner:

    def __init__(self, syso_machine_override: int | None = None) -> None:
        self.calls: list[tuple[list[str], Path, dict[str, str]]] = []
        self.syso_machine_override: int | None = syso_machine_override

    def __call__(self, argv: Sequence[str], cwd: Path, env: Mapping[str, str]) -> None:

        argv_list: list[str] = [str(item) for item in argv]
        self.calls.append((argv_list, cwd, dict(env)))
        if "-arch" in argv_list and "-ico" in argv_list:
            self._fake_rsrc(argv_list)
        elif len(argv_list) > 1 and argv_list[1] == "build":
            self._check_syso_during_build(argv_list, cwd, env)

    def _fake_rsrc(self, argv: list[str]) -> None:

        if "-o" not in argv:
            return
        goarch: str = argv[argv.index("-arch") + 1]
        machine: int = (
            self.syso_machine_override
            if self.syso_machine_override is not None
            else FAKE_SYSO_MACHINES[goarch]
        )
        output: Path = Path(argv[argv.index("-o") + 1])
        output.parent.mkdir(parents=True, exist_ok=True)
        output.write_bytes(struct.pack("<H", machine) + b"\x00\x00")

    def _check_syso_during_build(self, argv: list[str], cwd: Path, env: Mapping[str, str]) -> None:

        package: str = argv[-1]
        package_dir: Path = cwd / package.removeprefix("./")
        syso_files: list[Path] = sorted(package_dir.glob("*.syso"))
        if env["GOOS"] == "windows":
            assert syso_files, f"Windows 目标编译时包目录里没有 .syso：{package_dir}"
        else:
            assert syso_files == [], f"非 Windows 目标编译时包目录里混进了 .syso：{package_dir}"

    def go_builds(self) -> list[tuple[list[str], Path, dict[str, str]]]:

        return [call for call in self.calls if len(call[0]) > 1 and call[0][1] == "build"]

    def rsrc_calls(self) -> list[tuple[list[str], Path, dict[str, str]]]:

        return [call for call in self.calls if "-arch" in call[0] and "-ico" in call[0]]

class UrlFakeDownloader:

    def __init__(self, routes: Sequence[tuple[str, bytes]]) -> None:
        self.routes: list[tuple[str, bytes]] = list(routes)
        self.calls: list[str] = []

    def __call__(self, url: str, destination: Path) -> None:

        self.calls.append(url)
        for prefix, content in self.routes:
            if url.startswith(prefix):
                destination.write_bytes(content)
                return
        raise AssertionError(f"测试没有为 {url} 准备内容")

def stage_envtools_tool(repo_root: Path, relative: Path, payload: bytes) -> Path:

    tool: Path = repo_root / relative
    tool.parent.mkdir(parents=True, exist_ok=True)
    tool.write_bytes(payload)
    tool.chmod(0o755)
    return tool

@pytest.fixture
def envtools_stub() -> Iterator[ModuleType]:

    stub: ModuleType = ModuleType("envtools")
    original: ModuleType | None = sys.modules.get("envtools")
    sys.modules["envtools"] = stub
    try:
        yield stub
    finally:
        if original is None:
            del sys.modules["envtools"]
        else:
            sys.modules["envtools"] = original

def make_full_compile_env(
    tmp_path: Path, monkeypatch: pytest.MonkeyPatch, stub: ModuleType
) -> tuple[Path, Path]:

    go_root: Path = tmp_path / "tools" / "go" / "1.27.3" / "go"
    (go_root / "bin").mkdir(parents=True, exist_ok=True)
    (go_root / "bin" / "go").write_bytes(b"fake-go-binary")
    (go_root / "bin" / "go").chmod(0o755)

    rsrc: Path = stage_envtools_tool(
        tmp_path,
        Path("tools") / "rsrc" / "0.10.2" / "rsrc",
        RSRC_FAKE_BYTES,
    )
    setattr(stub, "go_root", lambda: go_root)
    setattr(stub, "rsrc_bin", lambda: rsrc)
    return go_root, rsrc

def full_compile_setup(
    tmp_path: Path, monkeypatch: pytest.MonkeyPatch, envtools_stub: ModuleType
) -> tuple[BuildPackages, Path, Path, Path, UrlFakeDownloader, FakeRunner]:

    build: BuildPackages = cast(BuildPackages, load_module())
    stage: Path = tmp_path / "stage"
    dist: Path = tmp_path / "dist"
    go_src: Path = tmp_path / "go-src"
    downloader = UrlFakeDownloader(
        [("https://github.com/billgone/chisel/", CHISEL_FAKE_BYTES)]
    )

    monkeypatch.setattr(
        build, "CHISEL_FORK_SHA256",
        {key: sha256(CHISEL_FAKE_BYTES) for key in build.CHISEL_FORK_SHA256},
    )
    make_full_compile_env(tmp_path, monkeypatch, envtools_stub)

    tray_assets: Path = tmp_path / "committed-tray-assets"
    icon_dist: Path = tmp_path / "committed-icon-dist"
    monkeypatch.setattr(build, "TRAY_ASSETS_DIR", tray_assets)
    monkeypatch.setattr(build, "ICON_DIST_DIR", icon_dist)
    committed_path: Path
    for committed_path in build.committed_icon_paths():
        committed_path.parent.mkdir(parents=True, exist_ok=True)
        committed_path.write_bytes(b"fake-committed-icon")
    return build, stage, dist, go_src, downloader, FakeRunner()

def test_compile_all_builds_cli_and_tray_for_six_targets(
    tmp_path: Path, monkeypatch: pytest.MonkeyPatch, envtools_stub: ModuleType
) -> None:

    build, stage, dist, go_src, downloader, runner = full_compile_setup(tmp_path, monkeypatch, envtools_stub)

    build.compile_all(
        VERSION_UNDER_TEST,
        stage_dir=stage,
        dist_dir=dist,
        go_src_dir=go_src,
        runner=runner,
        download=downloader,
    )

    expected_suffix = {"windows": ".exe"}
    for call in runner.go_builds():
        argv, _cwd, env = call
        package: str = argv[-1]
        assert package in {"./cmd/kailash-tunnel-client", "./cmd/kailash-tunnel-client-ui"}
        goos: str = env["GOOS"]
        goarch: str = env["GOARCH"]
        suffix: str = expected_suffix.get(goos, "")
        assert (goos, goarch) in {
            ("linux", "amd64"),
            ("linux", "arm64"),
            ("darwin", "amd64"),
            ("darwin", "arm64"),
            ("windows", "amd64"),
            ("windows", "arm64"),
        }
        output: str = argv[argv.index("-o") + 1]
        if package.endswith("-ui"):
            expected_name: str = f"kailash-tunnel-client-ui{suffix}"
        elif output.endswith("clientw.exe"):

            expected_name = "kailash-tunnel-clientw.exe"
        else:
            expected_name = f"kailash-tunnel-client{suffix}"
        assert output == str(dist / f"{goos}-{goarch}" / expected_name)

def test_compile_all_builds_clientw_only_for_windows(
    tmp_path: Path, monkeypatch: pytest.MonkeyPatch, envtools_stub: ModuleType
) -> None:

    build, stage, dist, go_src, downloader, runner = full_compile_setup(tmp_path, monkeypatch, envtools_stub)

    build.compile_all(
        VERSION_UNDER_TEST,
        stage_dir=stage,
        dist_dir=dist,
        go_src_dir=go_src,
        runner=runner,
        download=downloader,
    )

    clientw_outputs: set[str] = {
        argv[argv.index("-o") + 1] for argv, _cwd, _env in runner.go_builds()
        if argv[-1] == "./cmd/kailash-tunnel-client"
        and argv[argv.index("-o") + 1].endswith("kailash-tunnel-clientw.exe")
    }
    assert clientw_outputs == {
        str(dist / "windows-amd64" / "kailash-tunnel-clientw.exe"),
        str(dist / "windows-arm64" / "kailash-tunnel-clientw.exe"),
    }

def test_windowsgui_flag_only_on_clientw_and_windows_tray(
    tmp_path: Path, monkeypatch: pytest.MonkeyPatch, envtools_stub: ModuleType
) -> None:

    build, stage, dist, go_src, downloader, runner = full_compile_setup(tmp_path, monkeypatch, envtools_stub)

    build.compile_all(
        VERSION_UNDER_TEST,
        stage_dir=stage,
        dist_dir=dist,
        go_src_dir=go_src,
        runner=runner,
        download=downloader,
    )

    for argv, _cwd, env in runner.go_builds():
        ldflags: str = argv[argv.index("-ldflags") + 1]
        output2: str = argv[argv.index("-o") + 1]
        is_windows: bool = env["GOOS"] == "windows"
        if output2.endswith("clientw.exe") or (is_windows and output2.endswith("-ui.exe")):
            assert "-H windowsgui" in ldflags
        else:
            assert "-H windowsgui" not in ldflags
        if ldflags.startswith("-H windowsgui"):
            assert output2.endswith(".exe")

def test_cgo_disabled_and_ldflags_version_for_every_go_build(
    tmp_path: Path, monkeypatch: pytest.MonkeyPatch, envtools_stub: ModuleType
) -> None:

    build, stage, dist, go_src, downloader, runner = full_compile_setup(tmp_path, monkeypatch, envtools_stub)

    build.compile_all(
        VERSION_UNDER_TEST,
        stage_dir=stage,
        dist_dir=dist,
        go_src_dir=go_src,
        runner=runner,
        download=downloader,
    )

    go_builds: list[tuple[list[str], Path, dict[str, str]]] = runner.go_builds()
    assert len(go_builds) == 14
    stamps: set[str] = set()
    for argv, _cwd, env in go_builds:
        assert env["CGO_ENABLED"] == "0"
        ldflags: str = argv[argv.index("-ldflags") + 1]
        assert f"-X main.version={VERSION_UNDER_TEST}" in ldflags

        assert "-X main.commit=" in ldflags
        stamp_match = re.search(r"-X main\.buildStamp=(\d{4}-\d{2}-\d{2}T\d{2}:\d{2}:\d{2}Z)", ldflags)
        assert stamp_match is not None, f"ldflags 缺 RFC3339 形态的 buildStamp：{ldflags}"
        stamps.add(stamp_match.group(1))
    assert len(stamps) == 1, f"一次构建应共用一枚时间戳，实际 {len(stamps)} 枚：{sorted(stamps)}"

def test_icons_verified_once_before_first_go_build(
    tmp_path: Path, monkeypatch: pytest.MonkeyPatch, envtools_stub: ModuleType
) -> None:

    build, stage, dist, go_src, downloader, runner = full_compile_setup(tmp_path, monkeypatch, envtools_stub)
    order: list[str] = []

    def record_verify() -> None:

        assert runner.go_builds() == []
        order.append("verify-icons")

    monkeypatch.setattr(build, "verify_committed_icons", record_verify)

    build.compile_all(
        VERSION_UNDER_TEST,
        stage_dir=stage,
        dist_dir=dist,
        go_src_dir=go_src,
        runner=runner,
        download=downloader,
    )

    assert order == ["verify-icons"]
    assert len(runner.go_builds()) == 14

def test_chisel_spec_urls_and_sha_values_for_six_targets() -> None:

    build: BuildPackages = cast(BuildPackages, load_module())

    for target in build.TARGETS:
        cache_name, url, sha_value = build.chisel_spec(target)
        assert sha_value == build.CHISEL_FORK_SHA256[f"{target.goos}-{target.goarch}"]
        suffix: str = ".exe" if target.goos == "windows" else ""
        assert url == (
            f"https://github.com/billgone/chisel/releases/download/v{build.CHISEL_FORK_VERSION}/"
            f"chisel_{target.goos}_{target.goarch}{suffix}"
        )
        assert cache_name == f"chisel-{build.CHISEL_FORK_VERSION}-{target.goos}-{target.goarch}"

def envtools_string_constant(name: str) -> str:

    tree: ast.Module = ast.parse(
        (REPO_ROOT_FOR_TESTS / "envtools.py").read_text(encoding="utf-8")
    )
    node: ast.stmt
    for node in tree.body:
        if isinstance(node, ast.AnnAssign) and isinstance(node.target, ast.Name):
            if node.target.id != name:
                continue
            if isinstance(node.value, ast.Constant) and isinstance(node.value.value, str):
                return node.value.value
            raise AssertionError(f"envtools.py 的 {name} 不是字符串常量赋值")
        if isinstance(node, ast.Assign):
            target: ast.expr
            for target in node.targets:
                if isinstance(target, ast.Name) and target.id == name:
                    if isinstance(node.value, ast.Constant) and isinstance(node.value.value, str):
                        return node.value.value
                    raise AssertionError(f"envtools.py 的 {name} 不是字符串常量赋值")
    raise AssertionError(f"envtools.py 里没有顶层常量 {name}")

def test_tool_pins_match_envtools_single_source() -> None:

    build: BuildPackages = cast(BuildPackages, load_module())

    assert build.CHISEL_FORK_VERSION == envtools_string_constant("CHISEL_FORK_VERSION")
    assert build.CHISEL_FORK_SHA256["linux-amd64"] == envtools_string_constant("CHISEL_FORK_AMD64_SHA256")
    assert build.CHISEL_FORK_SHA256["linux-arm64"] == envtools_string_constant("CHISEL_FORK_ARM64_SHA256")

    assert build.GO_LINUX_SHA256["amd64"] == envtools_string_constant("GO_LINUX_AMD64_SHA256")
    assert build.GO_LINUX_SHA256["arm64"] == envtools_string_constant("GO_LINUX_ARM64_SHA256")
    assert build.NFPM_VERSION == envtools_string_constant("NFPM_VERSION")
    assert build.NFPM_LINUX_AMD64_SHA256 == envtools_string_constant("NFPM_LINUX_AMD64_SHA256")
    assert build.NFPM_LINUX_ARM64_SHA256 == envtools_string_constant("NFPM_LINUX_ARM64_SHA256")
    assert build.ZAPP_VERSION == envtools_string_constant("ZAPP_VERSION")
    assert build.ZAPP_LINUX_AMD64_SHA256 == envtools_string_constant("ZAPP_LINUX_AMD64_SHA256")
    assert build.ZAPP_LINUX_ARM64_SHA256 == envtools_string_constant("ZAPP_LINUX_ARM64_SHA256")
    assert build.RSRC_VERSION == envtools_string_constant("RSRC_VERSION")
    assert build.RSRC_LINUX_AMD64_SHA256 == envtools_string_constant("RSRC_LINUX_AMD64_SHA256")
    assert build.RSRC_LINUX_ARM64_SHA256 == envtools_string_constant("RSRC_LINUX_ARM64_SHA256")

def test_chisel_downloaded_verified_and_placed_with_exec_bit(
    tmp_path: Path, monkeypatch: pytest.MonkeyPatch
) -> None:

    build: BuildPackages = cast(BuildPackages, load_module())
    stage: Path = tmp_path / "stage"
    out_dir: Path = tmp_path / "out"
    target = next(t for t in build.TARGETS if (t.goos, t.goarch) == ("linux", "amd64"))
    monkeypatch.setattr(
        build, "CHISEL_FORK_SHA256",
        dict(build.CHISEL_FORK_SHA256, **{"linux-amd64": sha256(CHISEL_FAKE_BYTES)}),
    )
    downloader = UrlFakeDownloader(
        [("https://github.com/billgone/chisel/", CHISEL_FAKE_BYTES)]
    )

    result: Path = build.install_chisel(
        target, stage, out_dir, download=downloader
    )

    assert result == out_dir / "chisel"
    assert result.read_bytes() == CHISEL_FAKE_BYTES
    assert result.stat().st_mode & 0o111
    assert len(downloader.calls) == 1
    assert downloader.calls[0].endswith("/chisel_linux_amd64")

@pytest.mark.parametrize(
    ("goos", "goarch"),
    [("linux", "amd64"), ("windows", "arm64")],
)
def test_chisel_sha_mismatch_raises(goos: str, goarch: str, tmp_path: Path) -> None:

    build: BuildPackages = cast(BuildPackages, load_module())
    stage: Path = tmp_path / "stage"
    out_dir: Path = tmp_path / "out"
    target = next(t for t in build.TARGETS if (t.goos, t.goarch) == (goos, goarch))
    downloader = UrlFakeDownloader(
        [("https://github.com/billgone/chisel/", b"tampered")]
    )

    with pytest.raises(RuntimeError, match="chisel-"):
        build.install_chisel(target, stage, out_dir, download=downloader)

    assert not out_dir.exists()

def make_tool_tarball(*members: str) -> bytes:

    buffer: io.BytesIO = io.BytesIO()
    with tarfile.open(fileobj=buffer, mode="w:gz") as tar:
        name: str
        for name in members:
            info: tarfile.TarInfo = tarfile.TarInfo(name)
            info.size = 8
            info.mode = 0o755
            tar.addfile(info, io.BytesIO(b"payload\n"))
    return buffer.getvalue()

def test_ensure_go_toolchain_downloads_extracts_and_reuses(
    tmp_path: Path, monkeypatch: pytest.MonkeyPatch
) -> None:

    build: BuildPackages = cast(BuildPackages, load_module())
    stage: Path = tmp_path / "stage"
    tarball: bytes = make_tool_tarball("go/VERSION", "go/bin/go")
    arch: str = build.host_arch()
    monkeypatch.setattr(build, "GO_LINUX_SHA256", {arch: sha256(tarball)})
    downloader = UrlFakeDownloader([("https://go.dev/dl/", tarball)])

    go_bin: Path = build._ensure_go_toolchain(stage, download=downloader)
    version: str = build.pinned_go_version()

    assert go_bin == stage / f"go-toolchain-go{version}" / "go" / "bin" / "go"
    assert go_bin.read_bytes() == b"payload\n"
    assert downloader.calls == [f"https://go.dev/dl/go{version}.linux-{arch}.tar.gz"]

    go_bin_again: Path = build._ensure_go_toolchain(stage, download=downloader)
    assert go_bin_again == go_bin
    assert len(downloader.calls) == 1

def test_ensure_go_toolchain_reuses_tarball_after_extraction_dir_removed(
    tmp_path: Path, monkeypatch: pytest.MonkeyPatch
) -> None:

    build: BuildPackages = cast(BuildPackages, load_module())
    stage: Path = tmp_path / "stage"
    tarball: bytes = make_tool_tarball("go/VERSION", "go/bin/go")
    monkeypatch.setattr(build, "GO_LINUX_SHA256", {build.host_arch(): sha256(tarball)})
    downloader = UrlFakeDownloader([("https://go.dev/dl/", tarball)])
    build._ensure_go_toolchain(stage, download=downloader)

    version: str = build.pinned_go_version()
    shutil.rmtree(stage / f"go-toolchain-go{version}")
    go_bin: Path = build._ensure_go_toolchain(stage, download=downloader)

    assert go_bin.is_file()
    assert len(downloader.calls) == 1

def test_ensure_go_toolchain_rejects_symlink_member(
    tmp_path: Path, monkeypatch: pytest.MonkeyPatch
) -> None:

    build: BuildPackages = cast(BuildPackages, load_module())
    stage: Path = tmp_path / "stage"
    buffer: io.BytesIO = io.BytesIO()
    with tarfile.open(fileobj=buffer, mode="w:gz") as tar:
        info: tarfile.TarInfo = tarfile.TarInfo("go/bin/go")
        info.type = tarfile.SYMTYPE
        info.linkname = "/etc/passwd"
        tar.addfile(info)
    monkeypatch.setattr(build, "GO_LINUX_SHA256", {build.host_arch(): sha256(buffer.getvalue())})
    downloader = UrlFakeDownloader([("https://go.dev/dl/", buffer.getvalue())])

    version: str = build.pinned_go_version()
    with pytest.raises(RuntimeError, match="符号链接"):
        build._ensure_go_toolchain(stage, download=downloader)

    assert not (stage / f"go-toolchain-go{version}").exists()

def test_ensure_go_toolchain_missing_go_binary_raises(
    tmp_path: Path, monkeypatch: pytest.MonkeyPatch
) -> None:

    build: BuildPackages = cast(BuildPackages, load_module())
    stage: Path = tmp_path / "stage"
    tarball: bytes = make_tool_tarball("go/VERSION")
    monkeypatch.setattr(build, "GO_LINUX_SHA256", {build.host_arch(): sha256(tarball)})
    downloader = UrlFakeDownloader([("https://go.dev/dl/", tarball)])

    version: str = build.pinned_go_version()
    with pytest.raises(RuntimeError, match="go 二进制"):
        build._ensure_go_toolchain(stage, download=downloader)

    assert not (stage / f"go-toolchain-go{version}").exists()

def test_ensure_nfpm_downloads_extracts_and_reuses(
    tmp_path: Path, monkeypatch: pytest.MonkeyPatch
) -> None:

    build: BuildPackages = cast(BuildPackages, load_module())
    stage: Path = tmp_path / "stage"
    tarball: bytes = make_tool_tarball("nfpm", "README.md")
    arch: str = build.host_arch()

    monkeypatch.setattr(
        build,
        "NFPM_LINUX_AMD64_SHA256" if arch == "amd64" else "NFPM_LINUX_ARM64_SHA256",
        sha256(tarball),
    )
    downloader = UrlFakeDownloader([("https://github.com/goreleaser/nfpm/", tarball)])

    nfpm_bin: Path = build._ensure_nfpm(stage, download=downloader)

    assert nfpm_bin == stage / f"nfpm-{build.NFPM_VERSION}-linux-{arch}" / "nfpm"
    assert nfpm_bin.read_bytes() == b"payload\n"
    assert nfpm_bin.stat().st_mode & 0o111
    asset_arch: str = "x86_64" if arch == "amd64" else "arm64"
    assert downloader.calls == [
        f"https://github.com/goreleaser/nfpm/releases/download/v{build.NFPM_VERSION}/"
        f"nfpm_{build.NFPM_VERSION}_Linux_{asset_arch}.tar.gz"
    ]

    nfpm_bin_again: Path = build._ensure_nfpm(stage, download=downloader)
    assert nfpm_bin_again == nfpm_bin
    assert len(downloader.calls) == 1

def test_ensure_nfpm_missing_binary_raises_and_cleans_up(
    tmp_path: Path, monkeypatch: pytest.MonkeyPatch
) -> None:

    build: BuildPackages = cast(BuildPackages, load_module())
    stage: Path = tmp_path / "stage"
    tarball: bytes = make_tool_tarball("LICENSE.md")
    arch: str = build.host_arch()
    monkeypatch.setattr(
        build,
        "NFPM_LINUX_AMD64_SHA256" if arch == "amd64" else "NFPM_LINUX_ARM64_SHA256",
        sha256(tarball),
    )
    downloader = UrlFakeDownloader([("https://github.com/goreleaser/nfpm/", tarball)])

    with pytest.raises(RuntimeError, match="nfpm"):
        build._ensure_nfpm(stage, download=downloader)

    assert [path for path in stage.glob(f"nfpm-{build.NFPM_VERSION}-linux-*") if path.is_dir()] == []

def test_ensure_zapp_downloads_verifies_and_extracts(
    tmp_path: Path, monkeypatch: pytest.MonkeyPatch
) -> None:

    build: BuildPackages = cast(BuildPackages, load_module())
    stage: Path = tmp_path / "stage"
    tarball: bytes = make_tool_tarball("zapp", "LICENSE")
    arch: str = build.host_arch()
    monkeypatch.setattr(
        build,
        "ZAPP_LINUX_AMD64_SHA256" if arch == "amd64" else "ZAPP_LINUX_ARM64_SHA256",
        sha256(tarball),
    )
    downloader = UrlFakeDownloader([("https://github.com/ironpark/zapp/", tarball)])

    zapp_bin: Path = build._ensure_zapp(stage, download=downloader)

    asset_arch: str = "x86_64" if arch == "amd64" else "arm64"
    expected_url: str = (
        f"https://github.com/ironpark/zapp/releases/download/v{build.ZAPP_VERSION}/"
        f"zapp_Linux_{asset_arch}.tar.gz"
    )
    assert downloader.calls == [expected_url]
    assert zapp_bin == stage / f"zapp-toolchain-{build.ZAPP_VERSION}" / "zapp"
    assert zapp_bin.read_bytes() == b"payload\n"
    assert zapp_bin.stat().st_mode & 0o111

    again: Path = build._ensure_zapp(stage, download=downloader)
    assert again == zapp_bin
    assert downloader.calls == [expected_url]

def test_ensure_rsrc_downloads_and_sets_exec_bit(
    tmp_path: Path, monkeypatch: pytest.MonkeyPatch
) -> None:

    build: BuildPackages = cast(BuildPackages, load_module())
    stage: Path = tmp_path / "stage"
    arch: str = build.host_arch()
    monkeypatch.setattr(
        build,
        "RSRC_LINUX_AMD64_SHA256" if arch == "amd64" else "RSRC_LINUX_ARM64_SHA256",
        sha256(RSRC_FAKE_BYTES),
    )
    downloader = UrlFakeDownloader([("https://github.com/akavel/rsrc/", RSRC_FAKE_BYTES)])

    binary: Path = build._ensure_rsrc(stage, download=downloader)

    assert binary == stage / f"rsrc-{build.RSRC_VERSION}-linux-{arch}"
    assert binary.read_bytes() == RSRC_FAKE_BYTES
    assert binary.stat().st_mode & 0o111
    assert downloader.calls == [
        f"https://github.com/akavel/rsrc/releases/download/v{build.RSRC_VERSION}/rsrc_linux_{arch}"
    ]

def test_pinned_go_version_reads_go_mod_directive() -> None:

    build: BuildPackages = cast(BuildPackages, load_module())
    go_mod: Path = REPO_ROOT_FOR_TESTS / "tunnel-client" / "go-src" / "go.mod"
    text: str = go_mod.read_text(encoding="utf-8")
    match: re.Match[str] | None = build.GO_MOD_DIRECTIVE_RE.search(text)

    assert match is not None, f"{go_mod} 里没有 go 指令行"
    assert build.pinned_go_version() == match.group(1)

@pytest.mark.parametrize("content", ["module github.com/x/y\n", "toolchain go1.27.3\n"])
def test_pinned_go_version_fails_fast_on_go_mod_without_directive(
    tmp_path: Path, monkeypatch: pytest.MonkeyPatch, content: str
) -> None:

    build: BuildPackages = cast(BuildPackages, load_module())
    go_src: Path = tmp_path / "go-src"
    go_src.mkdir()
    go_mod: Path = go_src / "go.mod"
    go_mod.write_text(content, encoding="utf-8")
    monkeypatch.setattr(build, "GO_SRC_DIR", go_src)

    with pytest.raises(RuntimeError) as error:
        build.pinned_go_version()

    message: str = str(error.value)
    assert str(go_mod) in message
    assert "go 指令行" in message

def test_pinned_go_version_missing_file_reports_path(
    tmp_path: Path, monkeypatch: pytest.MonkeyPatch
) -> None:

    build: BuildPackages = cast(BuildPackages, load_module())
    empty: Path = tmp_path / "empty-go-src"
    empty.mkdir()
    monkeypatch.setattr(build, "GO_SRC_DIR", empty)

    with pytest.raises(RuntimeError, match="go.mod 不存在"):
        build.pinned_go_version()

def test_tool_supply_rejects_unknown_mode() -> None:

    build: BuildPackages = cast(BuildPackages, load_module())
    supply_factory: Callable[..., Any] = getattr(build, "ToolSupply")

    with pytest.raises(ValueError, match="供给模式"):
        supply_factory("elsewhere")

def test_tool_supply_self_mode_never_touches_envtools(
    tmp_path: Path, monkeypatch: pytest.MonkeyPatch
) -> None:

    build: BuildPackages = cast(BuildPackages, load_module())
    stage: Path = tmp_path / "stage"
    tarball: bytes = make_tool_tarball("go/bin/go")
    monkeypatch.setattr(build, "GO_LINUX_SHA256", {build.host_arch(): sha256(tarball)})
    downloader = UrlFakeDownloader([("https://go.dev/dl/", tarball)])

    def poison(*args: object, **kwargs: object) -> Path:

        raise AssertionError("self 供给模式不应触碰 envtools 的 getter")

    stub: ModuleType = ModuleType("envtools")
    setattr(stub, "go_root", poison)
    setattr(stub, "nfpm_bin", poison)
    setattr(stub, "zapp_bin", poison)
    setattr(stub, "rsrc_bin", poison)
    monkeypatch.setitem(sys.modules, "envtools", stub)

    supply_factory: Callable[..., Any] = getattr(build, "ToolSupply")
    supply = supply_factory("self", stage_dir=stage, download=downloader)

    assert supply.go_bin().is_file()

def test_compile_uses_envtools_fixed_go_root(
    tmp_path: Path, monkeypatch: pytest.MonkeyPatch, envtools_stub: ModuleType
) -> None:

    build, stage, dist, go_src, downloader, runner = full_compile_setup(tmp_path, monkeypatch, envtools_stub)

    build.compile_platforms(
        ["linux"],
        VERSION_UNDER_TEST,
        stage_dir=stage,
        dist_dir=dist,
        go_src_dir=go_src,
        runner=runner,
        download=downloader,
    )

    go_builds: list[tuple[list[str], Path, dict[str, str]]] = runner.go_builds()
    assert go_builds
    expected_go_bin: Path = envtools_stub.go_root() / "bin" / "go"
    for argv, _cwd, _env in go_builds:
        assert argv[0] == str(expected_go_bin)

def test_syso_machine_reads_coff_machine_field() -> None:

    build: BuildPackages = cast(BuildPackages, load_module())

    assert build.syso_machine(struct.pack("<H", 0x8664) + b"\x00\x00") == 0x8664
    assert build.syso_machine(struct.pack("<H", 0xAA64) + b"\x00\x00") == 0xAA64

    with pytest.raises(ValueError, match="COFF"):
        build.syso_machine(b"\x64")

def test_windows_targets_run_rsrc_before_their_builds(
    tmp_path: Path, monkeypatch: pytest.MonkeyPatch, envtools_stub: ModuleType
) -> None:

    build, stage, dist, go_src, downloader, runner = full_compile_setup(tmp_path, monkeypatch, envtools_stub)

    build.compile_all(
        VERSION_UNDER_TEST,
        stage_dir=stage,
        dist_dir=dist,
        go_src_dir=go_src,
        runner=runner,
        download=downloader,
    )

    rsrc_invocations: list[tuple[list[str], Path, dict[str, str]]] = runner.rsrc_calls()
    assert len(rsrc_invocations) == 2
    arches: list[str] = [call[0][call[0].index("-arch") + 1] for call in rsrc_invocations]
    assert arches == ["amd64", "arm64"]
    icon_ico: Path = build.ICON_DIST_DIR / "kailash-tunnel-client.ico"
    call: tuple[list[str], Path, dict[str, str]]
    for call in rsrc_invocations:
        argv: list[str] = call[0]
        goarch: str = argv[argv.index("-arch") + 1]
        assert argv[argv.index("-ico") + 1] == str(icon_ico)
        assert argv[argv.index("-o") + 1] == str(dist / f"resources_windows_{goarch}.syso")

        first_build_index: int = next(
            index
            for index, candidate in enumerate(runner.calls)
            if len(candidate[0]) > 1 and candidate[0][1] == "build" and f"windows-{goarch}" in candidate[0][candidate[0].index("-o") + 1]
        )
        assert runner.calls.index(call) < first_build_index

def test_no_syso_residue_after_build(
    tmp_path: Path, monkeypatch: pytest.MonkeyPatch, envtools_stub: ModuleType
) -> None:

    build, stage, dist, go_src, downloader, runner = full_compile_setup(tmp_path, monkeypatch, envtools_stub)

    build.compile_all(
        VERSION_UNDER_TEST,
        stage_dir=stage,
        dist_dir=dist,
        go_src_dir=go_src,
        runner=runner,
        download=downloader,
    )

    assert list(go_src.glob("**/*.syso")) == []

def test_syso_machine_mismatch_errors_and_leaves_no_residue(
    tmp_path: Path, monkeypatch: pytest.MonkeyPatch, envtools_stub: ModuleType
) -> None:

    build, stage, dist, go_src, downloader, _ = full_compile_setup(tmp_path, monkeypatch, envtools_stub)
    runner = FakeRunner(syso_machine_override=0x014C)

    with pytest.raises(RuntimeError, match="machine"):
        build.compile_all(
            VERSION_UNDER_TEST,
            stage_dir=stage,
            dist_dir=dist,
            go_src_dir=go_src,
            runner=runner,
            download=downloader,
        )

    assert list(go_src.glob("**/*.syso")) == []

def test_missing_ico_fails_before_rsrc(
    tmp_path: Path, monkeypatch: pytest.MonkeyPatch, envtools_stub: ModuleType
) -> None:

    build, stage, dist, go_src, downloader, runner = full_compile_setup(tmp_path, monkeypatch, envtools_stub)
    (build.ICON_DIST_DIR / "kailash-tunnel-client.ico").unlink()

    with pytest.raises(RuntimeError, match="入库图标缺件"):
        build.compile_all(
            VERSION_UNDER_TEST,
            stage_dir=stage,
            dist_dir=dist,
            go_src_dir=go_src,
            runner=runner,
            download=downloader,
        )

    assert runner.rsrc_calls() == []
    assert runner.go_builds() == []

GEN_ICONS_SCRIPT_PATH: Path = (
    Path(__file__).resolve().parents[1] / "packaging" / "icons" / "gen-icons.py"
)

def load_gen_icons_module() -> ModuleType:

    spec: ModuleSpec | None = importlib.util.spec_from_file_location(
        "gen_icons_for_cross_check", GEN_ICONS_SCRIPT_PATH
    )
    assert spec is not None and spec.loader is not None
    module: ModuleType = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(module)
    return module

def stage_committed_icons(
    build: BuildPackages, tmp_path: Path, monkeypatch: pytest.MonkeyPatch
) -> tuple[Path, Path]:

    tray_assets: Path = tmp_path / "committed-tray-assets"
    icon_dist: Path = tmp_path / "committed-icon-dist"
    monkeypatch.setattr(build, "TRAY_ASSETS_DIR", tray_assets)
    monkeypatch.setattr(build, "ICON_DIST_DIR", icon_dist)
    committed_path: Path
    for committed_path in build.committed_icon_paths():
        committed_path.parent.mkdir(parents=True, exist_ok=True)
        committed_path.write_bytes(b"fake-committed-icon")
    return tray_assets, icon_dist

def test_verify_committed_icons_passes_when_complete(
    tmp_path: Path, monkeypatch: pytest.MonkeyPatch
) -> None:

    build: BuildPackages = cast(BuildPackages, load_module())
    stage_committed_icons(build, tmp_path, monkeypatch)

    build.verify_committed_icons()

def test_verify_committed_icons_missing_one_fails_with_guidance(
    tmp_path: Path, monkeypatch: pytest.MonkeyPatch
) -> None:

    build: BuildPackages = cast(BuildPackages, load_module())
    _tray_assets, icon_dist = stage_committed_icons(build, tmp_path, monkeypatch)
    victim: Path = icon_dist / "hicolor" / "128x128" / "apps" / "kailash-tunnel-client.png"
    victim.unlink()

    with pytest.raises(RuntimeError) as error:
        build.verify_committed_icons()

    message: str = str(error.value)
    assert str(victim) in message
    assert "check.py" in message and "gen-icons.py" in message

def test_committed_icon_paths_match_gen_icons_output_paths(
    envtools_stub: ModuleType,
) -> None:

    build: BuildPackages = cast(BuildPackages, load_module())
    gen_icons: ModuleType = load_gen_icons_module()
    outputs: tuple[Path, ...] = gen_icons.output_paths()

    assert set(build.committed_icon_paths()) == set(outputs)
    assert len(outputs) == 15

def test_ui_yaml_icon_sources_match_committed_hicolor() -> None:

    build: BuildPackages = cast(BuildPackages, load_module())
    ui_yaml: Path = build.TUNNEL_ROOT / "packaging" / "linux" / "ui.yaml"
    text: str = ui_yaml.read_text(encoding="utf-8")
    src_pattern: re.Pattern[str] = re.compile(
        r"^\s*- src: \.\./\.\./(packaging/icons/prebuilt/hicolor/\d+x\d+/apps/"
        r"kailash-tunnel-client\.png)\s*$",
        re.MULTILINE,
    )
    yaml_sources: list[Path] = [
        build.TUNNEL_ROOT / captured for captured in src_pattern.findall(text)
    ]
    hicolor_expected: list[Path] = [
        p for p in build.committed_icon_paths() if "hicolor" in p.parts
    ]
    assert len(yaml_sources) == 7, (
        f"ui.yaml 应有 7 条 prebuilt hicolor src（实际 {len(yaml_sources)}）——"
        "src 前缀不是 ../../packaging/icons/prebuilt/ 时正则一条都配不上，"
        "先查 ui.yaml 图标 src 是否漂去旧落点"
    )
    assert sorted(yaml_sources) == sorted(hicolor_expected)

class FakeNFPMRunner:

    def __init__(self, produce: bool = True) -> None:
        self.calls: list[tuple[list[str], Path, dict[str, str]]] = []
        self.produce: bool = produce

    def __call__(self, argv: Sequence[str], cwd: Path, env: Mapping[str, str]) -> None:

        argv_list: list[str] = [str(item) for item in argv]
        self.calls.append((argv_list, Path(cwd), dict(env)))
        if not self.produce or "package" not in argv_list or "-t" not in argv_list:
            return
        target_dir: Path = Path(argv_list[argv_list.index("-t") + 1])
        config_name: str = argv_list[argv_list.index("-f") + 1]
        deb_names: dict[str, str] = {
            "base.yaml": "kailash-tunnel-client",
            "ui.yaml": "kailash-tunnel-client-ui",
        }
        target_dir.mkdir(parents=True, exist_ok=True)
        output: Path = target_dir / f"{deb_names[config_name]}_{env['VERSION']}_{env['ARCH']}.deb"
        build: BuildPackages = cast(BuildPackages, load_module())
        output.write_bytes(
            make_packaged_deb(build, deb_names[config_name], env["VERSION"], env["ARCH"])
        )

@dataclass(frozen=True)
class DebDataFile:

    name: str
    mode: int
    content: bytes

@dataclass(frozen=True)
class DebDataSymlink:

    name: str
    target: str

@dataclass(frozen=True)
class DebDataDir:

    name: str
    mode: int = 0o755

DebDataEntry = DebDataFile | DebDataSymlink | DebDataDir

def make_tar_bytes(entries: Sequence[DebDataEntry]) -> bytes:

    buffer: io.BytesIO = io.BytesIO()
    with tarfile.open(fileobj=buffer, mode="w") as tar:
        for entry in entries:
            info: tarfile.TarInfo = tarfile.TarInfo(entry.name)
            if isinstance(entry, DebDataDir):
                info.type = tarfile.DIRTYPE
                info.mode = entry.mode
            elif isinstance(entry, DebDataSymlink):
                info.type = tarfile.SYMTYPE
                info.mode = 0o0
                info.linkname = entry.target
            else:
                info.type = tarfile.REGTYPE
                info.mode = entry.mode
                info.size = len(entry.content)
                tar.addfile(info, io.BytesIO(entry.content))
                continue
            tar.addfile(info)
    return buffer.getvalue()

def make_control_tar(control_text: str, *, file_name: str = "control") -> bytes:

    return make_tar_bytes(
        [DebDataFile(name=f"./{file_name}", mode=0o644, content=control_text.encode("utf-8"))]
    )

def compress_tar(raw: bytes, compression: str) -> bytes:

    if compression == "gz":
        return gzip.compress(raw)
    if compression == "xz":
        return lzma.compress(raw)
    if compression == "none":
        return raw
    raise AssertionError(f"测试没有准备 {compression} 压缩方式")

def deb_tar_member_name(base: str, compression: str) -> str:

    if compression == "none":
        return base
    return f"{base}.{compression}"

def ar_append_member(out: bytearray, name_field: bytes, data: bytes) -> None:

    header: bytes = f"{0:<12}{0:<6}{0:<6}{0o644:<8o}{len(data):<10}".encode("ascii") + b"`\n"
    out.extend(name_field)
    out.extend(header)
    out.extend(data)
    if len(data) % 2 == 1:
        out.extend(b"\n")

def make_ar_bytes(members: Sequence[tuple[str, bytes]], *, style: str = "short") -> bytes:

    out: bytearray = bytearray(b"!<arch>\n")
    if style == "short":
        for name, data in members:
            ar_append_member(out, name.encode("ascii").ljust(16), data)
    elif style == "gnu":
        names: list[str] = [name for name, _data in members]
        table: bytes = "".join(f"{name}\n" for name in names).encode("utf-8")
        ar_append_member(out, b"//".ljust(16), table)
        offsets: dict[str, int] = {}
        position: int = 0
        for name in names:
            offsets[name] = position
            position += len(name) + 1
        for name, data in members:
            ar_append_member(out, f"/{offsets[name]}".encode("ascii").ljust(16), data)
    elif style == "bsd":
        for name, data in members:
            embedded: bytes = name.encode("utf-8")
            field: bytes = f"#1/{len(embedded)}".encode("ascii").ljust(16)
            ar_append_member(out, field, embedded + data)
    else:
        raise AssertionError(f"测试没有准备 {style} 的 ar 名字写法")
    return bytes(out)

def deb_member_matches(name: str, logical: str) -> bool:

    if logical == "debian-binary":
        return name == "debian-binary"
    return name.split(".")[0] == logical

def make_deb_raw(
    *,
    control_tar_raw: bytes,
    data_tar_raw: bytes,
    compression: str = "gz",
    ar_style: str = "short",
    debian_binary: bytes = b"2.0\n",
    omit_member: str | None = None,
    duplicate_member: str | None = None,
) -> bytes:

    parts: list[tuple[str, bytes]] = [
        ("debian-binary", debian_binary),
        (deb_tar_member_name("control.tar", compression), compress_tar(control_tar_raw, compression)),
        (deb_tar_member_name("data.tar", compression), compress_tar(data_tar_raw, compression)),
    ]
    if omit_member is not None:
        parts = [item for item in parts if not deb_member_matches(item[0], omit_member)]
    assembled: list[tuple[str, bytes]] = []
    for item in parts:
        assembled.append(item)
        if duplicate_member is not None and deb_member_matches(item[0], duplicate_member):
            assembled.append(item)
    return make_ar_bytes(assembled, style=ar_style)

def make_deb(
    *,
    control_text: str,
    data_entries: Sequence[DebDataEntry],
    compression: str = "gz",
    ar_style: str = "short",
    debian_binary: bytes = b"2.0\n",
    control_file_name: str = "control",
    omit_member: str | None = None,
    duplicate_member: str | None = None,
) -> bytes:

    return make_deb_raw(
        control_tar_raw=make_control_tar(control_text, file_name=control_file_name),
        data_tar_raw=make_tar_bytes(list(data_entries)),
        compression=compression,
        ar_style=ar_style,
        debian_binary=debian_binary,
        omit_member=omit_member,
        duplicate_member=duplicate_member,
    )

def write_deb(tmp_path: Path, deb_bytes: bytes, name: str = "fixture.deb") -> Path:

    deb: Path = tmp_path / name
    deb.write_bytes(deb_bytes)
    return deb

def control_text_of(package: str, version: str, arch: str, depends: str) -> str:

    lines: list[str] = [
        f"Package: {package}",
        f"Version: {version}",
        f"Architecture: {arch}",
        "Maintainer: Kailash Tunnel Client <ops@example.invalid>",
    ]
    if depends:
        lines.append(f"Depends: {depends}")
    lines.append("Description: test fixture")
    return "\n".join(lines) + "\n"

def permission_bits_of(mode_text: str) -> int:

    bits: int = 0
    for index, char in enumerate(mode_text[-9:]):
        if char != "-":
            bits |= 1 << (8 - index)
    return bits

def entries_from_expected_table(expected: Mapping[str, str]) -> list[DebDataEntry]:

    entries: list[DebDataEntry] = []
    for path, mode in expected.items():
        if mode == "l---------":
            entries.append(DebDataSymlink(name=f"./{path}", target=BASE_SYMLINK_TARGET))
            continue
        entries.append(
            DebDataFile(name=f"./{path}", mode=permission_bits_of(mode), content=b"payload\n")
        )
    return entries

def make_packaged_deb(build: BuildPackages, package_name: str, version: str, arch: str) -> bytes:

    is_ui: bool = package_name == "kailash-tunnel-client-ui"
    expected: Mapping[str, str] = (
        build.DEB_UI_EXPECTED_FILES if is_ui else build.DEB_BASE_EXPECTED_FILES
    )
    depends: str = f"kailash-tunnel-client (= {version}), libgtk-4-1 (>= 4.14)" if is_ui else ""
    return make_deb(
        control_text=control_text_of(package_name, version, arch, depends),
        data_entries=entries_from_expected_table(expected),
    )

def make_base_layout_deb(
    *,
    compression: str = "gz",
    ar_style: str = "short",
    debian_binary: bytes = b"2.0\n",
    omit_member: str | None = None,
    duplicate_member: str | None = None,
) -> bytes:

    return make_deb(
        control_text=control_text_of("kailash-tunnel-client", VERSION_DEB, "amd64", ""),
        data_entries=BASE_LAYOUT_ENTRIES,
        compression=compression,
        ar_style=ar_style,
        debian_binary=debian_binary,
        omit_member=omit_member,
        duplicate_member=duplicate_member,
    )

VERSION_DEB: str = "0.10.4"

BASE_SYMLINK_TARGET: str = "/usr/lib/kailash-tunnel-client/kailash-tunnel-client"

BASE_SYMLINK_DISK_TARGET: str = "../lib/kailash-tunnel-client/kailash-tunnel-client"

BASE_LAYOUT_ENTRIES: tuple[DebDataEntry, ...] = (
    DebDataDir(name="./etc/"),
    DebDataDir(name="./etc/logrotate.d/"),
    DebDataFile(
        name="./etc/logrotate.d/kailash-tunnel-client", mode=0o644, content=b"logrotate config\n"
    ),
    DebDataDir(name="./usr/"),
    DebDataDir(name="./usr/bin/"),
    DebDataSymlink(name="./usr/bin/kailash-tunnel-client", target=BASE_SYMLINK_TARGET),
    DebDataDir(name="./usr/lib/"),
    DebDataDir(name="./usr/lib/kailash-tunnel-client/"),
    DebDataFile(
        name="./usr/lib/kailash-tunnel-client/kailash-tunnel-client",
        mode=0o755,
        content=b"#!/bin/sh\nexit 0\n",
    ),
)

BASE_LAYOUT_EXPECTED_MEMBERS: dict[str, str] = {
    "etc/logrotate.d/kailash-tunnel-client": "-rw-r--r--",
    "usr/bin/kailash-tunnel-client": "l---------",
    "usr/lib/kailash-tunnel-client/kailash-tunnel-client": "-rwxr-xr-x",
}

EXTRACTION_ENTRIES: tuple[DebDataEntry, ...] = BASE_LAYOUT_ENTRIES + (
    DebDataFile(name="./usr/lib/kailash-tunnel-client/suid-probe", mode=0o4755, content=b"probe"),
)

def assert_extraction_matches_dpkg_deb_x(root: Path) -> None:

    logrotate: Path = root / "etc/logrotate.d/kailash-tunnel-client"
    assert logrotate.is_file()
    assert logrotate.read_bytes() == b"logrotate config\n"
    assert logrotate.stat().st_mode & 0o7777 == 0o644
    cli: Path = root / "usr/lib/kailash-tunnel-client/kailash-tunnel-client"
    assert cli.is_file()
    assert cli.read_bytes() == b"#!/bin/sh\nexit 0\n"
    assert cli.stat().st_mode & 0o7777 == 0o755
    suid: Path = root / "usr/lib/kailash-tunnel-client/suid-probe"
    assert suid.is_file()
    assert suid.stat().st_mode & 0o7777 == 0o4755
    for directory in ("etc", "etc/logrotate.d", "usr", "usr/bin", "usr/lib", "usr/lib/kailash-tunnel-client"):
        entry: Path = root / directory
        assert entry.is_dir()
        assert entry.stat().st_mode & 0o7777 == 0o755
    link: Path = root / "usr/bin/kailash-tunnel-client"
    assert link.is_symlink()
    assert os.readlink(link) == BASE_SYMLINK_DISK_TARGET

def test_deb_output_names_match_design() -> None:

    build: BuildPackages = cast(BuildPackages, load_module())

    assert build.deb_output_name("kailash-tunnel-client", "0.10.4", "amd64") == (
        "kailash-tunnel-client_0.10.4_amd64.deb"
    )
    assert build.deb_output_name("kailash-tunnel-client", "0.10.4", "arm64") == (
        "kailash-tunnel-client_0.10.4_arm64.deb"
    )
    assert build.deb_output_name("kailash-tunnel-client-ui", "0.10.4", "amd64") == (
        "kailash-tunnel-client-ui_0.10.4_amd64.deb"
    )
    assert build.deb_output_name("kailash-tunnel-client-ui", "0.10.4", "arm64") == (
        "kailash-tunnel-client-ui_0.10.4_arm64.deb"
    )

def test_package_deb_invokes_nfpm_with_injected_env(tmp_path: Path) -> None:

    build: BuildPackages = cast(BuildPackages, load_module())
    nfpm_bin: Path = tmp_path / "nfpm"
    nfpm_bin.write_bytes(b"nfpm")
    dist: Path = tmp_path / "dist"
    runner = FakeNFPMRunner()

    output: Path = build.package_deb(
        "base.yaml", "kailash-tunnel-client", VERSION_DEB, "amd64", nfpm_bin, dist, runner=runner
    )

    assert output == dist / f"kailash-tunnel-client_{VERSION_DEB}_amd64.deb"
    assert output.is_file()
    assert len(runner.calls) == 1
    argv, cwd, env = runner.calls[0]
    assert argv[:2] == [str(nfpm_bin), "package"]
    assert argv[argv.index("-f") + 1] == "base.yaml"
    assert argv[argv.index("-p") + 1] == "deb"
    assert argv[argv.index("-t") + 1] == str(dist)

    assert str(cwd) == str(Path(__file__).resolve().parents[1] / "packaging" / "linux")
    assert env["VERSION"] == VERSION_DEB
    assert env["ARCH"] == "amd64"

def test_package_deb_rejects_version_with_v_prefix(tmp_path: Path) -> None:

    build: BuildPackages = cast(BuildPackages, load_module())
    dist: Path = tmp_path / "dist"
    runner = FakeNFPMRunner()

    with pytest.raises(ValueError, match="v 前缀"):
        build.package_deb(
            "base.yaml", "kailash-tunnel-client", f"v{VERSION_DEB}", "amd64",
            tmp_path / "nfpm", dist, runner=runner,
        )

    assert runner.calls == []

def test_package_deb_output_name_mismatch_raises(tmp_path: Path) -> None:

    build: BuildPackages = cast(BuildPackages, load_module())
    dist: Path = tmp_path / "dist"
    runner = FakeNFPMRunner(produce=False)

    with pytest.raises(RuntimeError, match="§9.2"):
        build.package_deb(
            "base.yaml", "kailash-tunnel-client", VERSION_DEB, "amd64",
            tmp_path / "nfpm", dist, runner=runner,
        )

def test_deb_data_members_matches_dpkg_deb_listing(tmp_path: Path) -> None:

    build: BuildPackages = cast(BuildPackages, load_module())
    deb: Path = write_deb(tmp_path, make_base_layout_deb())

    members: dict[str, str] = build.deb_data_members(deb)

    assert members == BASE_LAYOUT_EXPECTED_MEMBERS

def test_deb_control_field_matches_dpkg_deb_output(tmp_path: Path) -> None:

    build: BuildPackages = cast(BuildPackages, load_module())
    deb: Path = write_deb(tmp_path, make_base_layout_deb())
    wrapped: Path = write_deb(
        tmp_path,
        make_deb(
            control_text=(
                "Package: kailash-tunnel-client-ui\n"
                f"Version: {VERSION_DEB}\n"
                "Architecture: arm64\n"
                "Maintainer: Kailash Tunnel Client <ops@example.invalid>\n"
                "Depends: kailash-tunnel-client (= 0.10.4),\n"
                "         libgtk-4-1 (>= 4.14)\n"
                "Description: test fixture\n"
            ),
            data_entries=[],
        ),
        name="wrapped.deb",
    )

    assert build.deb_control_field(deb, "Package") == "kailash-tunnel-client"
    assert build.deb_control_field(deb, "Version") == VERSION_DEB
    assert build.deb_control_field(deb, "Architecture") == "amd64"
    assert build.deb_control_field(deb, "Depends") == ""
    assert build.deb_control_field(deb, "Description") == "test fixture"

    assert build.deb_control_field(wrapped, "Depends") == (
        f"kailash-tunnel-client (= {VERSION_DEB}), libgtk-4-1 (>= 4.14)"
    )

    assert build.deb_control_field(deb, "Installed-Size") == ""

def test_deb_reads_xz_and_uncompressed_tar_members(tmp_path: Path) -> None:

    build: BuildPackages = cast(BuildPackages, load_module())
    for compression in ("xz", "none"):
        deb: Path = write_deb(
            tmp_path, make_base_layout_deb(compression=compression), name=f"{compression}.deb"
        )
        assert build.deb_data_members(deb) == BASE_LAYOUT_EXPECTED_MEMBERS
        assert build.deb_control_field(deb, "Version") == VERSION_DEB

def test_deb_reads_gnu_long_member_names(tmp_path: Path) -> None:

    build: BuildPackages = cast(BuildPackages, load_module())
    short: bytes = make_base_layout_deb()
    deb: Path = write_deb(tmp_path, make_base_layout_deb(ar_style="gnu"))

    assert build.deb_data_members(deb) == BASE_LAYOUT_EXPECTED_MEMBERS
    assert build.deb_control_field(deb, "Version") == VERSION_DEB
    assert deb.read_bytes() != short

def test_deb_reads_bsd_long_member_names(tmp_path: Path) -> None:

    build: BuildPackages = cast(BuildPackages, load_module())
    deb: Path = write_deb(tmp_path, make_base_layout_deb(ar_style="bsd"))

    assert build.deb_data_members(deb) == BASE_LAYOUT_EXPECTED_MEMBERS
    assert build.deb_control_field(deb, "Version") == VERSION_DEB

def test_deb_data_members_rejects_special_member_types(tmp_path: Path) -> None:

    build: BuildPackages = cast(BuildPackages, load_module())
    special_members: list[tuple[str, str]] = [
        ("hardlink", "硬链接"),
        ("fifo", "先进先出"),
        ("device", "设备"),
    ]
    for kind, expected_word in special_members:
        buffer: io.BytesIO = io.BytesIO()
        with tarfile.open(fileobj=buffer, mode="w") as tar:
            info: tarfile.TarInfo = tarfile.TarInfo(f"./usr/lib/{kind}")
            if kind == "hardlink":
                info.type = tarfile.LNKTYPE
                info.linkname = "./usr/lib/kailash-tunnel-client/kailash-tunnel-client"
            elif kind == "fifo":
                info.type = tarfile.FIFOTYPE
            else:
                info.type = tarfile.CHRTYPE
                info.devmajor = 1
                info.devminor = 3
            tar.addfile(info)
        deb: Path = write_deb(
            tmp_path,
            make_deb_raw(
                control_tar_raw=make_control_tar(
                    control_text_of("kailash-tunnel-client", VERSION_DEB, "amd64", "")
                ),
                data_tar_raw=buffer.getvalue(),
            ),
            name=f"{kind}.deb",
        )
        with pytest.raises(RuntimeError, match=expected_word):
            build.deb_data_members(deb)

def test_deb_rejects_unsupported_compression_suffix(tmp_path: Path) -> None:

    build: BuildPackages = cast(BuildPackages, load_module())
    control_zst: Path = write_deb(
        tmp_path,
        make_ar_bytes(
            [
                ("debian-binary", b"2.0\n"),
                ("control.tar.zst", b"not-really-zstd"),
                ("data.tar.gz", compress_tar(b"", "gz")),
            ]
        ),
        name="control-zst.deb",
    )
    data_zst: Path = write_deb(
        tmp_path,
        make_ar_bytes(
            [
                ("debian-binary", b"2.0\n"),
                ("control.tar.gz", compress_tar(make_control_tar(control_text_of("p", "1", "amd64", "")), "gz")),
                ("data.tar.zst", b"not-really-zstd"),
            ]
        ),
        name="data-zst.deb",
    )
    unknown: Path = write_deb(
        tmp_path,
        make_ar_bytes(
            [
                ("debian-binary", b"2.0\n"),
                ("control.tar.gz", compress_tar(make_control_tar(control_text_of("p", "1", "amd64", "")), "gz")),
                ("data.tar.br", b"not-really-brotli"),
            ]
        ),
        name="data-br.deb",
    )
    with pytest.raises(RuntimeError, match="control.tar.zst"):
        build.deb_control_field(control_zst, "Version")
    with pytest.raises(RuntimeError, match="data.tar.zst"):
        build.deb_data_members(data_zst)
    with pytest.raises(RuntimeError, match="data.tar.br"):
        build.deb_data_members(unknown)

def test_deb_rejects_missing_required_member(tmp_path: Path) -> None:

    build: BuildPackages = cast(BuildPackages, load_module())
    for logical in ("debian-binary", "control", "data"):
        deb: Path = write_deb(
            tmp_path, make_base_layout_deb(omit_member=logical), name=f"missing-{logical}.deb"
        )
        with pytest.raises(RuntimeError, match="各恰好一个"):
            build.deb_data_members(deb)
        with pytest.raises(RuntimeError, match="各恰好一个"):
            build.deb_control_field(deb, "Version")

def test_deb_rejects_duplicate_member(tmp_path: Path) -> None:

    build: BuildPackages = cast(BuildPackages, load_module())
    deb: Path = write_deb(tmp_path, make_base_layout_deb(duplicate_member="data"))

    with pytest.raises(RuntimeError, match="各恰好一个"):
        build.deb_data_members(deb)

def test_deb_rejects_bad_ar_header(tmp_path: Path) -> None:

    build: BuildPackages = cast(BuildPackages, load_module())
    good: bytes = make_base_layout_deb()

    bad_magic: bytes = b"XXXXXXXX\n" + good[8:]
    with pytest.raises(RuntimeError, match="不是 ar 归档"):
        build.deb_data_members(write_deb(tmp_path, bad_magic, name="bad-magic.deb"))

    bad_terminator: bytearray = bytearray(good)
    bad_terminator[66:68] = b"XY"
    with pytest.raises(RuntimeError, match="尾标"):
        build.deb_data_members(write_deb(tmp_path, bytes(bad_terminator), name="bad-term.deb"))

    bad_size: bytearray = bytearray(good)
    bad_size[56:66] = b"abcdefghij"
    with pytest.raises(RuntimeError, match="size 字段不是数字"):
        build.deb_data_members(write_deb(tmp_path, bytes(bad_size), name="bad-size.deb"))

    with pytest.raises(RuntimeError, match="越出文件末尾"):
        build.deb_data_members(write_deb(tmp_path, good[:-2], name="truncated.deb"))

def test_deb_rejects_wrong_debian_binary_content(tmp_path: Path) -> None:

    build: BuildPackages = cast(BuildPackages, load_module())
    deb: Path = write_deb(tmp_path, make_base_layout_deb(debian_binary=b"9.9\n"))

    with pytest.raises(RuntimeError, match="debian-binary"):
        build.deb_data_members(deb)

@pytest.mark.parametrize("compression", ["gz", "xz"])
def test_deb_rejects_garbage_compressed_member(compression: str, tmp_path: Path) -> None:

    build: BuildPackages = cast(BuildPackages, load_module())
    deb: Path = write_deb(
        tmp_path,
        make_ar_bytes(
            [
                ("debian-binary", b"2.0\n"),
                (deb_tar_member_name("control.tar", compression), b"garbage, not a compressed stream"),
                ("data.tar.gz", compress_tar(make_tar_bytes(list(BASE_LAYOUT_ENTRIES)), "gz")),
            ]
        ),
        name=f"garbage-{compression}.deb",
    )
    with pytest.raises(RuntimeError) as error:
        build.deb_control_field(deb, "Version")
    message: str = str(error.value)
    assert str(deb) in message
    assert deb_tar_member_name("control.tar", compression) in message

def test_deb_rejects_data_tar_that_is_not_a_tar(tmp_path: Path) -> None:

    build: BuildPackages = cast(BuildPackages, load_module())
    deb: Path = write_deb(
        tmp_path,
        make_ar_bytes(
            [
                ("debian-binary", b"2.0\n"),
                (
                    "control.tar",
                    make_control_tar(
                        control_text_of("kailash-tunnel-client", VERSION_DEB, "amd64", "")
                    ),
                ),
                ("data.tar", b"this is not a tar payload at all"),
            ]
        ),
        name="not-a-tar.deb",
    )
    with pytest.raises(RuntimeError) as error:
        build.deb_data_members(deb)
    message: str = str(error.value)
    assert str(deb) in message
    assert "data.tar" in message

def test_deb_rejects_non_ascii_ar_member_name(tmp_path: Path) -> None:

    build: BuildPackages = cast(BuildPackages, load_module())
    out: bytearray = bytearray(b"!<arch>\n")
    ar_append_member(out, b"\xff\xfe".ljust(16), b"data")
    deb: Path = write_deb(tmp_path, bytes(out), name="non-ascii-name.deb")
    with pytest.raises(RuntimeError) as error:
        build.deb_data_members(deb)
    assert str(deb) in str(error.value)

def test_deb_rejects_trailing_garbage_in_ar(tmp_path: Path) -> None:

    build: BuildPackages = cast(BuildPackages, load_module())
    deb: Path = write_deb(tmp_path, make_base_layout_deb() + b"\x00trailing", name="trailing.deb")

    with pytest.raises(RuntimeError, match="残片"):
        build.deb_control_field(deb, "Version")

def test_deb_rejects_bsd_long_name_longer_than_body(tmp_path: Path) -> None:

    build: BuildPackages = cast(BuildPackages, load_module())
    out: bytearray = bytearray(b"!<arch>\n")
    ar_append_member(out, b"#1/100".ljust(16), b"x" * 50)
    deb: Path = write_deb(tmp_path, bytes(out), name="bsd-overlong.deb")

    with pytest.raises(RuntimeError, match="100"):
        build.deb_data_members(deb)

def test_deb_control_field_requires_control_file(tmp_path: Path) -> None:

    build: BuildPackages = cast(BuildPackages, load_module())
    deb: Path = write_deb(
        tmp_path,
        make_deb(
            control_text=control_text_of("kailash-tunnel-client", VERSION_DEB, "amd64", ""),
            data_entries=BASE_LAYOUT_ENTRIES,
            control_file_name="not-control",
        ),
    )

    with pytest.raises(RuntimeError, match="没有 control 文件"):
        build.deb_control_field(deb, "Version")

def test_deb_control_field_rejects_duplicate_field(tmp_path: Path) -> None:

    build: BuildPackages = cast(BuildPackages, load_module())
    deb: Path = write_deb(
        tmp_path,
        make_deb(
            control_text=(
                "Package: kailash-tunnel-client\n"
                "Version: 0.10.3\n"
                "Version: 0.10.4\n"
                "Architecture: amd64\n"
                "Maintainer: Kailash Tunnel Client <ops@example.invalid>\n"
                "Description: test fixture\n"
            ),
            data_entries=[DebDataFile(name="./usr/bin/probe", mode=0o755, content=b"x")],
        ),
        name="duplicate-version.deb",
    )

    with pytest.raises(RuntimeError, match="重复出现") as error:
        build.deb_control_field(deb, "Version")
    message: str = str(error.value)
    assert "'Version'" in message
    assert "第 2 行" in message and "第 3 行" in message

def test_deb_rejects_corrupted_gzip_body(tmp_path: Path) -> None:

    build: BuildPackages = cast(BuildPackages, load_module())
    good_gz: bytes = compress_tar(make_control_tar(control_text_of("p", "1", "amd64", "")), "gz")
    corrupted: bytes = bytes(
        byte ^ 0xFF if offset in (12, 14, 16) else byte for offset, byte in enumerate(good_gz)
    )
    deb: Path = write_deb(
        tmp_path,
        make_ar_bytes(
            [
                ("debian-binary", b"2.0\n"),
                ("control.tar.gz", corrupted),
                ("data.tar.gz", compress_tar(make_tar_bytes(list(BASE_LAYOUT_ENTRIES)), "gz")),
            ]
        ),
        name="corrupt-gz-body.deb",
    )

    with pytest.raises(RuntimeError, match="不是合法的 gzip 流") as error:
        build.deb_control_field(deb, "Version")
    assert str(deb) in str(error.value)

def test_deb_control_field_wraps_non_utf8_control_bytes(tmp_path: Path) -> None:

    build: BuildPackages = cast(BuildPackages, load_module())
    non_utf8_control_tar: bytes = make_tar_bytes(
        [
            DebDataFile(
                name="./control",
                mode=0o644,
                content=(
                    b"Package: p\nVersion: 0.10.4\nArchitecture: amd64\n"
                    b"Maintainer: Kailash Tunnel Client <ops@example.invalid>\n"
                    b"Description: bad \xff\xfe bytes\n"
                ),
            )
        ]
    )
    deb: Path = write_deb(
        tmp_path,
        make_deb_raw(
            control_tar_raw=non_utf8_control_tar,
            data_tar_raw=make_tar_bytes([]),
        ),
        name="non-utf8-control.deb",
    )

    with pytest.raises(RuntimeError, match="不是合法 UTF-8") as error:
        build.deb_control_field(deb, "Version")
    message: str = str(error.value)
    assert str(deb) in message
    assert "control" in message

def test_deb_rejects_gnu_long_name_without_newline(tmp_path: Path) -> None:

    build: BuildPackages = cast(BuildPackages, load_module())
    out: bytearray = bytearray(b"!<arch>\n")
    ar_append_member(out, b"//".ljust(16), b"debian-binary-no-newline")
    ar_append_member(out, b"/0".ljust(16), b"2.0\n")
    deb: Path = write_deb(tmp_path, bytes(out), name="gnu-no-newline.deb")

    with pytest.raises(RuntimeError, match="没有以换行结尾"):
        build.deb_data_members(deb)

@pytest.mark.parametrize(
    ("mode", "expected"),
    [
        (0o4755, "-rwsr-xr-x"),
        (0o2644, "-rw-r-Sr--"),
        (0o1644, "-rw-r--r-T"),
    ],
)
def test_deb_data_members_renders_special_permission_bits(
    mode: int, expected: str, tmp_path: Path
) -> None:

    build: BuildPackages = cast(BuildPackages, load_module())
    deb: Path = write_deb(
        tmp_path,
        make_deb(
            control_text=control_text_of("p", "1", "amd64", ""),
            data_entries=[DebDataFile(name="./probe", mode=mode, content=b"x")],
        ),
        name=f"special-{mode:o}.deb",
    )

    assert build.deb_data_members(deb) == {"probe": expected}

def test_deb_control_field_rejects_leading_continuation_line(tmp_path: Path) -> None:

    build: BuildPackages = cast(BuildPackages, load_module())
    deb: Path = write_deb(
        tmp_path,
        make_deb(
            control_text=" folded continuation\nPackage: p\nVersion: 0.10.4\n",
            data_entries=[],
        ),
        name="leading-continuation.deb",
    )

    with pytest.raises(RuntimeError, match="以续行开头"):
        build.deb_control_field(deb, "Version")

def test_deb_control_field_rejects_colonless_line(tmp_path: Path) -> None:

    build: BuildPackages = cast(BuildPackages, load_module())
    deb: Path = write_deb(
        tmp_path,
        make_deb(
            control_text="Package: p\nnot a control line\nVersion: 0.10.4\n",
            data_entries=[],
        ),
        name="colonless-line.deb",
    )

    with pytest.raises(RuntimeError, match="「字段名: 值」"):
        build.deb_control_field(deb, "Version")

def test_deb_control_field_rejects_non_regular_control_member(tmp_path: Path) -> None:

    build: BuildPackages = cast(BuildPackages, load_module())
    deb: Path = write_deb(
        tmp_path,
        make_deb_raw(
            control_tar_raw=make_tar_bytes([DebDataDir(name="./control")]),
            data_tar_raw=make_tar_bytes([]),
        ),
        name="control-is-dir.deb",
    )

    with pytest.raises(RuntimeError, match="不是普通文件"):
        build.deb_control_field(deb, "Version")

def test_extract_deb_data_matches_dpkg_deb_x(tmp_path: Path) -> None:

    build: BuildPackages = cast(BuildPackages, load_module())
    deb: Path = write_deb(
        tmp_path,
        make_deb(
            control_text=control_text_of("kailash-tunnel-client", VERSION_DEB, "amd64", ""),
            data_entries=EXTRACTION_ENTRIES,
        ),
    )
    root: Path = tmp_path / "root"
    root.mkdir()

    build.extract_deb_data(deb, root)

    assert_extraction_matches_dpkg_deb_x(root)

def test_extract_deb_data_allows_relative_target_inside_root(tmp_path: Path) -> None:

    build: BuildPackages = cast(BuildPackages, load_module())
    deb: Path = write_deb(
        tmp_path,
        make_deb(
            control_text=control_text_of("p", VERSION_DEB, "amd64", ""),
            data_entries=(
                DebDataDir(name="./opt/"),
                DebDataFile(name="./opt/real", mode=0o755, content=b"real\n"),
                DebDataDir(name="./usr/bin/"),
                DebDataSymlink(name="./usr/bin/alias", target="../../opt/real"),
            ),
        ),
    )
    root: Path = tmp_path / "root"
    root.mkdir()

    build.extract_deb_data(deb, root)

    link: Path = root / "usr/bin/alias"
    assert link.is_symlink()
    assert os.readlink(link) == "../../opt/real"
    assert (root / "opt/real").read_bytes() == b"real\n"

def test_extract_deb_data_rejects_relative_target_escaping_root(tmp_path: Path) -> None:

    build: BuildPackages = cast(BuildPackages, load_module())
    deb: Path = write_deb(
        tmp_path,
        make_deb(
            control_text=control_text_of("p", VERSION_DEB, "amd64", ""),
            data_entries=(
                DebDataDir(name="./usr/bin/"),
                DebDataSymlink(name="./usr/bin/escape", target="../../../../etc/passwd"),
            ),
        ),
    )
    root: Path = tmp_path / "root"
    root.mkdir()

    with pytest.raises(RuntimeError, match="跑出根"):
        build.extract_deb_data(deb, root)

    assert not (root / "usr/bin/escape").is_symlink()

def test_extract_deb_data_rejects_absolute_target_escaping_root(tmp_path: Path) -> None:

    build: BuildPackages = cast(BuildPackages, load_module())
    deb: Path = write_deb(
        tmp_path,
        make_deb(
            control_text=control_text_of("p", VERSION_DEB, "amd64", ""),
            data_entries=(
                DebDataSymlink(name="./escape", target="/../../etc/passwd"),
            ),
        ),
    )
    root: Path = tmp_path / "root"
    root.mkdir()

    with pytest.raises(RuntimeError, match="跑出根"):
        build.extract_deb_data(deb, root)

    assert not (root / "escape").is_symlink()

def test_extract_deb_data_rejects_path_through_symlink_dir(tmp_path: Path) -> None:

    build: BuildPackages = cast(BuildPackages, load_module())
    deb: Path = write_deb(
        tmp_path,
        make_deb(
            control_text=control_text_of("p", VERSION_DEB, "amd64", ""),
            data_entries=(
                DebDataDir(name="./etc/"),
                DebDataSymlink(name="./etc/local", target="/etc"),
                DebDataFile(name="./etc/local/evil", mode=0o644, content=b"evil"),
            ),
        ),
    )
    root: Path = tmp_path / "root"
    root.mkdir()

    with pytest.raises(RuntimeError, match="经过已是符号链接"):
        build.extract_deb_data(deb, root)

    assert not (root / "etc/local/evil").exists()

def test_extract_deb_data_rejects_hardlink_member(tmp_path: Path) -> None:

    build: BuildPackages = cast(BuildPackages, load_module())
    buffer: io.BytesIO = io.BytesIO()
    with tarfile.open(fileobj=buffer, mode="w") as tar:
        info: tarfile.TarInfo = tarfile.TarInfo("./usr/lib/hardlink")
        info.type = tarfile.LNKTYPE
        info.linkname = "./usr/lib/kailash-tunnel-client/kailash-tunnel-client"
        tar.addfile(info)
    deb: Path = write_deb(
        tmp_path,
        make_deb_raw(
            control_tar_raw=make_control_tar(control_text_of("p", VERSION_DEB, "amd64", "")),
            data_tar_raw=buffer.getvalue(),
        ),
    )
    root: Path = tmp_path / "root"
    root.mkdir()

    with pytest.raises(RuntimeError, match="硬链接"):
        build.extract_deb_data(deb, root)

def test_extract_deb_data_requires_fresh_empty_root(tmp_path: Path) -> None:

    build: BuildPackages = cast(BuildPackages, load_module())
    deb: Path = write_deb(tmp_path, make_base_layout_deb())

    missing: Path = tmp_path / "not-created"
    with pytest.raises(RuntimeError, match="新建的空目录"):
        build.extract_deb_data(deb, missing)

    dirty: Path = tmp_path / "dirty"
    dirty.mkdir()
    (dirty / "something").write_bytes(b"x")
    with pytest.raises(RuntimeError, match="新建的空目录"):
        build.extract_deb_data(deb, dirty)

def test_extract_deb_data_writes_readonly_dir_contents_then_tightens_mode(
    tmp_path: Path,
) -> None:

    build: BuildPackages = cast(BuildPackages, load_module())
    deb: Path = write_deb(
        tmp_path,
        make_deb(
            control_text=control_text_of("p", VERSION_DEB, "amd64", ""),
            data_entries=(
                DebDataDir(name="./ro/", mode=0o555),
                DebDataFile(name="./ro/file", mode=0o644, content=b"payload"),
            ),
        ),
    )
    root: Path = tmp_path / "root"
    root.mkdir()

    build.extract_deb_data(deb, root)

    assert (root / "ro/file").read_bytes() == b"payload"
    assert (root / "ro").stat().st_mode & 0o7777 == 0o555

def test_extract_deb_data_rewrites_absolute_symlink_target_inside_root(
    tmp_path: Path,
) -> None:

    build: BuildPackages = cast(BuildPackages, load_module())
    deb: Path = write_deb(
        tmp_path,
        make_deb(
            control_text=control_text_of("p", VERSION_DEB, "amd64", ""),
            data_entries=(
                DebDataDir(name="./opt/"),
                DebDataFile(name="./opt/real", mode=0o755, content=b"real\n"),
                DebDataDir(name="./usr/bin/"),
                DebDataSymlink(name="./usr/bin/alias", target="/opt/real"),
            ),
        ),
    )
    root: Path = tmp_path / "root"
    root.mkdir()

    build.extract_deb_data(deb, root)

    link: Path = root / "usr/bin/alias"
    stored: str = os.readlink(link)
    assert not stored.startswith("/")
    assert stored == "../../opt/real"
    assert link.resolve() == (root / "opt/real").resolve()
    assert link.read_bytes() == b"real\n"

def test_extract_deb_data_keeps_host_copytree_inside_root(tmp_path: Path) -> None:

    build: BuildPackages = cast(BuildPackages, load_module())
    deb: Path = write_deb(
        tmp_path,
        make_deb(
            control_text=control_text_of("p", VERSION_DEB, "amd64", ""),
            data_entries=(
                DebDataDir(name="./opt/"),
                DebDataFile(name="./opt/marker-file", mode=0o644, content=b"PACKAGED CONTENT\n"),
                DebDataDir(name="./usr/lib/systemd/system/"),
                DebDataSymlink(
                    name="./usr/lib/systemd/system/sysinit.target",
                    target="/opt/marker-file",
                ),
            ),
        ),
    )
    root: Path = tmp_path / "root"
    root.mkdir()
    host_units: Path = tmp_path / "host-units"
    host_units.mkdir()
    (host_units / "sysinit.target").write_bytes(b"HOST UNIT CONTENT\n")

    build.extract_deb_data(deb, root)

    link: Path = root / "usr/lib/systemd/system/sysinit.target"
    stored: str = os.readlink(link)
    assert not stored.startswith("/")

    shutil.copytree(host_units, root / "usr/lib/systemd/system", dirs_exist_ok=True)

    assert (root / "opt/marker-file").read_bytes() == b"HOST UNIT CONTENT\n"
    written: Path = Path(os.path.normpath(link.parent / stored))
    assert str(written).startswith(str(root))

@pytest.mark.parametrize("name", ["/etc/passwd", "../escape"])
def test_extract_deb_data_rejects_unsafe_member_names(name: str, tmp_path: Path) -> None:

    build: BuildPackages = cast(BuildPackages, load_module())
    deb: Path = write_deb(
        tmp_path,
        make_deb(
            control_text=control_text_of("p", VERSION_DEB, "amd64", ""),
            data_entries=[DebDataFile(name=name, mode=0o644, content=b"x")],
        ),
        name="unsafe-name.deb",
    )
    root: Path = tmp_path / "root"
    root.mkdir()

    with pytest.raises(RuntimeError, match="越出解压目录"):
        build.extract_deb_data(deb, root)

def test_extract_deb_data_rejects_file_member_whose_own_path_is_symlink(
    tmp_path: Path,
) -> None:

    build: BuildPackages = cast(BuildPackages, load_module())
    deb: Path = write_deb(
        tmp_path,
        make_deb(
            control_text=control_text_of("p", VERSION_DEB, "amd64", ""),
            data_entries=(
                DebDataDir(name="./usr/bin/"),
                DebDataSymlink(name="./usr/bin/alias", target="/opt"),
                DebDataFile(name="./usr/bin/alias", mode=0o644, content=b"x"),
            ),
        ),
    )
    root: Path = tmp_path / "root"
    root.mkdir()

    with pytest.raises(RuntimeError, match="经过已是符号链接"):
        build.extract_deb_data(deb, root)

def test_extract_deb_data_rejects_absolute_target_resolved_from_root(
    tmp_path: Path,
) -> None:

    build: BuildPackages = cast(BuildPackages, load_module())
    deb: Path = write_deb(
        tmp_path,
        make_deb(
            control_text=control_text_of("p", VERSION_DEB, "amd64", ""),
            data_entries=(
                DebDataDir(name="./a/b/"),
                DebDataSymlink(name="./a/b/link", target="/../../escape"),
            ),
        ),
    )
    root: Path = tmp_path / "root"
    root.mkdir()

    with pytest.raises(RuntimeError, match="跑出根"):
        build.extract_deb_data(deb, root)

    assert not (root / "a/b/link").is_symlink()

def test_deb_verify_contents_accepts_matching_base_package(tmp_path: Path) -> None:

    build: BuildPackages = cast(BuildPackages, load_module())
    deb: Path = write_deb(
        tmp_path,
        make_packaged_deb(build, "kailash-tunnel-client", VERSION_DEB, "amd64"),
        name="kailash-tunnel-client_0.10.4_amd64.deb",
    )

    build.deb_verify_contents(deb, "kailash-tunnel-client", VERSION_DEB, "amd64")

def test_deb_verify_contents_accepts_matching_ui_package(tmp_path: Path) -> None:

    build: BuildPackages = cast(BuildPackages, load_module())
    deb: Path = write_deb(
        tmp_path,
        make_packaged_deb(build, "kailash-tunnel-client-ui", VERSION_DEB, "arm64"),
        name="kailash-tunnel-client-ui_0.10.4_arm64.deb",
    )

    build.deb_verify_contents(deb, "kailash-tunnel-client-ui", VERSION_DEB, "arm64")

def test_deb_verify_contents_rejects_missing_and_extra_members(tmp_path: Path) -> None:

    build: BuildPackages = cast(BuildPackages, load_module())
    base_entries: list[DebDataEntry] = entries_from_expected_table(build.DEB_BASE_EXPECTED_FILES)

    missing_one: list[DebDataEntry] = [
        entry
        for entry in base_entries
        if not (isinstance(entry, DebDataFile) and entry.name == "./etc/logrotate.d/kailash-tunnel-client")
    ]
    with pytest.raises(RuntimeError, match="缺失"):
        build.deb_verify_contents(
            write_deb(
                tmp_path,
                make_deb(
                    control_text=control_text_of("kailash-tunnel-client", VERSION_DEB, "amd64", ""),
                    data_entries=missing_one,
                ),
                name="missing.deb",
            ),
            "kailash-tunnel-client", VERSION_DEB, "amd64",
        )

    extra_one: list[DebDataEntry] = [
        *base_entries,
        DebDataFile(name="./usr/share/extra.txt", mode=0o644, content=b"extra\n"),
    ]
    with pytest.raises(RuntimeError, match="多余"):
        build.deb_verify_contents(
            write_deb(
                tmp_path,
                make_deb(
                    control_text=control_text_of("kailash-tunnel-client", VERSION_DEB, "amd64", ""),
                    data_entries=extra_one,
                ),
                name="extra.deb",
            ),
            "kailash-tunnel-client", VERSION_DEB, "amd64",
        )

def test_deb_verify_contents_rejects_wrong_mode_version_arch_depends(tmp_path: Path) -> None:

    build: BuildPackages = cast(BuildPackages, load_module())
    base_entries: list[DebDataEntry] = entries_from_expected_table(build.DEB_BASE_EXPECTED_FILES)

    def base_deb(control: str, entries: Sequence[DebDataEntry], name: str) -> Path:

        return write_deb(tmp_path, make_deb(control_text=control, data_entries=entries), name=name)

    wrong_mode: list[DebDataEntry] = [
        DebDataFile(entry.name, 0o644, entry.content)
        if isinstance(entry, DebDataFile) and entry.name == "./usr/lib/kailash-tunnel-client/kailash-tunnel-client"
        else entry
        for entry in base_entries
    ]
    with pytest.raises(RuntimeError, match="权限位"):
        build.deb_verify_contents(
            base_deb(
                control_text_of("kailash-tunnel-client", VERSION_DEB, "amd64", ""),
                wrong_mode, "wrong-mode.deb",
            ),
            "kailash-tunnel-client", VERSION_DEB, "amd64",
        )

    with pytest.raises(RuntimeError, match="Version"):
        build.deb_verify_contents(
            base_deb(
                control_text_of("kailash-tunnel-client", "0.10.3", "amd64", ""),
                base_entries, "wrong-version.deb",
            ),
            "kailash-tunnel-client", VERSION_DEB, "amd64",
        )

    with pytest.raises(RuntimeError, match="Architecture"):
        build.deb_verify_contents(
            base_deb(
                control_text_of("kailash-tunnel-client", VERSION_DEB, "arm64", ""),
                base_entries, "wrong-arch.deb",
            ),
            "kailash-tunnel-client", VERSION_DEB, "amd64",
        )

    with pytest.raises(RuntimeError, match="Depends"):
        build.deb_verify_contents(
            base_deb(
                control_text_of("kailash-tunnel-client", VERSION_DEB, "amd64", "libc6 (>= 2.36)"),
                base_entries, "base-with-depends.deb",
            ),
            "kailash-tunnel-client", VERSION_DEB, "amd64",
        )

    ui_entries: list[DebDataEntry] = entries_from_expected_table(build.DEB_UI_EXPECTED_FILES)
    with pytest.raises(RuntimeError, match="Depends"):
        build.deb_verify_contents(
            base_deb(
                control_text_of("kailash-tunnel-client-ui", VERSION_DEB, "amd64",
                                f"kailash-tunnel-client (= {VERSION_DEB})"),
                ui_entries, "ui-short-depends.deb",
            ),
            "kailash-tunnel-client-ui", VERSION_DEB, "amd64",
        )

class SystemdVerifyRecorder:

    def __init__(self) -> None:
        self.calls: list[tuple[list[str], Path, dict[str, str]]] = []

    def __call__(self, argv: Sequence[str], cwd: Path, env: Mapping[str, str]) -> None:

        argv_list: list[str] = [str(item) for item in argv]
        self.calls.append((argv_list, Path(cwd), dict(env)))
        root: Path = Path(argv_list[2].removeprefix("--root="))
        assert (root / "usr/lib/systemd/system/kailash-tunnel-client.service").is_file()
        assert (root / "usr/lib/systemd/system/sysinit.target").is_file()
        link: Path = root / "usr/bin/kailash-tunnel-client"
        assert link.is_symlink()
        assert os.readlink(link) == BASE_SYMLINK_DISK_TARGET
        assert (root / "usr/lib/kailash-tunnel-client/kailash-tunnel-client").is_file()

def test_deb_verify_systemd_unit_extracts_and_verifies(
    tmp_path: Path, monkeypatch: pytest.MonkeyPatch
) -> None:

    build: BuildPackages = cast(BuildPackages, load_module())
    host_units: Path = tmp_path / "host-units"
    host_units.mkdir()
    (host_units / "sysinit.target").write_bytes(b"fake target unit\n")
    monkeypatch.setattr(build, "HOST_SYSTEMD_UNIT_DIR", host_units)
    runner = SystemdVerifyRecorder()
    deb: Path = write_deb(
        tmp_path,
        make_packaged_deb(build, "kailash-tunnel-client", VERSION_DEB, "amd64"),
        name="kailash-tunnel-client_0.10.4_amd64.deb",
    )

    build.deb_verify_systemd_unit(deb, runner=runner)

    assert len(runner.calls) == 1
    verify_argv, _verify_cwd, _verify_env = runner.calls[0]
    assert verify_argv[0] == "systemd-analyze"
    assert verify_argv[1] == "verify"
    assert verify_argv[2].startswith("--root=")
    assert verify_argv[3] == "/usr/lib/systemd/system/kailash-tunnel-client.service"

def test_package_all_debs_builds_and_verifies_four_packages(
    tmp_path: Path, monkeypatch: pytest.MonkeyPatch, envtools_stub: ModuleType
) -> None:

    build: BuildPackages = cast(BuildPackages, load_module())
    dist: Path = tmp_path / "dist"

    nfpm_bin: Path = stage_envtools_tool(
        tmp_path, Path("tools") / "nfpm" / "2.49.2" / "nfpm", b"fake-nfpm-binary"
    )
    setattr(envtools_stub, "nfpm_bin", lambda: nfpm_bin)
    runner = FakeNFPMRunner()

    outputs: list[Path] = build.package_all_debs(
        VERSION_DEB, dist_dir=dist, runner=runner,
    )

    assert nfpm_bin.is_file()
    nfpm_invocations: list[list[str]] = [
        call[0] for call in runner.calls if call[0][:1] == [str(nfpm_bin)]
    ]
    assert nfpm_invocations

    expected_names: list[str] = [
        f"kailash-tunnel-client_{VERSION_DEB}_amd64.deb",
        f"kailash-tunnel-client-ui_{VERSION_DEB}_amd64.deb",
        f"kailash-tunnel-client_{VERSION_DEB}_arm64.deb",
        f"kailash-tunnel-client-ui_{VERSION_DEB}_arm64.deb",
    ]
    assert [path.name for path in outputs] == expected_names
    for name in expected_names:
        assert (dist / name).is_file()

    nfpm_calls: list[tuple[list[str], Path, dict[str, str]]] = [
        call for call in runner.calls if call[0][1] == "package"
    ]
    assert len(nfpm_calls) == 4
    injected: set[tuple[str, str]] = {
        (call[2]["VERSION"], call[2]["ARCH"]) for call in nfpm_calls
    }
    assert injected == {(VERSION_DEB, "amd64"), (VERSION_DEB, "arm64")}

    verify_invocations: list[list[str]] = [
        argv for argv, _cwd, _env in runner.calls if argv[:1] == ["systemd-analyze"]
    ]
    assert len(verify_invocations) == 2

TARBALL_VERSION_UNDER_TEST: str = "0.10.4"

def prepare_tarball_sources(tmp_path: Path, build: BuildPackages) -> Path:

    dist: Path = tmp_path / "dist"
    build_dir: Path = dist / "linux-amd64"
    build_dir.mkdir(parents=True)
    for name in build.TARBALL_EXECUTABLE_NAMES:
        executable: Path = build_dir / name
        executable.write_bytes(f"fake-{name}".encode())
        executable.chmod(0o755)
    return dist

def test_targz_output_name_matches_design() -> None:

    build: BuildPackages = cast(BuildPackages, load_module())

    assert build.targz_output_name("0.10.4", "amd64") == "kailash-tunnel-client-0.10.4-linux-amd64.tar.gz"
    assert build.targz_output_name("0.10.4", "arm64") == "kailash-tunnel-client-0.10.4-linux-arm64.tar.gz"

def test_package_linux_targz_members_modes_and_top_dir(tmp_path: Path) -> None:

    build: BuildPackages = cast(BuildPackages, load_module())
    dist: Path = prepare_tarball_sources(tmp_path, build)
    output_dir: Path = tmp_path / "out"

    output: Path = build.package_linux_targz(TARBALL_VERSION_UNDER_TEST, "amd64", dist, output_dir)

    assert output == output_dir / f"kailash-tunnel-client-{TARBALL_VERSION_UNDER_TEST}-linux-amd64.tar.gz"
    with tarfile.open(output, "r:gz") as tar:
        members: list[tarfile.TarInfo] = tar.getmembers()
    names: list[str] = [member.name for member in members]
    top: str = build.TARBALL_TOP_DIR
    assert names == [
        top,
        f"{top}/kailash-tunnel-client",
        f"{top}/kailash-tunnel-client-ui",
        f"{top}/chisel",
        f"{top}/README.md",
        f"{top}/README.zh.md",
        f"{top}/{build.CHISEL_LICENSE_NAME}",
    ]
    assert members[0].isdir() and members[0].mode == 0o755
    for member in members[1:4]:
        assert member.isfile() and member.mode == 0o755
    for member in members[4:7]:
        assert member.isfile() and member.mode == 0o644

    assert all(member.uid == 0 and member.gid == 0 for member in members)

def test_package_linux_targz_readmes_come_from_packaging_dir(tmp_path: Path) -> None:

    build: BuildPackages = cast(BuildPackages, load_module())
    dist: Path = prepare_tarball_sources(tmp_path, build)
    output_dir: Path = tmp_path / "out"

    output: Path = build.package_linux_targz(TARBALL_VERSION_UNDER_TEST, "amd64", dist, output_dir)

    with tarfile.open(output, "r:gz") as tar:
        for name in build.TARBALL_README_NAMES:
            payload: bytes = tar.extractfile(f"{build.TARBALL_TOP_DIR}/{name}").read()  # type: ignore[union-attr]
            assert payload == build.TARBALL_README_SOURCES[name].read_bytes()

def test_package_linux_targz_missing_executable_fails(tmp_path: Path) -> None:

    build: BuildPackages = cast(BuildPackages, load_module())
    dist: Path = prepare_tarball_sources(tmp_path, build)
    (dist / "linux-amd64" / "chisel").unlink()
    output_dir: Path = tmp_path / "out"

    with pytest.raises(RuntimeError, match="chisel"):
        build.package_linux_targz(TARBALL_VERSION_UNDER_TEST, "amd64", dist, output_dir)

    assert not output_dir.exists()

@pytest.mark.parametrize("readme_name", ["README.md", "README.zh.md"])
def test_package_linux_targz_missing_readme_fails(
    tmp_path: Path, monkeypatch: pytest.MonkeyPatch, readme_name: str
) -> None:

    build: BuildPackages = cast(BuildPackages, load_module())
    dist: Path = prepare_tarball_sources(tmp_path, build)

    monkeypatch.setitem(build.TARBALL_README_SOURCES, readme_name, tmp_path / "missing-readme.md")
    output_dir: Path = tmp_path / "out"

    with pytest.raises(RuntimeError, match="README"):
        build.package_linux_targz(TARBALL_VERSION_UNDER_TEST, "amd64", dist, output_dir)

    assert not output_dir.exists()

def test_package_all_targzs_builds_both_architectures(tmp_path: Path) -> None:

    build: BuildPackages = cast(BuildPackages, load_module())
    dist: Path = tmp_path / "dist"
    for arch in ("amd64", "arm64"):
        build_dir: Path = dist / f"linux-{arch}"
        build_dir.mkdir(parents=True)
        for name in build.TARBALL_EXECUTABLE_NAMES:
            executable: Path = build_dir / name
            executable.write_bytes(f"fake-{name}".encode())
            executable.chmod(0o755)
    output_dir: Path = tmp_path / "out"

    outputs: list[Path] = build.package_all_targzs(
        TARBALL_VERSION_UNDER_TEST, dist_dir=dist, output_dir=output_dir
    )

    assert [path.name for path in outputs] == [
        f"kailash-tunnel-client-{TARBALL_VERSION_UNDER_TEST}-linux-amd64.tar.gz",
        f"kailash-tunnel-client-{TARBALL_VERSION_UNDER_TEST}-linux-arm64.tar.gz",
    ]

class MsiSetup:

    def __init__(self, tmp_path: Path, monkeypatch: pytest.MonkeyPatch, stub: ModuleType) -> None:
        self.build: BuildPackages = cast(BuildPackages, load_module())
        self.dist: Path = tmp_path / "dist"
        self.output: Path = tmp_path / "packages"
        self.render: Path = tmp_path / "render"

        self.nfpm_bin: Path = stage_envtools_tool(
            tmp_path, Path("tools") / "nfpm" / "2.49.2" / "nfpm", b"fake-nfpm-binary"
        )
        setattr(stub, "nfpm_bin", lambda: self.nfpm_bin)
        self.runner: FakeRunner = FakeRunner()

        for goarch in ("amd64", "arm64"):
            build_dir: Path = self.dist / f"windows-{goarch}"
            build_dir.mkdir(parents=True, exist_ok=True)
            for exe in self.build.MSI_PACKAGE_EXES:
                (build_dir / exe).write_bytes(b"MZ")

def test_msi_upgrade_codes_are_fixed_per_arch(
    tmp_path: Path, monkeypatch: pytest.MonkeyPatch, envtools_stub: ModuleType
) -> None:

    setup = MsiSetup(tmp_path, monkeypatch, envtools_stub)
    codes: Mapping[str, str] = setup.build.MSI_UPGRADE_CODES
    assert set(codes) == {"amd64", "arm64"}
    for value in codes.values():

        assert value.startswith("{") and value.endswith("}") and len(value) == 38

    template: Path = Path(__file__).resolve().parents[1] / "packaging" / "windows" / "base.yaml"
    text: str = template.read_text(encoding="utf-8")
    assert 'upgrade_code: "${MSI_UPGRADE_CODE}"' in text
    for value in codes.values():
        assert value not in text

def test_msi_template_pins_file_versions_and_no_registry(
    tmp_path: Path, monkeypatch: pytest.MonkeyPatch, envtools_stub: ModuleType
) -> None:

    setup = MsiSetup(tmp_path, monkeypatch, envtools_stub)
    template: Path = Path(__file__).resolve().parents[1] / "packaging" / "windows" / "base.yaml"
    text: str = template.read_text(encoding="utf-8")

    for exe in setup.build.MSI_PACKAGE_EXES:
        assert f'/{exe}: ""' in text, f"file_versions 缺 /{exe} 的空串条目"
    for i, line in enumerate(text.split("\n")):
        trimmed: str = line.strip()
        if trimmed.startswith("registry:") and not trimmed.startswith("#"):
            raise AssertionError(f"base.yaml 第 {i + 1} 行出现 registry 键——登录自启只由 install --user 写")
    assert '  upgrade_code: "${MSI_UPGRADE_CODE}"' in text

def test_msi_render_config_substitutes_upgrade_code_per_arch(
    tmp_path: Path, monkeypatch: pytest.MonkeyPatch, envtools_stub: ModuleType
) -> None:

    setup = MsiSetup(tmp_path, monkeypatch, envtools_stub)
    rendered_amd64: Path = setup.build.msi_render_config("amd64", render_dir=setup.render)
    rendered_arm64: Path = setup.build.msi_render_config("arm64", render_dir=setup.render)

    amd64_text: str = rendered_amd64.read_text(encoding="utf-8")
    arm64_text: str = rendered_arm64.read_text(encoding="utf-8")

    def upgrade_code_line(text: str) -> str:

        for line in text.split("\n"):
            stripped = line.strip()
            if stripped.startswith("upgrade_code:") and "${" not in stripped:
                return stripped
        raise AssertionError("渲染文本里没有替换过的 upgrade_code 行")

    assert upgrade_code_line(amd64_text) == f'upgrade_code: "{setup.build.MSI_UPGRADE_CODES["amd64"]}"'
    assert upgrade_code_line(arm64_text) == f'upgrade_code: "{setup.build.MSI_UPGRADE_CODES["arm64"]}"'

    for text in (amd64_text, arm64_text):
        assert "${MSI_UPGRADE_CODE}" not in text

        assert "${VERSION}" in text and "${ARCH}" in text

def test_msi_render_config_rejects_unknown_arch(
    tmp_path: Path, monkeypatch: pytest.MonkeyPatch, envtools_stub: ModuleType
) -> None:

    setup = MsiSetup(tmp_path, monkeypatch, envtools_stub)
    with pytest.raises(RuntimeError, match="升级码"):
        setup.build.msi_render_config("x86", render_dir=setup.render)

def test_msi_render_config_rejects_broken_template(
    tmp_path: Path, monkeypatch: pytest.MonkeyPatch, envtools_stub: ModuleType
) -> None:

    setup = MsiSetup(tmp_path, monkeypatch, envtools_stub)
    template: Path = tmp_path / "broken.yaml"
    original: str = (
        Path(__file__).resolve().parents[1] / "packaging" / "windows" / "base.yaml"
    ).read_text(encoding="utf-8")
    template.write_text(original + '  upgrade_code: "${MSI_UPGRADE_CODE}"\n', encoding="utf-8")

    with pytest.raises(RuntimeError, match="恰好 1 次"):
        setup.build.msi_render_config("amd64", template=template, render_dir=setup.render)

def test_msi_package_rejects_non_windows_target(
    tmp_path: Path, monkeypatch: pytest.MonkeyPatch, envtools_stub: ModuleType
) -> None:

    setup = MsiSetup(tmp_path, monkeypatch, envtools_stub)
    target = next(t for t in setup.build.TARGETS if (t.goos, t.goarch) == ("linux", "amd64"))
    with pytest.raises(ValueError, match="Windows"):
        setup.build.msi_package(
            target, VERSION_UNDER_TEST,
            dist_dir=setup.dist, output_dir=setup.output,
            render_dir=setup.render, runner=setup.runner,
        )
    assert setup.runner.calls == []

def test_msi_package_requires_built_exes(
    tmp_path: Path, monkeypatch: pytest.MonkeyPatch, envtools_stub: ModuleType
) -> None:

    setup = MsiSetup(tmp_path, monkeypatch, envtools_stub)
    (setup.dist / "windows-amd64" / "chisel.exe").unlink()
    target = next(t for t in setup.build.TARGETS if (t.goos, t.goarch) == ("windows", "amd64"))

    with pytest.raises(RuntimeError, match="chisel.exe"):
        setup.build.msi_package(
            target, VERSION_UNDER_TEST,
            dist_dir=setup.dist, output_dir=setup.output,
            render_dir=setup.render, runner=setup.runner,
        )
    assert setup.runner.calls == []

def test_msi_package_invokes_nfpm_per_arch_with_injected_env(
    tmp_path: Path, monkeypatch: pytest.MonkeyPatch, envtools_stub: ModuleType
) -> None:

    setup = MsiSetup(tmp_path, monkeypatch, envtools_stub)

    for goarch in ("amd64", "arm64"):
        target = next(t for t in setup.build.TARGETS if (t.goos, t.goarch) == ("windows", goarch))
        out: Path = setup.build.msi_package(
            target, VERSION_UNDER_TEST,
            dist_dir=setup.dist, output_dir=setup.output,
            render_dir=setup.render, runner=setup.runner,
        )
        expected_name: str = f"kailash-tunnel-client-{VERSION_UNDER_TEST}-win-{goarch}.msi"
        assert out == setup.output / expected_name

    nfpm_calls: list[tuple[list[str], Path, dict[str, str]]] = [
        call for call in setup.runner.calls if "package" in call[0]
    ]
    assert len(nfpm_calls) == 2
    for goarch, (argv, cwd, env) in zip(("amd64", "arm64"), nfpm_calls):

        assert argv[0] == str(setup.nfpm_bin)
        assert argv[1] == "package" and argv[2] == "-p" and argv[3] == "msi"
        rendered: str = argv[argv.index("-f") + 1]
        assert rendered.endswith(f"windows-{goarch}.nfpm.yaml")
        assert Path(rendered).read_text(encoding="utf-8").find(setup.build.MSI_UPGRADE_CODES[goarch]) != -1
        assert argv[argv.index("-t") + 1] == str(
            setup.output / f"kailash-tunnel-client-{VERSION_UNDER_TEST}-win-{goarch}.msi"
        )

        assert cwd == setup.build.MSI_CONFIG_DIR
        assert env["VERSION"] == VERSION_UNDER_TEST
        assert env["ARCH"] == goarch

class MacosPackaging(Protocol):

    MACOS_APP_DIR_NAME: str
    MACOS_MIN_SYSTEM_VERSION: str
    MACOS_INFO_PLIST_TEMPLATE: Path
    GO_SRC_DIR: Path
    TARGETS: Sequence[Any]

    def render_info_plist(self, template_path: Path, version: str, min_macos: str) -> str: ...

    def _assert_no_bundle_signature(self, app_path: Path) -> None: ...

    def assemble_macos_app(
        self,
        target: Any,
        version: str,
        build_dir: Path,
        icons_dir: Path,
        template_path: Path,
        out_dir: Path,
    ) -> Path: ...

    def ensure_zapp(
        self,
        pins: Mapping[str, str],
        stage_dir: Path,
        *,
        download: Downloader = ...,
    ) -> Path: ...

    def build_macos_dmg(
        self,
        target: Any,
        version: str,
        app_path: Path,
        output_dir: Path,
        *,
        runner: CommandRunner = ...,
    ) -> Path: ...

    def build_macos_dmgs(
        self,
        version: str,
        *,
        dist_dir: Path = ...,
        output_dir: Path = ...,
        runner: CommandRunner = ...,
    ) -> list[Path]: ...

    def host_arch(self) -> str: ...

def load_macos_module() -> MacosPackaging:

    return cast(MacosPackaging, load_module())

MACOS_USER_BODY_RE: re.Pattern[str] = re.compile(r"func MacOSUser\(.*?\n\}", re.DOTALL)

APP_DIR_LITERAL_RE: re.Pattern[str] = re.compile(r'"([^"]*\.app)"')

def make_fake_macos_inputs(tmp_path: Path) -> tuple[Path, Path]:

    build_dir: Path = tmp_path / "build-darwin"
    build_dir.mkdir(parents=True)
    for name in ("kailash-tunnel-client", "kailash-tunnel-client-ui", "chisel"):
        (build_dir / name).write_bytes(b"fake-macho")
    icons_dir: Path = tmp_path / "icons"
    icons_dir.mkdir()
    (icons_dir / "kailash-tunnel-client.icns").write_bytes(b"icns")
    return build_dir, icons_dir

def darwin_target(module: MacosPackaging, goarch: str) -> Any:

    for target in module.TARGETS:
        if target.goos == "darwin" and target.goarch == goarch:
            return target
    raise AssertionError(f"TARGETS 里没有 darwin/{goarch}")

def test_app_dir_name_matches_config_paths_go(tmp_path: Path) -> None:

    build: MacosPackaging = load_macos_module()
    paths_go: Path = build.GO_SRC_DIR / "internal" / "config" / "paths.go"
    text: str = paths_go.read_text(encoding="utf-8")

    body: re.Match[str] | None = MACOS_USER_BODY_RE.search(text)
    assert body is not None, "paths.go 里找不到 MacOSUser 函数，提取方式失效"
    literal: re.Match[str] | None = APP_DIR_LITERAL_RE.search(body.group(0))
    assert literal is not None, "MacOSUser 里找不到 .app 目录名字面量"

    assert literal.group(1) == build.MACOS_APP_DIR_NAME == "Kailash Tunnel Client.app"

def test_assemble_macos_app_builds_bundle_tree(tmp_path: Path) -> None:

    build: MacosPackaging = load_macos_module()
    build_dir, icons_dir = make_fake_macos_inputs(tmp_path)
    out_dir: Path = tmp_path / "out"
    target: Any = darwin_target(build, "arm64")

    app: Path = build.assemble_macos_app(
        target, "9.9.9", build_dir, icons_dir, build.MACOS_INFO_PLIST_TEMPLATE, out_dir
    )

    assert app == out_dir / "Kailash Tunnel Client.app"
    macos_dir: Path = app / "Contents" / "MacOS"
    resources_dir: Path = app / "Contents" / "Resources"
    assert sorted(path.name for path in macos_dir.iterdir()) == [
        "chisel",
        "chisel-LICENSE.txt",
        "kailash-tunnel-client",
        "kailash-tunnel-client-ui",
    ]
    assert [path.name for path in resources_dir.iterdir()] == ["kailash-tunnel-client.icns"]

    for name in ("kailash-tunnel-client", "kailash-tunnel-client-ui", "chisel"):
        assert (macos_dir / name).stat().st_mode & 0o111 == 0o111, f"{name} 缺执行位"
    assert (app / "Contents" / "Info.plist").stat().st_mode & 0o111 == 0, "Info.plist 不该有执行位"

    plist: dict[str, Any] = plistlib.loads((app / "Contents" / "Info.plist").read_bytes())
    assert plist["CFBundleExecutable"] == "kailash-tunnel-client-ui"
    assert plist["CFBundleIdentifier"] == "com.wxcount.kailash-tunnel-client"
    assert plist["CFBundleName"] == "Kailash Tunnel Client"
    assert plist["CFBundleShortVersionString"] == "9.9.9"
    assert plist["CFBundleVersion"] == "9.9.9"
    assert plist["CFBundleIconFile"] == "kailash-tunnel-client"
    assert plist["CFBundlePackageType"] == "APPL"
    assert plist["CFBundleInfoDictionaryVersion"] == "6.0"
    assert plist["LSMinimumSystemVersion"] == build.MACOS_MIN_SYSTEM_VERSION

    build.assemble_macos_app(
        target, "9.9.9", build_dir, icons_dir, build.MACOS_INFO_PLIST_TEMPLATE, out_dir
    )

def test_assemble_macos_app_missing_executable_raises(tmp_path: Path) -> None:

    build: MacosPackaging = load_macos_module()
    build_dir, icons_dir = make_fake_macos_inputs(tmp_path)
    (build_dir / "chisel").unlink()
    target: Any = darwin_target(build, "amd64")

    with pytest.raises(RuntimeError, match="chisel"):
        build.assemble_macos_app(
            target, "9.9.9", build_dir, icons_dir, build.MACOS_INFO_PLIST_TEMPLATE, tmp_path
        )

def test_assemble_macos_app_missing_icon_raises(tmp_path: Path) -> None:

    build: MacosPackaging = load_macos_module()
    build_dir, icons_dir = make_fake_macos_inputs(tmp_path)
    (icons_dir / "kailash-tunnel-client.icns").unlink()
    target: Any = darwin_target(build, "arm64")

    with pytest.raises(RuntimeError, match="入库"):
        build.assemble_macos_app(
            target, "9.9.9", build_dir, icons_dir, build.MACOS_INFO_PLIST_TEMPLATE, tmp_path
        )

def test_assemble_macos_app_rejects_non_darwin_target(tmp_path: Path) -> None:

    build: MacosPackaging = load_macos_module()
    build_dir, icons_dir = make_fake_macos_inputs(tmp_path)
    linux_target: Any = next(t for t in build.TARGETS if t.goos == "linux")

    with pytest.raises(RuntimeError, match="darwin"):
        build.assemble_macos_app(
            linux_target, "9.9.9", build_dir, icons_dir, build.MACOS_INFO_PLIST_TEMPLATE, tmp_path
        )

def test_render_info_plist_replaces_and_rejects_leftovers(tmp_path: Path) -> None:

    build: MacosPackaging = load_macos_module()
    template: Path = tmp_path / "Info.plist"

    template.write_text("v={{VERSION}} m={{MIN_MACOS}}", encoding="utf-8")
    assert build.render_info_plist(template, "1.2.3", "13.0") == "v=1.2.3 m=13.0"

    template.write_text("v={{VERSION}}", encoding="utf-8")
    with pytest.raises(RuntimeError, match="MIN_MACOS"):
        build.render_info_plist(template, "1.2.3", "13.0")

    template.write_text("x={{OTHER}} v={{VERSION}} m={{MIN_MACOS}}", encoding="utf-8")
    with pytest.raises(RuntimeError, match="占位符"):
        build.render_info_plist(template, "1.2.3", "13.0")

def test_real_template_parses_and_carries_expected_placeholders(tmp_path: Path) -> None:

    build: MacosPackaging = load_macos_module()
    rendered: str = build.render_info_plist(build.MACOS_INFO_PLIST_TEMPLATE, "0.10.4", "13.0")
    plist: dict[str, Any] = plistlib.loads(rendered.encode("utf-8"))
    assert plist["CFBundleShortVersionString"] == "0.10.4"
    assert plist["LSMinimumSystemVersion"] == "13.0"
    assert plist["CFBundleExecutable"] == "kailash-tunnel-client-ui"

def test_assembled_app_has_no_bundle_signature(tmp_path: Path) -> None:

    build: MacosPackaging = load_macos_module()
    build_dir, icons_dir = make_fake_macos_inputs(tmp_path)
    target: Any = darwin_target(build, "arm64")
    app: Path = build.assemble_macos_app(
        target, "9.9.9", build_dir, icons_dir, build.MACOS_INFO_PLIST_TEMPLATE, tmp_path
    )
    assert not (app / "Contents" / "_CodeSignature").exists()

    seal: Path = app / "Contents" / "_CodeSignature"
    seal.mkdir()
    with pytest.raises(RuntimeError, match="签名"):
        build._assert_no_bundle_signature(app)

class FakeZappRunner:

    def __init__(self) -> None:
        self.calls: list[list[str]] = []

    def __call__(self, argv: Sequence[str], cwd: Path, env: Mapping[str, str]) -> None:
        argv_list: list[str] = [str(item) for item in argv]
        self.calls.append(argv_list)
        output: Path = Path(argv_list[argv_list.index("--out") + 1])
        output.parent.mkdir(parents=True, exist_ok=True)
        output.write_bytes(b"fake-dmg-payload")

def test_build_macos_dmg_invokes_zapp_with_expected_flags(
    tmp_path: Path, monkeypatch: pytest.MonkeyPatch, envtools_stub: ModuleType
) -> None:

    build: MacosPackaging = load_macos_module()
    app: Path = tmp_path / "bundle" / "Kailash Tunnel Client.app"
    app.mkdir(parents=True)
    output_dir: Path = tmp_path / "dist"
    runner = FakeZappRunner()

    zapp_bin: Path = stage_envtools_tool(
        tmp_path, Path("tools") / "zapp" / "1.7.1" / "zapp", b"fake-zapp-binary"
    )
    setattr(envtools_stub, "zapp_bin", lambda: zapp_bin)
    target: Any = darwin_target(build, "arm64")

    dmg: Path = build.build_macos_dmg(
        target, "0.10.4", app, output_dir, runner=runner,
    )

    assert dmg == output_dir / "kailash-tunnel-client-0.10.4-macos-arm64.dmg"
    assert dmg.read_bytes() == b"fake-dmg-payload"
    assert runner.calls == [
        [
            str(zapp_bin),
            "dmg",
            "--no-config",
            "--app",
            str(app),
            "--out",
            str(dmg),
            "--no-sign",
            "--no-notarize",
        ]
    ]

def test_build_macos_dmg_missing_output_raises(
    tmp_path: Path, monkeypatch: pytest.MonkeyPatch, envtools_stub: ModuleType
) -> None:

    build: MacosPackaging = load_macos_module()
    app: Path = tmp_path / "bundle" / "Kailash Tunnel Client.app"
    app.mkdir(parents=True)
    zapp_bin: Path = stage_envtools_tool(
        tmp_path, Path("tools") / "zapp" / "1.7.1" / "zapp", b"fake-zapp-binary"
    )
    setattr(envtools_stub, "zapp_bin", lambda: zapp_bin)

    def silent_runner(argv: Sequence[str], cwd: Path, env: Mapping[str, str]) -> None:
                pass

    with pytest.raises(RuntimeError, match="zapp"):
        build.build_macos_dmg(
            darwin_target(build, "amd64"),
            "0.10.4",
            app,
            tmp_path / "dist",
            runner=silent_runner,
        )

def test_build_macos_dmgs_covers_both_darwin_architectures(
    tmp_path: Path, monkeypatch: pytest.MonkeyPatch, envtools_stub: ModuleType
) -> None:

    build: MacosPackaging = load_macos_module()
    dist_dir: Path = tmp_path / "dist-build"
    output_dir: Path = tmp_path / "dist"
    zapp_bin: Path = stage_envtools_tool(
        tmp_path, Path("tools") / "zapp" / "1.7.1" / "zapp", b"fake-zapp-binary"
    )
    setattr(envtools_stub, "zapp_bin", lambda: zapp_bin)

    icons_dir: Path = tmp_path / "committed-icon-dist"
    monkeypatch.setattr(build, "ICON_DIST_DIR", icons_dir)
    icons_dir.mkdir(parents=True)
    (icons_dir / "kailash-tunnel-client.icns").write_bytes(b"icns")
    for target in build.TARGETS:
        if target.goos == "darwin":
            out: Path = dist_dir / target.dir_name
            out.mkdir(parents=True)
            for name in ("kailash-tunnel-client", "kailash-tunnel-client-ui", "chisel"):
                (out / name).write_bytes(b"fake-macho")
    runner = FakeZappRunner()

    dmgs: list[Path] = build.build_macos_dmgs(
        "0.10.4",
        dist_dir=dist_dir,
        output_dir=output_dir,
        runner=runner,
    )

    assert [path.name for path in dmgs] == [
        "kailash-tunnel-client-0.10.4-macos-amd64.dmg",
        "kailash-tunnel-client-0.10.4-macos-arm64.dmg",
    ]
    assert len(runner.calls) == 2
    for goarch in ("amd64", "arm64"):
        app: Path = dist_dir / f"app-darwin-{goarch}" / "Kailash Tunnel Client.app"
        plist: dict[str, Any] = plistlib.loads((app / "Contents" / "Info.plist").read_bytes())
        assert plist["CFBundleShortVersionString"] == "0.10.4"
        assert (app / "Contents" / "MacOS" / "chisel").is_file()

    assert runner.calls[0][runner.calls[0].index("--app") + 1] == str(
        dist_dir / "app-darwin-amd64" / "Kailash Tunnel Client.app"
    )
    assert runner.calls[1][runner.calls[1].index("--app") + 1] == str(
        dist_dir / "app-darwin-arm64" / "Kailash Tunnel Client.app"
    )

MAIN_VERSION_UNDER_TEST: str = "0.10.4"

def test_read_maven_version_reads_revision(tmp_path: Path) -> None:

    build: BuildPackages = cast(BuildPackages, load_module())
    path: Path = tmp_path / "maven.config"

    path.write_text("-Drevision=0.10.3\n", encoding="utf-8")
    assert build.read_maven_version(path) == "0.10.3"

    path.write_text(
        "# 强制 jar 插件每次重建\n-Drevision=0.10.3\n-Dmaven.jar.forceCreation=true\n",
        encoding="utf-8",
    )
    assert build.read_maven_version(path) == "0.10.3"

def test_read_maven_version_missing_file_reports_source(tmp_path: Path) -> None:

    build: BuildPackages = cast(BuildPackages, load_module())

    with pytest.raises(ValueError, match="--version"):
        build.read_maven_version(tmp_path / "missing" / "maven.config")

def test_read_maven_version_missing_revision_line(tmp_path: Path) -> None:

    build: BuildPackages = cast(BuildPackages, load_module())
    path: Path = tmp_path / "maven.config"
    path.write_text("-Dmaven.jar.forceCreation=true\n", encoding="utf-8")

    with pytest.raises(ValueError, match="-Drevision"):
        build.read_maven_version(path)

def test_read_maven_version_rejects_duplicate_revision(tmp_path: Path) -> None:

    build: BuildPackages = cast(BuildPackages, load_module())
    path: Path = tmp_path / "maven.config"
    path.write_text("-Drevision=0.10.3\n-Drevision=0.10.4\n", encoding="utf-8")

    with pytest.raises(ValueError, match="唯一"):
        build.read_maven_version(path)

@pytest.mark.parametrize("bad_revision", ["abc", "1.2", "v0.10.3", "0.10.3-beta"])
def test_read_maven_version_rejects_bad_format(tmp_path: Path, bad_revision: str) -> None:

    build: BuildPackages = cast(BuildPackages, load_module())
    path: Path = tmp_path / "maven.config"
    path.write_text(f"-Drevision={bad_revision}\n", encoding="utf-8")

    with pytest.raises(ValueError) as error:
        build.read_maven_version(path)
    assert bad_revision in str(error.value)

@pytest.mark.parametrize("bad_version", ["1.2", "x/../y", "1&2"])
def test_main_rejects_bad_version_before_any_build_step(
    tmp_path: Path, monkeypatch: pytest.MonkeyPatch, bad_version: str
) -> None:

    build: BuildPackages = cast(BuildPackages, load_module())
    dist_dir: Path = tmp_path / "dist"
    build_dist_dir: Path = tmp_path / "build-dist"
    dist_dir.mkdir()
    build_dist_dir.mkdir()
    monkeypatch.setattr(build, "DIST_DIR", dist_dir)
    monkeypatch.setattr(build, "BUILD_DIST_DIR", build_dist_dir)
    calls: list[str] = []
    monkeypatch.setattr(
        build, "compile_platforms", lambda *a, **k: calls.append("compile")
    )
    monkeypatch.setattr(
        build, "build_selected_platforms", lambda *a, **k: calls.append("build")
    )

    with pytest.raises(ValueError) as error:
        build.main(["--version", bad_version, "--compile-only", "--linux"])

    assert bad_version in str(error.value)
    assert "产物文件名" in str(error.value)
    assert calls == []
    assert list(dist_dir.iterdir()) == []
    assert list(build_dist_dir.iterdir()) == []

def test_main_accepts_valid_version_and_reaches_compile(
    monkeypatch: pytest.MonkeyPatch,
) -> None:

    build: BuildPackages = cast(BuildPackages, load_module())
    seen: dict[str, object] = {}

    def fake_compile(
        platforms: object, version: str, **_kw: object
    ) -> None:
        seen["platforms"] = platforms
        seen["version"] = version

    monkeypatch.setattr(build, "compile_platforms", fake_compile)

    build.main(["--version", "0.10.4", "--compile-only", "--linux"])

    assert seen == {"platforms": ["linux"], "version": "0.10.4"}

PY_3_10: PythonVersionInfo = (3, 10, 14, "final", 0)
PY_3_11: PythonVersionInfo = (3, 11, 2, "final", 0)

def test_assert_prerequisites_rejects_python_below_311(tmp_path: Path) -> None:

    build: BuildPackages = cast(BuildPackages, load_module())

    with pytest.raises(RuntimeError) as error:
        build.assert_prerequisites(
            ["windows"], compile_only=False, version_info=PY_3_10, path=str(tmp_path)
        )

    message: str = str(error.value)
    assert "3.11" in message
    assert "3.10.14" in message
    assert "hashlib.file_digest" in message
    assert "systemd-analyze" not in message

def test_assert_prerequisites_missing_systemd_analyze_when_linux_selected(
    tmp_path: Path,
) -> None:

    build: BuildPackages = cast(BuildPackages, load_module())

    with pytest.raises(RuntimeError) as error:
        build.assert_prerequisites(
            ["linux"], compile_only=False, version_info=PY_3_11, path=str(tmp_path)
        )

    message: str = str(error.value)
    assert "systemd-analyze" in message

    assert ".deb" in message
    assert "systemd 单元文件" in message
    assert "没有标准库能替代" in message

    assert "Debian" in message
    assert "Ubuntu" in message
    assert "systemd 这个包" in message

    assert "--windows" in message
    assert "--macos" in message
    assert "hashlib.file_digest" not in message

def test_assert_prerequisites_skips_systemd_analyze_check_when_linux_not_selected(
    tmp_path: Path,
) -> None:

    build: BuildPackages = cast(BuildPackages, load_module())

    build.assert_prerequisites(
        ["macos", "windows"], compile_only=False, version_info=PY_3_11, path=str(tmp_path)
    )

def test_assert_prerequisites_reports_all_missing_prerequisites_at_once(
    tmp_path: Path,
) -> None:

    build: BuildPackages = cast(BuildPackages, load_module())

    with pytest.raises(RuntimeError) as error:
        build.assert_prerequisites(
            ["linux"], compile_only=False, version_info=PY_3_10, path=str(tmp_path)
        )

    lines: list[str] = str(error.value).splitlines()
    python_lines: list[str] = [line for line in lines if "3.10.14" in line]
    systemd_lines: list[str] = [line for line in lines if "systemd-analyze" in line]
    assert len(python_lines) == 1
    assert len(systemd_lines) == 1
    assert lines.index(python_lines[0]) < lines.index(systemd_lines[0])
    assert "hashlib.file_digest" in python_lines[0]
    assert "Debian、Ubuntu 自带" in systemd_lines[0]
    assert "--macos" in systemd_lines[0]

def test_assert_prerequisites_compile_only_skips_systemd_analyze_check(
    tmp_path: Path,
) -> None:

    build: BuildPackages = cast(BuildPackages, load_module())

    build.assert_prerequisites(
        ["linux"], compile_only=True, version_info=PY_3_11, path=str(tmp_path)
    )

def test_assert_prerequisites_compile_only_still_rejects_python_below_311(
    tmp_path: Path,
) -> None:

    build: BuildPackages = cast(BuildPackages, load_module())

    with pytest.raises(RuntimeError, match="3.11") as error:
        build.assert_prerequisites(
            ["windows"], compile_only=True, version_info=PY_3_10, path=str(tmp_path)
        )

    message: str = str(error.value)
    assert "3.10.14" in message
    assert "systemd-analyze" not in message

def test_assert_prerequisites_checks_systemd_analyze_when_all_platforms_selected(
    tmp_path: Path,
) -> None:

    build: BuildPackages = cast(BuildPackages, load_module())

    with pytest.raises(RuntimeError, match="systemd-analyze"):
        build.assert_prerequisites(
            list(build.PLATFORMS), compile_only=False, version_info=PY_3_11, path=str(tmp_path)
        )

@pytest.mark.parametrize(
    "version_info", [(3, 11, 0, "final", 0), (3, 12, 7, "final", 0)], ids=["3.11.0", "3.12.7"]
)
def test_assert_prerequisites_passes_when_prerequisites_are_met(
    tmp_path: Path, version_info: PythonVersionInfo
) -> None:

    build: BuildPackages = cast(BuildPackages, load_module())
    bin_dir: Path = tmp_path / "bin"
    bin_dir.mkdir()
    fake_systemd_analyze: Path = bin_dir / "systemd-analyze"
    fake_systemd_analyze.write_bytes(b"")
    fake_systemd_analyze.chmod(0o755)

    build.assert_prerequisites(
        ["linux"], compile_only=False, version_info=version_info, path=str(bin_dir)
    )

def test_main_stops_before_build_when_prerequisites_fail(
    tmp_path: Path, monkeypatch: pytest.MonkeyPatch
) -> None:

    build: BuildPackages = cast(BuildPackages, load_module())
    dist_dir: Path = tmp_path / "dist"
    build_dist_dir: Path = tmp_path / "build-dist"
    dist_dir.mkdir()
    build_dist_dir.mkdir()
    monkeypatch.setattr(build, "DIST_DIR", dist_dir)
    monkeypatch.setattr(build, "BUILD_DIST_DIR", build_dist_dir)
    calls: list[str] = []
    monkeypatch.setattr(build, "compile_platforms", lambda *a, **k: calls.append("compile"))
    monkeypatch.setattr(
        build, "build_selected_platforms", lambda *a, **k: calls.append("build")
    )
    seen: dict[str, object] = {}

    def failing_check(platforms: Sequence[str], *, compile_only: bool) -> None:
        seen["platforms"] = list(platforms)
        seen["compile_only"] = compile_only
        calls.append("prerequisites")
        raise RuntimeError("前提检查没通过（测试假函数）")

    monkeypatch.setattr(build, "assert_prerequisites", failing_check)

    with pytest.raises(RuntimeError):
        build.main(["--version", "0.0.1", "--linux"])

    assert seen == {"platforms": ["linux"], "compile_only": False}
    assert calls == ["prerequisites"]
    assert list(dist_dir.iterdir()) == []
    assert list(build_dist_dir.iterdir()) == []

def test_main_continues_to_build_when_prerequisites_pass(
    monkeypatch: pytest.MonkeyPatch,
) -> None:

    build: BuildPackages = cast(BuildPackages, load_module())
    calls: list[str] = []

    def fake_check(platforms: Sequence[str], *, compile_only: bool) -> None:
        calls.append("prerequisites")

    def fake_compile(
        platforms: Sequence[str], version: str, **_kw: object
    ) -> None:
        calls.append("compile")

    def fake_build(
        selected: Sequence[str], version: str, **_kw: object
    ) -> list[str]:
        calls.append("build")
        return []

    def fake_finalize(selected: Sequence[str], version: str) -> None:
        calls.append("finalize")

    monkeypatch.setattr(build, "assert_prerequisites", fake_check)
    monkeypatch.setattr(build, "compile_platforms", fake_compile)
    monkeypatch.setattr(build, "build_selected_platforms", fake_build)
    monkeypatch.setattr(build, "finalize_outputs", fake_finalize)

    build.main(["--version", "0.0.1", "--linux"])

    assert calls == ["prerequisites", "build", "finalize"]

def test_main_passes_compile_only_flag_to_prerequisites(
    monkeypatch: pytest.MonkeyPatch,
) -> None:

    build: BuildPackages = cast(BuildPackages, load_module())
    calls: list[str] = []
    seen: dict[str, object] = {}

    def fake_check(platforms: Sequence[str], *, compile_only: bool) -> None:
        seen["platforms"] = list(platforms)
        seen["compile_only"] = compile_only
        calls.append("prerequisites")

    def fake_compile(
        platforms: Sequence[str], version: str, **_kw: object
    ) -> None:
        calls.append("compile")

    def fake_build(
        selected: Sequence[str], version: str, **_kw: object
    ) -> list[str]:
        calls.append("build")
        return []

    def fake_finalize(selected: Sequence[str], version: str) -> None:
        calls.append("finalize")

    monkeypatch.setattr(build, "assert_prerequisites", fake_check)
    monkeypatch.setattr(build, "compile_platforms", fake_compile)
    monkeypatch.setattr(build, "build_selected_platforms", fake_build)
    monkeypatch.setattr(build, "finalize_outputs", fake_finalize)

    build.main(["--version", "0.0.1", "--compile-only", "--linux"])

    assert seen["platforms"] == ["linux"]
    assert seen["compile_only"] is True
    assert calls == ["prerequisites", "compile"]

def make_fingerprint_tree(tmp_path: Path) -> tuple[Path, Path]:

    tunnel: Path = tmp_path / "tunnel"
    repo: Path = tmp_path / "repo"
    for directory in (
        tunnel / "packaging" / "icons",
        tunnel / "packaging" / "linux",
        tunnel / "packaging" / "windows",
        tunnel / "packaging" / "macos",
        tunnel / "go-src" / "cmd",
        repo / "brand",
    ):
        directory.mkdir(parents=True)
    (tunnel / "build-packages.py").write_text("# build script\n", encoding="utf-8")
    (tunnel / "msi_reader.py").write_text("# msi reader\n", encoding="utf-8")
    (repo / "envtools.py").write_text("GO_VERSION = \"1.27.3\"\n", encoding="utf-8")
    (tunnel / "packaging" / "icons" / "gen-icons.py").write_text("# icons\n", encoding="utf-8")
    (tunnel / "packaging" / "icons" / "tray-template.svg").write_text("<svg/>", encoding="utf-8")
    (tunnel / "packaging" / "linux" / "base.yaml").write_text("linux: base\n", encoding="utf-8")
    (tunnel / "packaging" / "windows" / "base.yaml").write_text("win: base\n", encoding="utf-8")
    (tunnel / "packaging" / "macos" / "Info.plist").write_text("<plist/>", encoding="utf-8")
    (tunnel / "go-src" / "go.mod").write_text("module x\ngo 1.27.3\n", encoding="utf-8")
    (tunnel / "go-src" / "go.sum").write_text("sum\n", encoding="utf-8")
    (tunnel / "go-src" / "cmd" / "main.go").write_text("package main\n", encoding="utf-8")
    (tunnel / "go-src" / "cmd" / "main_test.go").write_text("package main\n", encoding="utf-8")

    tray_assets: Path = tunnel / "go-src" / "internal" / "tray" / "assets"
    tray_assets.mkdir(parents=True)
    for state in ("green", "yellow", "red"):
        (tray_assets / f"tray-{state}.png").write_bytes(b"tray")
        (tray_assets / f"tray-{state}@2x.png").write_bytes(b"tray2x")
    (repo / "brand" / "kailash-logo-color.svg").write_text("<svg logo/>", encoding="utf-8")
    (repo / "LICENSE").write_text("license text\n", encoding="utf-8")
    return tunnel, repo

def test_platform_fingerprint_is_deterministic(tmp_path: Path) -> None:

    build: BuildPackages = cast(BuildPackages, load_module())
    tunnel, repo = make_fingerprint_tree(tmp_path)

    first: str = build.compute_platform_fingerprint(
        "linux", MAIN_VERSION_UNDER_TEST, tunnel_root=tunnel, repo_root=repo
    )
    second: str = build.compute_platform_fingerprint(
        "linux", MAIN_VERSION_UNDER_TEST, tunnel_root=tunnel, repo_root=repo
    )
    assert first == second
    assert f"version={MAIN_VERSION_UNDER_TEST}" in first
    assert first.splitlines()[-1].startswith("TOTAL  ")

def test_platform_fingerprint_changes_when_envtools_value_changes(
    tmp_path: Path,
) -> None:

    build: BuildPackages = cast(BuildPackages, load_module())
    tunnel, repo = make_fingerprint_tree(tmp_path)
    before: str = build.compute_platform_fingerprint(
        "linux", MAIN_VERSION_UNDER_TEST, tunnel_root=tunnel, repo_root=repo
    )

    envtools_path: Path = repo / "envtools.py"
    envtools_path.write_text('GO_VERSION = "1.28.0"\n', encoding="utf-8")
    after: str = build.compute_platform_fingerprint(
        "linux", MAIN_VERSION_UNDER_TEST, tunnel_root=tunnel, repo_root=repo
    )

    assert before != after

def test_platform_fingerprint_self_mode_excludes_envtools_input(
    tmp_path: Path,
) -> None:

    build: BuildPackages = cast(BuildPackages, load_module())
    tunnel, repo = make_fingerprint_tree(tmp_path)
    before: str = build.compute_platform_fingerprint(
        "linux", MAIN_VERSION_UNDER_TEST, supply_mode="self",
        tunnel_root=tunnel, repo_root=repo,
    )

    envtools_path: Path = repo / "envtools.py"
    envtools_path.write_text('GO_VERSION = "1.28.0"\n', encoding="utf-8")
    after: str = build.compute_platform_fingerprint(
        "linux", MAIN_VERSION_UNDER_TEST, supply_mode="self",
        tunnel_root=tunnel, repo_root=repo,
    )

    assert before == after

def test_platform_fingerprint_changes_when_version_changes(tmp_path: Path) -> None:

    build: BuildPackages = cast(BuildPackages, load_module())
    tunnel, repo = make_fingerprint_tree(tmp_path)

    old: str = build.compute_platform_fingerprint(
        "linux", "0.10.3", tunnel_root=tunnel, repo_root=repo
    )
    new: str = build.compute_platform_fingerprint(
        "linux", "0.10.4", tunnel_root=tunnel, repo_root=repo
    )
    assert old != new

def test_platform_fingerprint_changes_when_commit_changes(tmp_path: Path) -> None:

    build: BuildPackages = cast(BuildPackages, load_module())
    tunnel, repo = make_fingerprint_tree(tmp_path)

    empty: str = build.compute_platform_fingerprint(
        "linux", MAIN_VERSION_UNDER_TEST, commit="", tunnel_root=tunnel, repo_root=repo
    )
    empty_again: str = build.compute_platform_fingerprint(
        "linux", MAIN_VERSION_UNDER_TEST, commit="", tunnel_root=tunnel, repo_root=repo
    )
    other: str = build.compute_platform_fingerprint(
        "linux",
        MAIN_VERSION_UNDER_TEST,
        commit="abc1234",
        tunnel_root=tunnel,
        repo_root=repo,
    )
    assert empty == empty_again
    assert empty != other
    assert "commit=abc1234" in other
    assert "commit=" in empty

def test_platform_fingerprint_license_scoped_to_linux_and_windows(tmp_path: Path) -> None:

    build: BuildPackages = cast(BuildPackages, load_module())
    tunnel, repo = make_fingerprint_tree(tmp_path)
    linux_before: str = build.compute_platform_fingerprint(
        "linux", MAIN_VERSION_UNDER_TEST, tunnel_root=tunnel, repo_root=repo
    )
    macos_before: str = build.compute_platform_fingerprint(
        "macos", MAIN_VERSION_UNDER_TEST, tunnel_root=tunnel, repo_root=repo
    )
    windows_before: str = build.compute_platform_fingerprint(
        "windows", MAIN_VERSION_UNDER_TEST, tunnel_root=tunnel, repo_root=repo
    )

    license_path: Path = repo / "LICENSE"
    license_path.write_text("license text v2\n", encoding="utf-8")

    linux_after: str = build.compute_platform_fingerprint(
        "linux", MAIN_VERSION_UNDER_TEST, tunnel_root=tunnel, repo_root=repo
    )
    macos_after: str = build.compute_platform_fingerprint(
        "macos", MAIN_VERSION_UNDER_TEST, tunnel_root=tunnel, repo_root=repo
    )
    windows_after: str = build.compute_platform_fingerprint(
        "windows", MAIN_VERSION_UNDER_TEST, tunnel_root=tunnel, repo_root=repo
    )
    assert linux_before != linux_after
    assert windows_before != windows_after
    assert macos_before == macos_after

def test_platform_fingerprint_scoped_to_platform_packaging(tmp_path: Path) -> None:

    build: BuildPackages = cast(BuildPackages, load_module())
    tunnel, repo = make_fingerprint_tree(tmp_path)
    linux_before: str = build.compute_platform_fingerprint(
        "linux", MAIN_VERSION_UNDER_TEST, tunnel_root=tunnel, repo_root=repo
    )
    macos_before: str = build.compute_platform_fingerprint(
        "macos", MAIN_VERSION_UNDER_TEST, tunnel_root=tunnel, repo_root=repo
    )

    (tunnel / "packaging" / "linux" / "base.yaml").write_text(
        "linux: base v2\n", encoding="utf-8"
    )
    linux_after: str = build.compute_platform_fingerprint(
        "linux", MAIN_VERSION_UNDER_TEST, tunnel_root=tunnel, repo_root=repo
    )
    macos_after: str = build.compute_platform_fingerprint(
        "macos", MAIN_VERSION_UNDER_TEST, tunnel_root=tunnel, repo_root=repo
    )
    assert linux_before != linux_after
    assert macos_before == macos_after

def test_platform_fingerprint_excludes_tests_and_caches(tmp_path: Path) -> None:

    build: BuildPackages = cast(BuildPackages, load_module())
    tunnel, repo = make_fingerprint_tree(tmp_path)
    before: str = build.compute_platform_fingerprint(
        "linux", MAIN_VERSION_UNDER_TEST, tunnel_root=tunnel, repo_root=repo
    )

    (tunnel / "go-src" / "cmd" / "main_test.go").write_text(
        "package main\n// changed\n", encoding="utf-8"
    )
    pycache: Path = tunnel / "packaging" / "icons" / "__pycache__"
    pycache.mkdir()
    (pycache / "gen-icons.cpython-311.pyc").write_bytes(b"cache")

    after: str = build.compute_platform_fingerprint(
        "linux", MAIN_VERSION_UNDER_TEST, tunnel_root=tunnel, repo_root=repo
    )
    assert before == after

def test_platform_artifact_names_match_design() -> None:

    build: BuildPackages = cast(BuildPackages, load_module())
    version: str = MAIN_VERSION_UNDER_TEST

    assert build.platform_artifact_names("linux", version) == [
        f"kailash-tunnel-client-{version}-linux-amd64.tar.gz",
        f"kailash-tunnel-client-{version}-linux-arm64.tar.gz",
        f"kailash-tunnel-client_{version}_amd64.deb",
        f"kailash-tunnel-client-ui_{version}_amd64.deb",
        f"kailash-tunnel-client_{version}_arm64.deb",
        f"kailash-tunnel-client-ui_{version}_arm64.deb",
    ]
    assert build.platform_artifact_names("windows", version) == [
        f"kailash-tunnel-client-{version}-win-amd64.msi",
        f"kailash-tunnel-client-{version}-win-arm64.msi",
    ]
    assert build.platform_artifact_names("macos", version) == [
        f"kailash-tunnel-client-{version}-macos-amd64.dmg",
        f"kailash-tunnel-client-{version}-macos-arm64.dmg",
    ]
    assert len(build.all_artifact_names(version)) == 10
    with pytest.raises(RuntimeError, match="未知平台"):
        build.platform_artifact_names("freebsd", version)

def make_artifacts(build: BuildPackages, platforms: Sequence[str], version: str, dist: Path) -> None:

    dist.mkdir(parents=True, exist_ok=True)
    for platform in platforms:
        for name in build.platform_artifact_names(platform, version):
            (dist / name).write_bytes(b"fake-artifact")

def test_skip_when_fingerprint_matches_and_all_artifacts_present(
    tmp_path: Path, monkeypatch: pytest.MonkeyPatch
) -> None:

    build: BuildPackages = cast(BuildPackages, load_module())
    dist: Path = tmp_path / "dist"
    make_artifacts(build, ["linux"], MAIN_VERSION_UNDER_TEST, dist)
    fingerprint: str = build.compute_platform_fingerprint("linux", MAIN_VERSION_UNDER_TEST)
    build.fingerprint_file_path("linux", dist).write_text(fingerprint, encoding="utf-8")
    calls: list[str] = []
    monkeypatch.setattr(build, "compile_platforms", lambda *a, **k: calls.append("compile"))
    monkeypatch.setattr(build, "package_platform", lambda *a, **k: calls.append("package"))

    built: list[str] = build.build_selected_platforms(
        ["linux"], MAIN_VERSION_UNDER_TEST, dist_dir=dist
    )

    assert built == []
    assert calls == []

def test_rebuilds_when_one_artifact_missing(
    tmp_path: Path, monkeypatch: pytest.MonkeyPatch
) -> None:

    build: BuildPackages = cast(BuildPackages, load_module())
    dist: Path = tmp_path / "dist"
    make_artifacts(build, ["linux"], MAIN_VERSION_UNDER_TEST, dist)
    fingerprint: str = build.compute_platform_fingerprint("linux", MAIN_VERSION_UNDER_TEST)
    build.fingerprint_file_path("linux", dist).write_text(fingerprint, encoding="utf-8")

    (dist / f"kailash-tunnel-client-ui_{MAIN_VERSION_UNDER_TEST}_arm64.deb").unlink()
    calls: list[str] = []
    monkeypatch.setattr(build, "compile_platforms", lambda *a, **k: calls.append("compile"))
    monkeypatch.setattr(build, "package_platform", lambda *a, **k: calls.append("package"))

    built: list[str] = build.build_selected_platforms(
        ["linux"], MAIN_VERSION_UNDER_TEST, dist_dir=dist
    )

    assert built == ["linux"]
    assert calls == ["compile", "package"]

    assert build.fingerprint_file_path("linux", dist).is_file()

def test_rebuilds_when_fingerprint_file_missing(
    tmp_path: Path, monkeypatch: pytest.MonkeyPatch
) -> None:

    build: BuildPackages = cast(BuildPackages, load_module())
    dist: Path = tmp_path / "dist"
    make_artifacts(build, ["macos"], MAIN_VERSION_UNDER_TEST, dist)
    calls: list[str] = []
    monkeypatch.setattr(build, "compile_platforms", lambda *a, **k: calls.append("compile"))
    monkeypatch.setattr(build, "package_platform", lambda *a, **k: calls.append("package"))

    built: list[str] = build.build_selected_platforms(
        ["macos"], MAIN_VERSION_UNDER_TEST, dist_dir=dist
    )

    assert built == ["macos"]
    assert calls == ["compile", "package"]

def test_finalize_outputs_partial_platform_writes_no_checksums(tmp_path: Path) -> None:

    build: BuildPackages = cast(BuildPackages, load_module())
    dist: Path = tmp_path / "dist"
    make_artifacts(build, ["linux"], MAIN_VERSION_UNDER_TEST, dist)

    build.finalize_outputs(["linux"], MAIN_VERSION_UNDER_TEST, output_dir=dist)

    assert not (dist / build.CHECKSUMS_FILE_NAME).exists()

def test_finalize_outputs_complete_writes_ten_line_checksums(tmp_path: Path) -> None:

    build: BuildPackages = cast(BuildPackages, load_module())
    dist: Path = tmp_path / "dist"
    make_artifacts(build, list(build.PLATFORMS), MAIN_VERSION_UNDER_TEST, dist)

    build.finalize_outputs(list(build.PLATFORMS), MAIN_VERSION_UNDER_TEST, output_dir=dist)

    checksums: Path = dist / build.CHECKSUMS_FILE_NAME
    lines: list[str] = checksums.read_text(encoding="utf-8").splitlines()
    names: list[str] = build.all_artifact_names(MAIN_VERSION_UNDER_TEST)
    assert len(lines) == 10
    for line, name in zip(lines, names):
        digest: str
        filename: str
        digest, separator, filename = line.partition("  ")
        assert separator == "  " and filename == name
        assert re.fullmatch(r"[0-9a-f]{64}", digest) is not None
        assert (
            hashlib.sha256((dist / name).read_bytes()).hexdigest() == digest
        ), f"{name} 的 hash 与文件内容不符"

def test_finalize_outputs_missing_artifact_raises(tmp_path: Path) -> None:

    build: BuildPackages = cast(BuildPackages, load_module())
    dist: Path = tmp_path / "dist"
    make_artifacts(build, ["windows"], MAIN_VERSION_UNDER_TEST, dist)
    (dist / f"kailash-tunnel-client-{MAIN_VERSION_UNDER_TEST}-win-arm64.msi").unlink()

    with pytest.raises(RuntimeError, match="win-arm64.msi"):
        build.finalize_outputs(["windows"], MAIN_VERSION_UNDER_TEST, output_dir=dist)

def test_write_checksums_file_hashes_match_content(tmp_path: Path) -> None:

    build: BuildPackages = cast(BuildPackages, load_module())
    dist: Path = tmp_path / "dist"
    dist.mkdir()
    payloads: dict[str, bytes] = {"a.tar.gz": b"alpha", "b.deb": b"beta"}
    for name, payload in payloads.items():
        (dist / name).write_bytes(payload)

    checksums: Path = build.write_checksums(list(payloads), dist)

    assert checksums == dist / build.CHECKSUMS_FILE_NAME
    for line in checksums.read_text(encoding="utf-8").splitlines():
        digest, _, name = line.partition("  ")
        assert digest == hashlib.sha256(payloads[name]).hexdigest()

def test_selected_platforms_defaults_to_all() -> None:

    build: BuildPackages = cast(BuildPackages, load_module())
    parser: argparse.ArgumentParser = build.make_arg_parser()

    assert build.selected_platforms(parser.parse_args([])) == ["linux", "macos", "windows"]
    assert build.selected_platforms(parser.parse_args(["--linux"])) == ["linux"]
    assert build.selected_platforms(parser.parse_args(["--macos"])) == ["macos"]
    assert build.selected_platforms(parser.parse_args(["--windows"])) == ["windows"]
    assert build.selected_platforms(parser.parse_args(["--windows", "--macos"])) == [
        "macos",
        "windows",
    ]
    assert build.selected_platforms(parser.parse_args(["--linux", "--macos", "--windows"])) == [
        "linux",
        "macos",
        "windows",
    ]

def test_supply_flag_defaults_to_envtools_and_accepts_self() -> None:

    build: BuildPackages = cast(BuildPackages, load_module())
    parser: argparse.ArgumentParser = build.make_arg_parser()

    assert parser.parse_args([]).supply == "envtools"
    assert parser.parse_args(["--supply", "self"]).supply == "self"

    with pytest.raises(SystemExit):
        parser.parse_args(["--supply", "elsewhere"])

def test_compile_platforms_builds_only_selected_platform(
    tmp_path: Path, monkeypatch: pytest.MonkeyPatch, envtools_stub: ModuleType
) -> None:

    build, stage, dist, go_src, downloader, runner = full_compile_setup(tmp_path, monkeypatch, envtools_stub)

    build.compile_platforms(
        ["linux"],
        VERSION_UNDER_TEST,
        stage_dir=stage,
        dist_dir=dist,
        go_src_dir=go_src,
        runner=runner,
        download=downloader,
    )

    gooses: set[str] = {env["GOOS"] for _argv, _cwd, env in runner.go_builds()}
    assert gooses == {"linux"}
    assert len(runner.go_builds()) == 4

    icon_script_calls: list[tuple[list[str], Path, dict[str, str]]] = [
        call for call in runner.calls if len(call[0]) > 1 and call[0][1].endswith("gen-icons.py")
    ]
    assert icon_script_calls == []

MSI_FIXTURES_DIR: Path = Path(__file__).resolve().parent / "fixtures" / "msi"
SAMPLE_MSI_PATH: Path = MSI_FIXTURES_DIR / "sample-win-amd64.msi"

SAMPLE_VERSION: str = "0.0.0"
SAMPLE_ARCH: str = "amd64"

SECTOR_SIZE: int = 512
MINI_SECTOR_SIZE: int = 64

def mutated_sample(tmp_path: Path, old: bytes, new: bytes) -> Path:

    data = bytearray(SAMPLE_MSI_PATH.read_bytes())
    occurrences = data.count(old)
    assert occurrences == 1, f"负例锚点 {old!r} 在样本里出现 {occurrences} 次，应恰好 1 次"
    at = data.find(old)
    assert len(new) == len(old), "原位替换必须等长，否则把后面的内容挤坏"
    data[at : at + len(old)] = new
    path = tmp_path / "mutated.msi"
    path.write_bytes(bytes(data))
    return path

def _sample_database() -> "_msi_reader._MsiDatabase":

    tunnel_dir = BUILD_PACKAGES_PATH.parent
    if str(tunnel_dir) not in sys.path:
        sys.path.insert(0, str(tunnel_dir))
    import msi_reader as _msi_reader

    return _msi_reader._MsiDatabase(SAMPLE_MSI_PATH.read_bytes())

def mutated_sample_in_mini_stream(
    tmp_path: Path,
    database: "_msi_reader._MsiDatabase",
    entry: "_msi_reader._Entry",
    old: bytes,
    new: bytes,
) -> Path:

    data = bytearray(SAMPLE_MSI_PATH.read_bytes())
    stream: bytes = database.cfb.read_stream(entry)
    occurrences = stream.count(old)
    assert occurrences == 1, f"负例锚点 {old!r} 在流里出现 {occurrences} 次，应恰好 1 次"
    at = stream.find(old)
    assert len(new) == len(old), "原位替换必须等长，否则把后面的内容挤坏"
    assert at % MINI_SECTOR_SIZE + len(old) <= MINI_SECTOR_SIZE, "锚点跨迷你扇区边界"
    unit, offset_in_unit = divmod(at, MINI_SECTOR_SIZE)
    chain = database.cfb._read_chain(database.cfb.minifat, entry.start_sector, "流迷你扇区链")
    assert unit < len(chain), f"锚点在迷你扇区 {unit}，链只有 {len(chain)} 个"
    root_chain = database.cfb._read_chain(
        database.cfb.fat, database.cfb.root.start_sector, "迷你流容器扇区链"
    )
    stream_start = chain[unit] * MINI_SECTOR_SIZE
    sector_number = root_chain[stream_start // SECTOR_SIZE]
    file_offset = (sector_number + 1) * SECTOR_SIZE + stream_start % SECTOR_SIZE + offset_in_unit
    assert bytes(data[file_offset : file_offset + len(old)]) == old, (
        "换算出的文件偏移上不是锚点字节（打错位置）"
    )
    data[file_offset : file_offset + len(old)] = new
    path = tmp_path / "mutated.msi"
    path.write_bytes(bytes(data))
    return path

def test_msi_verify_package_accepts_sample(tmp_path: Path) -> None:

    build: BuildPackages = cast(BuildPackages, load_module())
    build.msi_verify_package(
        SAMPLE_MSI_PATH,
        version=SAMPLE_VERSION,
        arch=SAMPLE_ARCH,
        license_path=REPO_ROOT_FOR_TESTS / "LICENSE",
    )

def test_msi_license_summary_derived_from_repo_license() -> None:

    build: BuildPackages = cast(BuildPackages, load_module())
    license_text: str = (REPO_ROOT_FOR_TESTS / "LICENSE").read_text(encoding="utf-8")

    summary: str = build.msi_license_summary(license_text)

    assert summary.startswith("License text copyright (c) 2020 MariaDB Corporation Ab")
    assert "\nParameters\n" in summary

    assert "Licensor: Yiting Qiang\n" in summary
    assert (
        "Licensed Work: kailash Version 0.3.0 or later. The Licensed Work is"
        " (c) 2026 Yiting Qiang.\n" in summary
    )
    assert (
        "Change Date: Four years from the date the Licensed Work is published.\n"
        in summary
    )
    assert "Change License: MPL 2.0\n" in summary

    assert "  " not in summary

    assert "Additional Use Grant" not in summary
    assert "please contact" not in summary
    assert "qiangyt@wxcount.com" not in summary

    assert summary.endswith(
        "The complete text of this license (Business Source License 1.1) "
        "is provided in the LICENSE file installed with this program.\n"
    )

    assert "\nNotice\n" not in summary
    assert "\nTerms\n" not in summary
    assert "AS IS" not in summary

    assert len(summary.splitlines()) == 10
    assert len(summary) < len(license_text) / 2

    assert build.msi_license_summary(license_text) == summary

def test_msi_license_summary_rejects_license_without_anchors() -> None:

    build: BuildPackages = cast(BuildPackages, load_module())

    with pytest.raises(RuntimeError, match="Parameters"):
        build.msi_license_summary("some other license layout\n")

    with pytest.raises(RuntimeError, match="Change License"):
        build.msi_license_summary(
            "License text copyright (c) 2020 X\n"
            "\n"
            "Parameters\n"
            "\n"
            "Licensor:             someone\n"
            "\n"
            "Notice\n"
            "\n"
            "Terms\n"
        )

def test_msi_verify_package_rejects_wrong_file_list(tmp_path: Path) -> None:

    build: BuildPackages = cast(BuildPackages, load_module())
    mutated = mutated_sample(tmp_path, b"LICENSELICENS~1.TXT", b"LICENSXLICENS~1.TXT")
    with pytest.raises(RuntimeError, match="（第 1 项）"):
        build.msi_verify_package(
            mutated,
            version=SAMPLE_VERSION,
            arch=SAMPLE_ARCH,
            license_path=REPO_ROOT_FOR_TESTS / "LICENSE",
        )

def test_msi_verify_package_rejects_altered_license_text(tmp_path: Path) -> None:

    build: BuildPackages = cast(BuildPackages, load_module())
    mutated = mutated_sample(
        tmp_path, b"License text copyright", b"Licence text copyright"
    )
    with pytest.raises(RuntimeError, match="（第 2 项）"):
        build.msi_verify_package(
            mutated,
            version=SAMPLE_VERSION,
            arch=SAMPLE_ARCH,
            license_path=REPO_ROOT_FOR_TESTS / "LICENSE",
        )

def test_msi_verify_package_rejects_license_first_line_newline(tmp_path: Path) -> None:

    build: BuildPackages = cast(BuildPackages, load_module())
    mutated = mutated_sample(
        tmp_path, b"License text copyright", b"\nicense text copyright"
    )
    with pytest.raises(RuntimeError, match="（第 2 项）"):
        build.msi_verify_package(
            mutated,
            version=SAMPLE_VERSION,
            arch=SAMPLE_ARCH,
            license_path=REPO_ROOT_FOR_TESTS / "LICENSE",
        )

def mutated_sample_license_prefix(tmp_path: Path) -> Path:

    tunnel_dir = BUILD_PACKAGES_PATH.parent
    if str(tunnel_dir) not in sys.path:
        sys.path.insert(0, str(tunnel_dir))
    import msi_reader as _msi_reader

    data = bytearray(SAMPLE_MSI_PATH.read_bytes())
    database = _msi_reader._MsiDatabase(bytes(data))
    license_text: str = (REPO_ROOT_FOR_TESTS / "LICENSE").read_text(encoding="utf-8")
    summary_text: str = load_module().msi_license_summary(license_text)
    summary_bytes: bytes = summary_text.encode("utf-8")

    ids = [
        index for index, value in enumerate(database.pool.strings) if value == summary_text
    ]
    assert len(ids) == 1, "许可摘要在字符串池里应恰好一条"
    license_id = ids[0]

    def stream_entry(name: str) -> "_msi_reader._Entry":
        for entry in database.cfb.entries:
            if entry is None:
                continue
            decoded, _is_table = _msi_reader._decode_stream_name(entry.name)
            if decoded == name and entry.kind == 2:
                return entry
        raise AssertionError(f"样本里没有流 {name}")

    string_data = stream_entry("_StringData")
    chain = database.cfb._read_chain(database.cfb.fat, string_data.start_sector, "流扇区链")

    old_parts: list[bytes] = []
    for index, sector_number in enumerate(chain):
        file_off = (sector_number + 1) * 512
        old_parts.append(bytes(data[file_off : file_off + 512]))
        if (index + 1) * 512 >= string_data.size:
            break
    old_content = b"".join(old_parts)[: string_data.size]
    assert old_content.index(summary_bytes) > 0
    insert_at = old_content.index(summary_bytes)
    new_content = old_content[:insert_at] + b"xx " + old_content[insert_at:]
    new_size = string_data.size + len(b"xx ")
    assert len(new_content) <= len(chain) * 512, "流尾扇区余量应放得下 3 字节"
    for index, sector_number in enumerate(chain):
        file_off = (sector_number + 1) * 512
        chunk = new_content[index * 512 : (index + 1) * 512]
        if len(chunk) < 512:

            chunk = chunk + bytes(data[file_off + len(chunk) : file_off + 512])
        data[file_off : file_off + 512] = chunk

    dir_base = (database.cfb.first_dir_sector + 1) * 512
    size_offset = dir_base + string_data.index * 128 + 120
    assert struct.unpack_from("<Q", data, size_offset)[0] == string_data.size
    struct.pack_into("<Q", data, size_offset, new_size)

    string_pool = stream_entry("_StringPool")
    slot_offset = string_pool.start_sector * 64 + 4 + (license_id - 1) * 4
    root_chain = database.cfb._read_chain(
        database.cfb.fat, database.cfb.root.start_sector, "迷你流容器扇区链"
    )
    container_offset = (slot_offset // 64) * 64 + slot_offset % 64
    sector_number = root_chain[container_offset // 512]
    slot_file_offset = (sector_number + 1) * 512 + container_offset % 512
    slot_length, _refs = struct.unpack_from("<HH", data, slot_file_offset)
    assert slot_length == len(summary_bytes)
    struct.pack_into("<H", data, slot_file_offset, slot_length + 3)

    path = tmp_path / "license-prefix.msi"
    path.write_bytes(bytes(data))
    return path

def test_msi_verify_package_rejects_prefix_before_license_first_line(
    tmp_path: Path,
) -> None:

    build: BuildPackages = cast(BuildPackages, load_module())
    mutated = mutated_sample_license_prefix(tmp_path)
    with pytest.raises(RuntimeError, match="（第 2 项）"):
        build.msi_verify_package(
            mutated,
            version=SAMPLE_VERSION,
            arch=SAMPLE_ARCH,
            license_path=REPO_ROOT_FOR_TESTS / "LICENSE",
        )

def test_msi_verify_package_rejects_wrong_word_count(tmp_path: Path) -> None:

    build: BuildPackages = cast(BuildPackages, load_module())
    database = _sample_database()
    mutated = mutated_sample_in_mini_stream(
        tmp_path,
        database,
        database.control_entries["\x05SummaryInformation"],
        b"\x03\x00\x00\x00\x0a\x00\x00\x00",
        b"\x03\x00\x00\x00\x02\x00\x00\x00",
    )
    with pytest.raises(RuntimeError, match="（第 3 项）"):
        build.msi_verify_package(
            mutated,
            version=SAMPLE_VERSION,
            arch=SAMPLE_ARCH,
            license_path=REPO_ROOT_FOR_TESTS / "LICENSE",
        )

VARIANT_LATIN1_PATH: Path = MSI_FIXTURES_DIR / "variants" / "latin1-x64.msi"

ACTION_SCRIPT_FILES: dict[str, str] = {
    "NfpmPreInstall": "preinstall.bat",
    "NfpmPostInstall": "postinstall.bat",
    "NfpmPreRemove": "preremove.bat",
}

def mutated_msi(path: Path, tmp_path: Path, old: bytes, new: bytes) -> Path:

    data = bytearray(path.read_bytes())
    occurrences = data.count(old)
    assert occurrences == 1, f"负例锚点 {old!r} 在 {path.name} 里出现 {occurrences} 次，应恰好 1 次"
    at = data.find(old)
    assert len(new) == len(old), "原位替换必须等长，否则把后面的内容挤坏"
    data[at : at + len(old)] = new
    mutated = tmp_path / f"mutated-{path.name}"
    mutated.write_bytes(bytes(data))
    return mutated

def _table_stream_entry(
    reader: ModuleType, database: "_msi_reader._MsiDatabase", name: str
) -> "_msi_reader._Entry":

    for candidate in database.cfb.root_children():
        decoded, is_table = reader._decode_stream_name(candidate.name)
        if is_table and decoded == name and candidate.kind == 2:
            return candidate
    raise AssertionError(f"样本里没有表流 {name}")

def _rebuild_table_stream(
    database: "_msi_reader._MsiDatabase", table: str, new_row_count: int
) -> bytes:

    columns = database.schema(table)
    stream: bytes = database.table_streams[table]
    row_size = sum(column.cell_size(database.pool.ref_width) for column in columns)
    old_row_count = len(stream) // row_size
    out = bytearray()
    offset = 0
    for column in columns:
        cell_size = column.cell_size(database.pool.ref_width)
        column_bytes = stream[offset : offset + cell_size * old_row_count]
        offset += cell_size * old_row_count
        take: bytes = column_bytes[: cell_size * new_row_count]
        while len(take) < cell_size * new_row_count:
            take = take + column_bytes[:cell_size]
        out.extend(take)
    return bytes(out)

def mutated_sample_registry_extra_row(tmp_path: Path) -> Path:

    tunnel_dir = BUILD_PACKAGES_PATH.parent
    if str(tunnel_dir) not in sys.path:
        sys.path.insert(0, str(tunnel_dir))
    import msi_reader as _msi_reader
    data = bytearray(SAMPLE_MSI_PATH.read_bytes())
    database = _msi_reader._MsiDatabase(bytes(data))
    entry: "_msi_reader._Entry" = _table_stream_entry(_msi_reader, database, "Registry")
    assert entry.size == 12, "Registry 表应恰好一行 12 字节"
    chain = database.cfb._read_chain(database.cfb.minifat, entry.start_sector, "Registry 迷你扇区链")
    assert len(chain) == 1, "Registry 表流应只占一个迷你扇区"
    new_stream: bytes = _rebuild_table_stream(database, "Registry", 2)
    assert len(new_stream) == 24 and len(new_stream) <= len(chain) * 64
    root_chain = database.cfb._read_chain(
        database.cfb.fat, database.cfb.root.start_sector, "迷你流容器扇区链"
    )
    stream_start = chain[0] * 64
    sector_number = root_chain[stream_start // 512]
    file_offset = (sector_number + 1) * 512 + stream_start % 512
    data[file_offset : file_offset + len(new_stream)] = new_stream
    dir_base = (database.cfb.first_dir_sector + 1) * 512
    size_offset = dir_base + entry.index * 128 + 120
    assert struct.unpack_from("<Q", data, size_offset)[0] == entry.size
    struct.pack_into("<Q", data, size_offset, len(new_stream))
    path = tmp_path / "registry-extra-row.msi"
    path.write_bytes(bytes(data))
    return path

def mutated_sample_custom_action_missing_row(tmp_path: Path) -> tuple[Path, str]:

    tunnel_dir = BUILD_PACKAGES_PATH.parent
    if str(tunnel_dir) not in sys.path:
        sys.path.insert(0, str(tunnel_dir))
    import msi_reader as _msi_reader
    data = bytearray(SAMPLE_MSI_PATH.read_bytes())
    database = _msi_reader._MsiDatabase(bytes(data))
    entry: "_msi_reader._Entry" = _table_stream_entry(_msi_reader, database, "CustomAction")
    columns = database.schema("CustomAction")
    row_size = sum(column.cell_size(database.pool.ref_width) for column in columns)
    assert entry.size == 4 * row_size, "CustomAction 表应恰好四行"
    table = _msi_reader.read_table(SAMPLE_MSI_PATH, "CustomAction")
    action_column = table.columns.index("Action")
    missing_action = str(table.rows[-1][action_column])
    chain = database.cfb._read_chain(
        database.cfb.minifat, entry.start_sector, "CustomAction 迷你扇区链"
    )
    assert len(chain) == 1, "CustomAction 表流应只占一个迷你扇区"
    new_stream: bytes = _rebuild_table_stream(database, "CustomAction", 3)
    assert len(new_stream) == entry.size - row_size
    root_chain = database.cfb._read_chain(
        database.cfb.fat, database.cfb.root.start_sector, "迷你流容器扇区链"
    )
    stream_start = chain[0] * 64
    sector_number = root_chain[stream_start // 512]
    file_offset = (sector_number + 1) * 512 + stream_start % 512
    data[file_offset : file_offset + len(new_stream)] = new_stream
    dir_base = (database.cfb.first_dir_sector + 1) * 512
    size_offset = dir_base + entry.index * 128 + 120
    assert struct.unpack_from("<Q", data, size_offset)[0] == entry.size
    struct.pack_into("<Q", data, size_offset, len(new_stream))
    path = tmp_path / "custom-action-missing-row.msi"
    path.write_bytes(bytes(data))
    return path, missing_action

def mutated_sample_custom_action_script(
    tmp_path: Path, action: str, old_fragment: bytes, new_fragment: bytes
) -> tuple[Path, Path]:

    build: BuildPackages = cast(BuildPackages, load_module())
    assert len(old_fragment) == len(new_fragment), "bat 片段替换必须等长"
    tunnel_dir = BUILD_PACKAGES_PATH.parent
    if str(tunnel_dir) not in sys.path:
        sys.path.insert(0, str(tunnel_dir))
    import msi_reader as _msi_reader
    table = _msi_reader.read_table(SAMPLE_MSI_PATH, "CustomAction")
    action_column = table.columns.index("Action")
    target_column = table.columns.index("Target")
    target_text: str | None = None
    for row in table.rows:
        if str(row[action_column]) == action:
            target_text = str(row[target_column])
            break
    assert target_text is not None, f"样本里没有自定义动作 {action}"
    outer_match = re.search(r"-EncodedCommand\s+(\S+)", target_text)
    assert outer_match is not None
    outer: str = outer_match.group(1)
    boot: str = base64.b64decode(outer).decode("utf-16-le")
    inner_match = re.search(r"FromBase64String\('([^']+)'\)", boot)
    assert inner_match is not None
    inner: str = inner_match.group(1)
    script: bytes = base64.b64decode(inner)
    assert script.count(old_fragment) == 1, f"{action} 内嵌脚本里 {old_fragment!r} 应恰好一处"
    new_script: bytes = script.replace(old_fragment, new_fragment)
    new_inner: str = base64.b64encode(new_script).decode("ascii")
    assert len(new_inner) == len(inner), "bat 等长替换后内层 b64 必须等长"
    new_boot: str = boot.replace(inner, new_inner)
    new_outer: str = base64.b64encode(new_boot.encode("utf-16-le")).decode("ascii")
    assert len(new_outer) == len(outer), "引导段等长替换后外层 b64 必须等长"
    data = bytearray(SAMPLE_MSI_PATH.read_bytes())
    needle = outer.encode("ascii")
    assert data.count(needle) == 1, "外层 b64 应在文件字节里恰好一处（Target 池条目）"
    at = data.find(needle)
    data[at : at + len(needle)] = new_outer.encode("ascii")
    path = tmp_path / f"mutated-script-{action}.msi"
    path.write_bytes(bytes(data))
    scripts_dir = tmp_path / f"scripts-{action}"
    scripts_dir.mkdir()
    script_name = ACTION_SCRIPT_FILES[action]
    for bat in sorted(build.MSI_CONFIG_DIR.glob("*.bat")):
        content: bytes = bat.read_bytes()
        if bat.name == script_name:
            content = content.replace(old_fragment, new_fragment)
        (scripts_dir / bat.name).write_bytes(content)
    return path, scripts_dir

def test_msi_verify_package_rejects_altered_license_after_first_line(
    tmp_path: Path,
) -> None:

    build: BuildPackages = cast(BuildPackages, load_module())
    mutated = mutated_sample(
        tmp_path,
        b'"Business Source License" is a trademark of ',
        b'"Business Source Licence" is a trademark of ',
    )
    with pytest.raises(RuntimeError, match="（第 2 项）"):
        build.msi_verify_package(
            mutated,
            version=SAMPLE_VERSION,
            arch=SAMPLE_ARCH,
            license_path=REPO_ROOT_FOR_TESTS / "LICENSE",
        )

def test_msi_verify_package_rejects_machine_install_property(tmp_path: Path) -> None:

    build: BuildPackages = cast(BuildPackages, load_module())
    with pytest.raises(RuntimeError, match="（第 3 项）"):
        build.msi_verify_package(
            VARIANT_LATIN1_PATH,
            version=SAMPLE_VERSION,
            arch=SAMPLE_ARCH,
            license_path=REPO_ROOT_FOR_TESTS / "LICENSE",
        )

def test_msi_verify_package_rejects_property_name_case_variant(tmp_path: Path) -> None:

    build: BuildPackages = cast(BuildPackages, load_module())
    mutated = mutated_msi(VARIANT_LATIN1_PATH, tmp_path, b"ALLUSERS", b"AllUsers")
    with pytest.raises(RuntimeError, match="（第 3 项）"):
        build.msi_verify_package(
            mutated,
            version=SAMPLE_VERSION,
            arch=SAMPLE_ARCH,
            license_path=REPO_ROOT_FOR_TESTS / "LICENSE",
        )

def test_msi_verify_package_rejects_word_count_100(tmp_path: Path) -> None:

    build: BuildPackages = cast(BuildPackages, load_module())
    database = _sample_database()
    mutated = mutated_sample_in_mini_stream(
        tmp_path,
        database,
        database.control_entries["\x05SummaryInformation"],
        b"\x03\x00\x00\x00\x0a\x00\x00\x00",
        b"\x03\x00\x00\x00\x64\x00\x00\x00",
    )
    with pytest.raises(RuntimeError, match="（第 3 项）"):
        build.msi_verify_package(
            mutated,
            version=SAMPLE_VERSION,
            arch=SAMPLE_ARCH,
            license_path=REPO_ROOT_FOR_TESTS / "LICENSE",
        )

def test_msi_verify_package_rejects_component_outside_installfolder(
    tmp_path: Path,
) -> None:

    build: BuildPackages = cast(BuildPackages, load_module())
    mutated = mutated_sample(tmp_path, b"}INSTALLFOLDERreg00", b"}INSTALLFOLDXRreg00")
    with pytest.raises(RuntimeError, match="没有全落 INSTALLFOLDER"):
        build.msi_verify_package(
            mutated,
            version=SAMPLE_VERSION,
            arch=SAMPLE_ARCH,
            license_path=REPO_ROOT_FOR_TESTS / "LICENSE",
        )

def test_msi_verify_package_rejects_wrong_installfolder_defaultdir(
    tmp_path: Path,
) -> None:

    build: BuildPackages = cast(BuildPackages, load_module())
    mutated = mutated_sample(tmp_path, b"Kailash Tunnel Client", b"Kailash Tunnel Xlient")
    with pytest.raises(RuntimeError, match="（第 1 项）"):
        build.msi_verify_package(
            mutated,
            version=SAMPLE_VERSION,
            arch=SAMPLE_ARCH,
            license_path=REPO_ROOT_FOR_TESTS / "LICENSE",
        )

def test_msi_verify_package_rejects_extra_registry_row(tmp_path: Path) -> None:

    build: BuildPackages = cast(BuildPackages, load_module())
    mutated = mutated_sample_registry_extra_row(tmp_path)
    with pytest.raises(RuntimeError, match="（第 6 项）"):
        build.msi_verify_package(
            mutated,
            version=SAMPLE_VERSION,
            arch=SAMPLE_ARCH,
            license_path=REPO_ROOT_FOR_TESTS / "LICENSE",
        )

def test_msi_verify_package_rejects_registry_name_not_install_folder(
    tmp_path: Path,
) -> None:

    build: BuildPackages = cast(BuildPackages, load_module())
    mutated = mutated_sample(
        tmp_path, b"InstallFolder[INSTALLFOLD", b"InstallFoldXR[INSTALLFOLD"
    )
    with pytest.raises(RuntimeError, match="InstallFolder 记录"):
        build.msi_verify_package(
            mutated,
            version=SAMPLE_VERSION,
            arch=SAMPLE_ARCH,
            license_path=REPO_ROOT_FOR_TESTS / "LICENSE",
        )

def test_msi_verify_package_rejects_installfolder_placeholder_in_script(
    tmp_path: Path,
) -> None:

    build: BuildPackages = cast(BuildPackages, load_module())
    mutated, scripts_dir = mutated_sample_custom_action_script(
        tmp_path, "NfpmPreInstall", b"prepare-upgrade", b"[INSTALLFOLDER]"
    )
    with pytest.raises(RuntimeError, match=r"残留 \[INSTALLFOLDER\]"):
        build.msi_verify_package(
            mutated,
            version=SAMPLE_VERSION,
            arch=SAMPLE_ARCH,
            license_path=REPO_ROOT_FOR_TESTS / "LICENSE",
            scripts_dir=scripts_dir,
        )

def test_msi_verify_package_rejects_script_without_hardcoded_path(
    tmp_path: Path,
) -> None:

    build: BuildPackages = cast(BuildPackages, load_module())
    mutated, scripts_dir = mutated_sample_custom_action_script(
        tmp_path, "NfpmPreInstall", b"%LOCALAPPDATA%\\Programs", b"ZLOCALAPPDATAZ\\Programs"
    )
    with pytest.raises(RuntimeError, match="写死的安装路径"):
        build.msi_verify_package(
            mutated,
            version=SAMPLE_VERSION,
            arch=SAMPLE_ARCH,
            license_path=REPO_ROOT_FOR_TESTS / "LICENSE",
            scripts_dir=scripts_dir,
        )

def test_msi_verify_package_rejects_wrong_sequence_condition(tmp_path: Path) -> None:

    build: BuildPackages = cast(BuildPackages, load_module())
    mutated = mutated_sample(
        tmp_path,
        b'REMOVE="ALL" AND NOT UPGRADINGPRODUCTCODE',
        b'RXMOVE="ALL" AND NOT UPGRADINGPRODUCTCODE',
    )
    with pytest.raises(RuntimeError, match="（第 8 项）"):
        build.msi_verify_package(
            mutated,
            version=SAMPLE_VERSION,
            arch=SAMPLE_ARCH,
            license_path=REPO_ROOT_FOR_TESTS / "LICENSE",
        )

def test_msi_verify_package_rejects_missing_custom_action(tmp_path: Path) -> None:

    build: BuildPackages = cast(BuildPackages, load_module())
    mutated, missing_action = mutated_sample_custom_action_missing_row(tmp_path)
    with pytest.raises(RuntimeError, match=f"缺 {missing_action}（第 7 项）"):
        build.msi_verify_package(
            mutated,
            version=SAMPLE_VERSION,
            arch=SAMPLE_ARCH,
            license_path=REPO_ROOT_FOR_TESTS / "LICENSE",
        )

def test_windows_bat_scripts_have_no_standalone_comment_lines() -> None:

    build: BuildPackages = cast(BuildPackages, load_module())
    for bat in sorted(build.MSI_CONFIG_DIR.glob("*.bat")):
        for line_number, line in enumerate(bat.read_text(encoding="utf-8").splitlines(), start=1):
            stripped = line.strip().lower()
            is_comment = stripped == "rem" or stripped.startswith(("rem ", "::"))
            assert not is_comment, (
                f"{bat} 第 {line_number} 行是整行注释：{line!r}。导出引擎会剥 .bat 的"
                "整行 rem/:: 注释行，公开树会与源树字节不一致（八项核对在公开树失败）；"
                "规则说明见 tunnel-client/packaging/windows/base.yaml 头部注释"
            )

def test_windows_bat_scripts_write_installer_log() -> None:

    build: BuildPackages = cast(BuildPackages, load_module())
    golden_strings: tuple[str, ...] = ("installer.log", "2>&1", "exit /b %RC%")
    for bat in sorted(build.MSI_CONFIG_DIR.glob("*.bat")):
        content: bytes = bat.read_bytes()
        assert all(byte < 128 for byte in content), f"{bat} 不是纯 ASCII"
        text: str = content.decode("ascii")
        for golden in golden_strings:
            assert golden in text, f"{bat} 缺安装日志关键串 {golden!r}"

def test_msi_verify_package_rejects_wrong_product_version(tmp_path: Path) -> None:

    build: BuildPackages = cast(BuildPackages, load_module())
    mutated = mutated_sample(tmp_path, b"0.0.0", b"0.0.1")
    with pytest.raises(RuntimeError, match="（第 4 项）"):
        build.msi_verify_package(
            mutated,
            version=SAMPLE_VERSION,
            arch=SAMPLE_ARCH,
            license_path=REPO_ROOT_FOR_TESTS / "LICENSE",
        )

def test_msi_verify_package_rejects_wrong_upgrade_code(tmp_path: Path) -> None:

    build: BuildPackages = cast(BuildPackages, load_module())
    mutated = mutated_sample(
        tmp_path,
        b"UpgradeCode{E3B64705-A5C1-4659-B592-EA820AE2D86B}",
        b"UpgradeCode{E3B64705-A5C1-4659-B592-EA820AE2D86C}",
    )
    with pytest.raises(RuntimeError, match="（第 5 项）"):
        build.msi_verify_package(
            mutated,
            version=SAMPLE_VERSION,
            arch=SAMPLE_ARCH,
            license_path=REPO_ROOT_FOR_TESTS / "LICENSE",
        )

def test_msi_verify_package_rejects_wrong_registry_key(tmp_path: Path) -> None:

    build: BuildPackages = cast(BuildPackages, load_module())
    mutated = mutated_sample(
        tmp_path,
        b"Software\\nFPM\\MSI\\{E3B64705-A5C1-4659-B592-EA820AE2D86B}",
        b"Software\\nFPM\\MSX\\{E3B64705-A5C1-4659-B592-EA820AE2D86B}",
    )
    with pytest.raises(RuntimeError, match="（第 6 项）"):
        build.msi_verify_package(
            mutated,
            version=SAMPLE_VERSION,
            arch=SAMPLE_ARCH,
            license_path=REPO_ROOT_FOR_TESTS / "LICENSE",
        )

def test_msi_verify_package_rejects_altered_custom_action_script(
    tmp_path: Path,
) -> None:

    build: BuildPackages = cast(BuildPackages, load_module())
    data = bytearray(SAMPLE_MSI_PATH.read_bytes())
    outer: bytes | None = None
    for candidate_match in re.finditer(rb"-EncodedCommand ([A-Za-z0-9+/]+={0,2})", bytes(data)):
        candidate = candidate_match.group(1)
        if len(candidate) % 4 == 0 and candidate.endswith(b"="):
            outer = candidate
            break
    assert outer is not None, "样本里没有能干净取出的自定义动作 base64"
    assert data.count(outer) == 1
    boot = base64.b64decode(outer).decode("utf-16-le")
    inner_match = re.search(r"FromBase64String\('([A-Za-z0-9+/]+={0,2})'\)", boot)
    assert inner_match is not None
    inner = inner_match.group(1)
    flipped = ("R" if inner[0] != "R" else "S") + inner[1:]
    assert flipped != inner
    new_boot = boot.replace(inner, flipped, 1)
    new_outer = base64.b64encode(new_boot.encode("utf-16-le"))
    assert len(new_outer) == len(outer)
    at = data.find(outer)
    data[at : at + len(outer)] = new_outer
    mutated = tmp_path / "mutated.msi"
    mutated.write_bytes(bytes(data))

    with pytest.raises(RuntimeError, match="（第 7 项）"):
        build.msi_verify_package(
            mutated,
            version=SAMPLE_VERSION,
            arch=SAMPLE_ARCH,
            license_path=REPO_ROOT_FOR_TESTS / "LICENSE",
        )

def test_msi_verify_package_rejects_wrong_install_sequence(tmp_path: Path) -> None:

    build: BuildPackages = cast(BuildPackages, load_module())
    stored_3999 = struct.pack("<H", 3999 ^ 0x8000)
    stored_3998 = struct.pack("<H", 3998 ^ 0x8000)
    tunnel_dir = BUILD_PACKAGES_PATH.parent
    if str(tunnel_dir) not in sys.path:
        sys.path.insert(0, str(tunnel_dir))
    import msi_reader as _msi_reader

    database = _sample_database()
    mutated = mutated_sample_in_mini_stream(
        tmp_path,
        database,
        _table_stream_entry(_msi_reader, database, "InstallExecuteSequence"),
        stored_3999,
        stored_3998,
    )
    with pytest.raises(RuntimeError, match="（第 8 项）"):
        build.msi_verify_package(
            mutated,
            version=SAMPLE_VERSION,
            arch=SAMPLE_ARCH,
            license_path=REPO_ROOT_FOR_TESTS / "LICENSE",
        )

def test_assert_built_cli_version_compares_version_output(
    tmp_path: Path, monkeypatch: pytest.MonkeyPatch
) -> None:

    build: BuildPackages = cast(BuildPackages, load_module())
    cli_dir: Path = tmp_path / "linux-amd64"
    cli_dir.mkdir()
    (cli_dir / "kailash-tunnel-client").write_bytes(b"fake-elf")
    monkeypatch.setattr(build, "BUILD_DIST_DIR", tmp_path)
    monkeypatch.setattr(build, "host_arch", lambda: "amd64")

    seen_commands: list[list[str]] = []

    def good_capture(argv: Sequence[str], cwd: Path, env: Mapping[str, str]) -> str:
        seen_commands.append([str(item) for item in argv])
        return "0.10.4\n"

    build.assert_built_cli_version(MAIN_VERSION_UNDER_TEST, capture=good_capture)
    assert seen_commands == [[str(cli_dir / "kailash-tunnel-client"), "version"]]

    def stale_capture(argv: Sequence[str], cwd: Path, env: Mapping[str, str]) -> str:
        return "0.0.0-dev\n"

    with pytest.raises(RuntimeError, match="0.10.4"):
        build.assert_built_cli_version(MAIN_VERSION_UNDER_TEST, capture=stale_capture)

    def traced_capture(argv: Sequence[str], cwd: Path, env: Mapping[str, str]) -> str:
        return "0.10.4\ncommit=abc1234\nbuilt=2026-12-15T08:00:00Z\n"

    build.assert_built_cli_version(MAIN_VERSION_UNDER_TEST, capture=traced_capture)

    (cli_dir / "kailash-tunnel-client").unlink()
    with pytest.raises(RuntimeError, match="编译产物"):
        build.assert_built_cli_version(MAIN_VERSION_UNDER_TEST, capture=good_capture)

def test_assert_app_plist_versions_reads_bundles_back(
    tmp_path: Path, monkeypatch: pytest.MonkeyPatch
) -> None:

    build: BuildPackages = cast(BuildPackages, load_module())
    for goarch in ("amd64", "arm64"):
        contents: Path = (
            tmp_path / f"app-darwin-{goarch}" / "Kailash Tunnel Client.app" / "Contents"
        )
        contents.mkdir(parents=True)
        (contents / "Info.plist").write_bytes(
            plistlib.dumps({"CFBundleShortVersionString": MAIN_VERSION_UNDER_TEST})
        )
    monkeypatch.setattr(build, "BUILD_DIST_DIR", tmp_path)

    build.assert_app_plist_versions(MAIN_VERSION_UNDER_TEST)

    stale: Path = (
        tmp_path / "app-darwin-arm64" / "Kailash Tunnel Client.app" / "Contents" / "Info.plist"
    )
    stale.write_bytes(plistlib.dumps({"CFBundleShortVersionString": "0.0.9"}))
    with pytest.raises(RuntimeError, match="CFBundleShortVersionString"):
        build.assert_app_plist_versions(MAIN_VERSION_UNDER_TEST)

    stale.unlink()
    with pytest.raises(RuntimeError, match="找不到"):
        build.assert_app_plist_versions(MAIN_VERSION_UNDER_TEST)

def test_package_platform_linux_asserts_cli_version(
    tmp_path: Path, monkeypatch: pytest.MonkeyPatch
) -> None:

    build: BuildPackages = cast(BuildPackages, load_module())
    dist: Path = tmp_path / "dist"
    tracked: list[str] = []

    def fake_targzs(version: str, *_args: Any, **_kwargs: Any) -> list[Path]:
        tracked.append("targz")
        return []

    def fake_debs(*args: Any, **kwargs: Any) -> list[Path]:
        tracked.append("debs")
        return []

    def failing_cli_assertion(version: str, *args: Any, **kwargs: Any) -> None:
        tracked.append("cli-assert")
        raise RuntimeError(f"version 输出不符：{version}")

    monkeypatch.setattr(build, "package_all_targzs", fake_targzs)
    monkeypatch.setattr(build, "package_all_debs", fake_debs)
    monkeypatch.setattr(build, "assert_built_cli_version", failing_cli_assertion)

    with pytest.raises(RuntimeError, match="version"):
        build.package_platform("linux", MAIN_VERSION_UNDER_TEST, output_dir=dist)

    assert tracked == ["targz", "debs", "cli-assert"]

def test_package_platform_windows_verifies_each_msi(
    tmp_path: Path, monkeypatch: pytest.MonkeyPatch
) -> None:

    build: BuildPackages = cast(BuildPackages, load_module())
    dist: Path = tmp_path / "dist"
    packaged: list[str] = []
    verified: list[tuple[str, str, str, set[str]]] = []

    def fake_msi_package(
        target: Any,
        version: str,
        *,
        output_dir: Path,
        **kwargs: Any,
    ) -> Path:
        packaged.append(target.goarch)
        out: Path = output_dir / build.msi_output_name(version, target.goarch)
        return out

    def fake_verify(msi_path: Path, **kwargs: Any) -> None:
        verified.append(
            (
                msi_path.name,
                kwargs["version"],
                kwargs["arch"],
                set(kwargs.keys()) - {"version", "arch"},
            )
        )

    monkeypatch.setattr(build, "msi_package", fake_msi_package)
    monkeypatch.setattr(build, "msi_verify_package", fake_verify)

    build.package_platform("windows", MAIN_VERSION_UNDER_TEST, output_dir=dist)

    assert packaged == ["amd64", "arm64"]
    assert len(verified) == 2
    for name, version, arch, other_kwargs in verified:
        assert name == build.msi_output_name(version, arch)
        assert version == MAIN_VERSION_UNDER_TEST
        assert arch in ("amd64", "arm64")

        assert other_kwargs == {"license_path"}

def test_package_platform_unknown_platform_raises() -> None:

    build: BuildPackages = cast(BuildPackages, load_module())
    with pytest.raises(RuntimeError, match="未知平台"):
        build.package_platform("freebsd", MAIN_VERSION_UNDER_TEST)
