#
# Copyright (c) 2026 Yiting Qiang
# SPDX-License-Identifier: BUSL-1.1
#

from __future__ import annotations

import argparse
import base64
from datetime import datetime, timezone
import gzip
import hashlib
import importlib.util
import io
import lzma
import os
import platform
import plistlib
import re
import shutil
import struct
import subprocess
import sys
import tarfile
import tempfile
import urllib.request
import zlib
from dataclasses import dataclass
from importlib.machinery import ModuleSpec
from pathlib import Path, PurePosixPath
from types import ModuleType
from typing import TYPE_CHECKING, Any, Callable, Mapping, Sequence

DownloadFunc = Callable[[str, Path], None]

TUNNEL_ROOT: Path = Path(__file__).resolve().parent
REPO_ROOT: Path = TUNNEL_ROOT.parent

sys.path.insert(0, str(REPO_ROOT))

STAGE_DIR: Path = TUNNEL_ROOT / "stage"
BUILD_DIST_DIR: Path = TUNNEL_ROOT / "dist" / "build"

DIST_DIR: Path = TUNNEL_ROOT / "dist"
GO_SRC_DIR: Path = TUNNEL_ROOT / "go-src"

MAVEN_CONFIG_PATH: Path = REPO_ROOT / ".mvn" / "maven.config"
BRAND_LOGO_PATH: Path = REPO_ROOT / "brand" / "kailash-logo-color.svg"
LICENSE_PATH: Path = REPO_ROOT / "LICENSE"

CHISEL_FORK_VERSION: str = "1.12.0-wx.2"
CHISEL_FORK_DARWIN_AMD64_SHA256: str = "4c81d087bd1e302289a9a915068bfc9bf1b8f7e6ad3529a4ee53b740b60414f3"
CHISEL_FORK_DARWIN_ARM64_SHA256: str = "e9fe352c2459252b3a527ec45432c5bdceeaa9512f7b2b63bc3d16cdb7920cd3"
CHISEL_FORK_LINUX_AMD64_SHA256: str = "1b434bf35f2bec1fe7e3533e57c65b4e75373f8b5dd8c489929fe59b05e83f87"
CHISEL_FORK_LINUX_ARM64_SHA256: str = "9e83808029d9ac72182a80a041a0ad9063ec384899d131450f06a4a5577ea4ec"
CHISEL_FORK_WINDOWS_AMD64_SHA256: str = "e14d3fb6543e0f4464db38a2de62b28c58d5206a28edfa579c9bd435543bef1c"
CHISEL_FORK_WINDOWS_ARM64_SHA256: str = "1f01c18c8a0250ba806d10d2841c827942efa18f252a071d55148214101def4b"

CHISEL_FORK_SHA256: Mapping[str, str] = {
    "linux-amd64": CHISEL_FORK_LINUX_AMD64_SHA256,
    "linux-arm64": CHISEL_FORK_LINUX_ARM64_SHA256,
    "darwin-amd64": CHISEL_FORK_DARWIN_AMD64_SHA256,
    "darwin-arm64": CHISEL_FORK_DARWIN_ARM64_SHA256,
    "windows-amd64": CHISEL_FORK_WINDOWS_AMD64_SHA256,
    "windows-arm64": CHISEL_FORK_WINDOWS_ARM64_SHA256,
}

CHISEL_URL_TEMPLATE: str = (
    "https://github.com/billgone/chisel/releases/download/v{version}/chisel_{goos}_{goarch}{suffix}"
)

GO_LINUX_AMD64_SHA256: str = "65efbc80fdc1fa2cd2631cad5b481777a68e8725f34e89f50fc6ac714e379b40"
GO_LINUX_ARM64_SHA256: str = "a06e99309dbcbdca1a8ccd2282c3ee146e55930886e26b4f1193269587165f49"
NFPM_VERSION: str = "2.49.2"
NFPM_LINUX_AMD64_SHA256: str = "494554fc9105c0bcea5c5e8e6cb9b4ac155ff5b22f27501c9e9e8d8803ca1c15"
NFPM_LINUX_ARM64_SHA256: str = "c8fbda66464c76d0dff238ac6edbca5d818c14b333a10611f7dd9a492b7cefde"
ZAPP_VERSION: str = "1.7.1"
ZAPP_LINUX_AMD64_SHA256: str = "7ddd2945ed0ad6ac7822796a516daa3df8b4b76fdfa3dc1ad17d7f610796d7ef"
ZAPP_LINUX_ARM64_SHA256: str = "4f01023684d4978fbf37df4eed42cb9af56cfdef733d61c056de8ac0637db3c3"
RSRC_VERSION: str = "0.10.2"
RSRC_LINUX_AMD64_SHA256: str = "ea59e9354a8e2adabebb3a46389324df63f48fc3a575e4cfdc7cee753e8cdd28"
RSRC_LINUX_ARM64_SHA256: str = "0019dfc4b32d63c1392aa264aed2253c1e0c2fb09216f8e2cc269bbfb8bb49b5"

GO_MOD_DIRECTIVE_RE: re.Pattern[str] = re.compile(r"^go (\d+\.\d+(?:\.\d+)?)", re.MULTILINE)

SUPPLY_MODES: frozenset[str] = frozenset({"envtools", "self"})

GO_URL_TEMPLATE: str = "https://go.dev/dl/go{version}.linux-{arch}.tar.gz"
NFPM_URL_TEMPLATE: str = (
    "https://github.com/goreleaser/nfpm/releases/download/v{version}/"
    "nfpm_{version}_Linux_{asset_arch}.tar.gz"
)
ZAPP_URL_TEMPLATE: str = (
    "https://github.com/ironpark/zapp/releases/download/v{version}/zapp_Linux_{asset_arch}.tar.gz"
)
RSRC_URL_TEMPLATE: str = "https://github.com/akavel/rsrc/releases/download/v{version}/rsrc_linux_{arch}"

NFPM_ASSET_ARCH: Mapping[str, str] = {"amd64": "x86_64", "arm64": "arm64"}
ZAPP_ASSET_ARCH: Mapping[str, str] = {"amd64": "x86_64", "arm64": "arm64"}

NFPM_BINARY_NAME: str = "nfpm"

GO_LINUX_SHA256: Mapping[str, str] = {
    "amd64": GO_LINUX_AMD64_SHA256,
    "arm64": GO_LINUX_ARM64_SHA256,
}

def pinned_go_version() -> str:

    go_mod: Path = GO_SRC_DIR / "go.mod"
    if not go_mod.is_file():
        raise RuntimeError(
            f"go.mod 不存在：{go_mod}——self 供给模式的 go 工具链版本真源在"
            "它的 go 指令行（go 版本无钉值常量，坏了的树不要猜版本）"
        )
    text: str = go_mod.read_text(encoding="utf-8")
    match: re.Match[str] | None = GO_MOD_DIRECTIVE_RE.search(text)
    if match is None:
        raise RuntimeError(
            f"{go_mod} 里没有 go 指令行（形如「go 1.27.3」）；读到的内容摘要：{text[:200]!r}"
        )
    return match.group(1)

ICON_FILE_NAME: str = "kailash-tunnel-client.ico"

TRAY_ICON_STATES: tuple[str, ...] = ("green", "yellow", "red")
TRAY_ICON_SUFFIXES: tuple[str, ...] = ("", "@2x")
APP_ICON_SIZES: tuple[int, ...] = (16, 24, 32, 48, 64, 128, 256)
TRAY_ASSETS_DIR: Path = TUNNEL_ROOT / "go-src" / "internal" / "tray" / "assets"
ICON_DIST_DIR: Path = TUNNEL_ROOT / "packaging" / "icons" / "prebuilt"

COFF_MACHINE_NUMBERS: dict[str, int] = {"amd64": 0x8664, "arm64": 0xAA64}

@dataclass(frozen=True)
class BuildTarget:

    goos: str
    goarch: str

    @property
    def dir_name(self) -> str:

        return f"{self.goos}-{self.goarch}"

    @property
    def exe_suffix(self) -> str:

        return ".exe" if self.goos == "windows" else ""

    @property
    def is_windows(self) -> bool:

        return self.goos == "windows"

TARGETS: tuple[BuildTarget, ...] = (
    BuildTarget(goos="linux", goarch="amd64"),
    BuildTarget(goos="linux", goarch="arm64"),
    BuildTarget(goos="darwin", goarch="amd64"),
    BuildTarget(goos="darwin", goarch="arm64"),
    BuildTarget(goos="windows", goarch="amd64"),
    BuildTarget(goos="windows", goarch="arm64"),
)

PLATFORMS: tuple[str, ...] = ("linux", "macos", "windows")

CommandRunner = Callable[[Sequence[str], Path, Mapping[str, str]], None]

def _file_sha256(path: Path) -> str:

    with path.open("rb") as source:
        return hashlib.file_digest(source, "sha256").hexdigest()

def download_url(url: str, destination: Path) -> None:

    request: urllib.request.Request = urllib.request.Request(url, headers={"User-Agent": "kailash-build"})
    with urllib.request.urlopen(request, timeout=60) as response, destination.open("wb") as target:
        shutil.copyfileobj(response, target)

def _validate_download_name(name: str) -> None:

    if not name or name in {".", ".."} or any(character in name for character in ("/", "\\", ":", "\x00")):
        raise ValueError(f"下载 name 必须是普通文件名，不能包含路径：{name!r}")

def fetch(
    name: str,
    url: str,
    sha256: str,
    stage_dir: Path,
    *,
    download: DownloadFunc = download_url,
) -> Path:

    _validate_download_name(name)
    stage_dir.mkdir(parents=True, exist_ok=True)
    target: Path = stage_dir / name

    if target.is_file():
        actual: str = _file_sha256(target)
        if actual == sha256:
            return target
        target.unlink()

    descriptor: int
    temporary_name: str
    descriptor, temporary_name = tempfile.mkstemp(prefix=f".{name}.", suffix=".tmp", dir=stage_dir)
    os.close(descriptor)
    temporary: Path = Path(temporary_name)
    try:
        try:
            download(url, temporary)
        except Exception as error:
            raise RuntimeError(
                f"下载工具 {name} 失败：url={url}，期望 sha256={sha256}，原因={error}"
            ) from error

        actual = _file_sha256(temporary)
        if actual != sha256:
            raise RuntimeError(
                f"工具 {name} 校验失败：url={url}，期望 sha256={sha256}，实际 sha256={actual}"
            )
        temporary.replace(target)
        return target
    finally:
        temporary.unlink(missing_ok=True)

def host_arch() -> str:

    machine: str = platform.machine().lower()
    aliases: dict[str, str] = {
        "x86_64": "amd64",
        "amd64": "amd64",
        "aarch64": "arm64",
        "arm64": "arm64",
    }
    if machine not in aliases:
        raise RuntimeError(f"不支持的构建机架构：{platform.machine()}")
    return aliases[machine]

def chisel_spec(target: BuildTarget) -> tuple[str, str, str]:

    suffix: str = target.exe_suffix
    cache_name: str = f"chisel-{CHISEL_FORK_VERSION}-{target.dir_name}"
    url: str = CHISEL_URL_TEMPLATE.format(
        version=CHISEL_FORK_VERSION, goos=target.goos, goarch=target.goarch, suffix=suffix
    )
    sha_value: str = CHISEL_FORK_SHA256[f"{target.goos}-{target.goarch}"]
    return cache_name, url, sha_value

def install_chisel(
    target: BuildTarget,
    stage_dir: Path,
    out_dir: Path,
    *,
    download: DownloadFunc = download_url,
) -> Path:

    cache_name, url, sha256 = chisel_spec(target)
    cached: Path = fetch(cache_name, url, sha256, stage_dir, download=download)
    out_dir.mkdir(parents=True, exist_ok=True)
    destination: Path = out_dir / f"chisel{target.exe_suffix}"
    shutil.copyfile(cached, destination)
    destination.chmod(0o755)
    return destination

def _extract_tar_members(archive: Path, destination: Path) -> None:

    with tarfile.open(archive, "r:gz") as tar:
        members: list[tarfile.TarInfo] = tar.getmembers()
        for member in members:
            _reject_unsafe_member_name(member.name, archive)
            if member.issym():
                raise RuntimeError(f"{archive} 包含符号链接成员{member.name}")
            _reject_special_member_type(member, archive)
        tar.extractall(destination, members=members)

def _ensure_go_toolchain(stage_dir: Path, *, download: DownloadFunc = download_url) -> Path:

    version: str = pinned_go_version()
    arch: str = host_arch()
    cache_name: str = f"go{version}-linux-{arch}.tar.gz"
    url: str = GO_URL_TEMPLATE.format(version=version, arch=arch)
    archive: Path = fetch(cache_name, url, GO_LINUX_SHA256[arch], stage_dir, download=download)

    extract_dir: Path = stage_dir / f"go-toolchain-go{version}"
    go_bin: Path = extract_dir / "go" / "bin" / "go"
    if go_bin.is_file():
        return go_bin

    temporary_dir: Path = stage_dir / f".go-toolchain-go{version}.tmp"
    if temporary_dir.exists():
        shutil.rmtree(temporary_dir)
    temporary_dir.mkdir(parents=True)
    try:
        _extract_tar_members(archive, temporary_dir)
        extracted_bin: Path = temporary_dir / "go" / "bin" / "go"
        if not extracted_bin.is_file():
            raise RuntimeError(f"go 工具链解压后找不到 go 二进制：{extracted_bin}")
        extracted_bin.chmod(0o755)
        temporary_dir.rename(extract_dir)
    finally:
        if temporary_dir.exists():
            shutil.rmtree(temporary_dir, ignore_errors=True)
    return go_bin

def _ensure_nfpm(stage_dir: Path, *, download: DownloadFunc = download_url) -> Path:

    arch: str = host_arch()
    cache_name: str = f"nfpm-{NFPM_VERSION}-linux-{arch}.tar.gz"
    url: str = NFPM_URL_TEMPLATE.format(version=NFPM_VERSION, asset_arch=NFPM_ASSET_ARCH[arch])
    sha_value: str = NFPM_LINUX_AMD64_SHA256 if arch == "amd64" else NFPM_LINUX_ARM64_SHA256
    archive: Path = fetch(cache_name, url, sha_value, stage_dir, download=download)

    extract_dir: Path = stage_dir / f"nfpm-{NFPM_VERSION}-linux-{arch}"
    nfpm_bin: Path = extract_dir / NFPM_BINARY_NAME
    if nfpm_bin.is_file():
        return nfpm_bin

    temporary_dir: Path = stage_dir / f".nfpm-{NFPM_VERSION}-linux-{arch}.tmp"
    if temporary_dir.exists():
        shutil.rmtree(temporary_dir)
    temporary_dir.mkdir(parents=True)
    try:
        _extract_tar_members(archive, temporary_dir)
        extracted_bin: Path = temporary_dir / NFPM_BINARY_NAME
        if not extracted_bin.is_file():
            raise RuntimeError(f"nfpm 归档解压后找不到 {NFPM_BINARY_NAME} 二进制：{archive}")
        extracted_bin.chmod(0o755)
        temporary_dir.rename(extract_dir)
    finally:
        if temporary_dir.exists():
            shutil.rmtree(temporary_dir, ignore_errors=True)
    return nfpm_bin

def _ensure_zapp(stage_dir: Path, *, download: DownloadFunc = download_url) -> Path:

    arch: str = host_arch()
    cache_name: str = f"zapp-{ZAPP_VERSION}-linux-{ZAPP_ASSET_ARCH[arch]}.tar.gz"
    url: str = ZAPP_URL_TEMPLATE.format(version=ZAPP_VERSION, asset_arch=ZAPP_ASSET_ARCH[arch])
    sha_value: str = ZAPP_LINUX_AMD64_SHA256 if arch == "amd64" else ZAPP_LINUX_ARM64_SHA256
    archive: Path = fetch(cache_name, url, sha_value, stage_dir, download=download)

    extract_dir: Path = stage_dir / f"zapp-toolchain-{ZAPP_VERSION}"
    zapp_bin: Path = extract_dir / "zapp"
    if zapp_bin.is_file():
        return zapp_bin

    temporary_dir: Path = stage_dir / f".zapp-toolchain-{ZAPP_VERSION}.tmp"
    if temporary_dir.exists():
        shutil.rmtree(temporary_dir)
    temporary_dir.mkdir(parents=True)
    try:
        _extract_tar_members(archive, temporary_dir)
        extracted_bin: Path = temporary_dir / "zapp"
        if not extracted_bin.is_file():
            raise RuntimeError(f"zapp 压缩包解压后找不到 zapp 二进制：{extract_dir}")
        extracted_bin.chmod(0o755)
        temporary_dir.rename(extract_dir)
    finally:
        if temporary_dir.exists():
            shutil.rmtree(temporary_dir, ignore_errors=True)
    return zapp_bin

def _ensure_rsrc(stage_dir: Path, *, download: DownloadFunc = download_url) -> Path:

    arch: str = host_arch()
    cache_name: str = f"rsrc-{RSRC_VERSION}-linux-{arch}"
    url: str = RSRC_URL_TEMPLATE.format(version=RSRC_VERSION, arch=arch)
    sha_value: str = RSRC_LINUX_AMD64_SHA256 if arch == "amd64" else RSRC_LINUX_ARM64_SHA256
    binary: Path = fetch(cache_name, url, sha_value, stage_dir, download=download)
    binary.chmod(0o755)
    return binary

class ToolSupply:

    def __init__(
        self,
        mode: str,
        *,
        stage_dir: Path = STAGE_DIR,
        download: DownloadFunc = download_url,
    ) -> None:

        if mode not in SUPPLY_MODES:
            raise ValueError(f"未知供给模式 {mode!r}（已知：{', '.join(sorted(SUPPLY_MODES))}）")
        self.mode: str = mode
        self.stage_dir: Path = stage_dir
        self.download: DownloadFunc = download

    def go_bin(self) -> Path:

        if self.mode == "envtools":
            import envtools

            return envtools.go_root() / "bin" / "go"
        return _ensure_go_toolchain(self.stage_dir, download=self.download)

    def nfpm_bin(self) -> Path:

        if self.mode == "envtools":
            import envtools

            return envtools.nfpm_bin()
        return _ensure_nfpm(self.stage_dir, download=self.download)

    def zapp_bin(self) -> Path:

        if self.mode == "envtools":
            import envtools

            return envtools.zapp_bin()
        return _ensure_zapp(self.stage_dir, download=self.download)

    def rsrc_bin(self) -> Path:

        if self.mode == "envtools":
            import envtools

            return envtools.rsrc_bin()
        return _ensure_rsrc(self.stage_dir, download=self.download)

def _resolve_supply(supply: ToolSupply | None) -> ToolSupply:

    return supply if supply is not None else ToolSupply("envtools")

def _reject_unsafe_member_name(member_name: str, archive: Path) -> None:

    parts: tuple[str, ...] = PurePosixPath(member_name).parts
    if member_name.startswith("/") or ".." in parts:
        raise RuntimeError(f"{archive} 包含越出解压目录的成员：{member_name}")

def _reject_special_member_type(member: tarfile.TarInfo, archive: Path) -> None:

    if member.islnk() or member.isdev() or member.isfifo():
        raise RuntimeError(f"{archive} 包含硬链接/设备/先进先出成员：{member.name}")

def run_command(argv: Sequence[str], cwd: Path, env: Mapping[str, str]) -> None:

    result: subprocess.CompletedProcess[str] = subprocess.run(
        list(argv), cwd=cwd, env=dict(env), capture_output=True, text=True, check=False
    )
    if result.returncode != 0:
        raise RuntimeError(
            f"命令失败（退出码 {result.returncode}）：{' '.join(argv)}\n"
            f"cwd={cwd}\nstdout={result.stdout}\nstderr={result.stderr}"
        )

def syso_machine(data: bytes) -> int:

    if len(data) < 2:
        raise ValueError(f"不是 COFF 目标文件（只有 {len(data)} 字节）")
    return int(struct.unpack_from("<H", data)[0])

def generate_windows_syso(
    goarch: str,
    dist_dir: Path,
    *,
    supply: ToolSupply | None = None,
    runner: CommandRunner = run_command,
) -> Path:

    icon_path: Path = ICON_DIST_DIR / ICON_FILE_NAME
    if not icon_path.is_file():
        raise RuntimeError(
            f"找不到 {icon_path}；图标产物已入库，缺它说明源仓未生成/未提交"
        )
    rsrc_bin: Path = _resolve_supply(supply).rsrc_bin()
    syso_path: Path = dist_dir / f"resources_windows_{goarch}.syso"
    runner(
        [str(rsrc_bin), "-arch", goarch, "-ico", str(icon_path), "-o", str(syso_path)],
        dist_dir,
        dict(os.environ),
    )
    machine: int = syso_machine(syso_path.read_bytes())
    expected: int = COFF_MACHINE_NUMBERS[goarch]
    if machine != expected:
        raise RuntimeError(
            f".syso 的 machine 字段 0x{machine:04x} 和目标架构 {goarch}（0x{expected:04x}）"
            f"不一致：{syso_path}"
        )
    return syso_path

def _place_syso(syso_path: Path, package_dir: Path, goarch: str) -> Path:

    package_dir.mkdir(parents=True, exist_ok=True)
    placed: Path = package_dir / f"rsrc_windows_{goarch}.syso"
    shutil.copyfile(syso_path, placed)
    return placed

def build_stamp_now(now: datetime | None = None) -> str:

    moment: datetime = now if now is not None else datetime.now(timezone.utc)
    return moment.strftime("%Y-%m-%dT%H:%M:%SZ")

def go_build_command(
    go_bin: Path,
    target: BuildTarget,
    package: str,
    output: Path,
    version: str,
    *,
    windowsgui: bool,
    commit: str = "",
    build_stamp: str = "",
) -> list[str]:

    ldflags: str = (
        f"-X main.version={version}"
        f" -X main.commit={commit}"
        f" -X main.buildStamp={build_stamp}"
    )
    if windowsgui:

        ldflags = "-H windowsgui " + ldflags
    return [
        str(go_bin),
        "build",
        "-ldflags",
        ldflags,
        "-o",
        str(output),
        package,
    ]

def go_build_env(target: BuildTarget) -> dict[str, str]:

    env: dict[str, str] = dict(os.environ)
    env["CGO_ENABLED"] = "0"
    env["GOOS"] = target.goos
    env["GOARCH"] = target.goarch
    return env

def committed_icon_paths() -> tuple[Path, ...]:

    tray: tuple[Path, ...] = tuple(
        TRAY_ASSETS_DIR / f"tray-{state}{suffix}.png"
        for state in TRAY_ICON_STATES
        for suffix in TRAY_ICON_SUFFIXES
    )
    hicolor: tuple[Path, ...] = tuple(
        ICON_DIST_DIR / "hicolor" / f"{size}x{size}" / "apps" / "kailash-tunnel-client.png"
        for size in APP_ICON_SIZES
    )
    return tray + hicolor + (
        ICON_DIST_DIR / ICON_FILE_NAME,
        ICON_DIST_DIR / "kailash-tunnel-client.icns",
    )

def verify_committed_icons() -> None:

    missing: list[Path] = [path for path in committed_icon_paths() if not path.is_file()]
    if missing:
        raise RuntimeError(
            f"入库图标缺件：{', '.join(str(path) for path in missing)}——"
            "图标产物已入库（gen-icons.py 生成、随 git 提交），缺件说明源仓"
            "未生成/未提交；在源仓跑 check.py 的 go-icons-generate 步"
            "（或 envtools 供给后跑 gen-icons.py）重新生成并提交入库"
        )

def compile_target(
    target: BuildTarget,
    version: str,
    go_bin: Path,
    go_src_dir: Path,
    dist_dir: Path,
    stage_dir: Path,
    *,
    commit: str = "",
    build_stamp: str = "",
    supply: ToolSupply | None = None,
    runner: CommandRunner = run_command,
    download: DownloadFunc = download_url,
) -> None:

    out_dir: Path = dist_dir / target.dir_name
    out_dir.mkdir(parents=True, exist_ok=True)

    install_chisel(target, stage_dir, out_dir, download=download)

    def go_build(package: str, output: Path, *, windowsgui: bool) -> None:

        argv: list[str] = go_build_command(
            go_bin,
            target,
            package,
            output,
            version,
            windowsgui=windowsgui,
            commit=commit,
            build_stamp=build_stamp,
        )
        runner(argv, go_src_dir, go_build_env(target))

    placed_syso: list[Path] = []
    try:
        if target.is_windows:
            syso_path: Path = generate_windows_syso(
                target.goarch, dist_dir, supply=supply, runner=runner
            )
            cli_package_dir: Path = go_src_dir / "cmd" / "kailash-tunnel-client"
            ui_package_dir: Path = go_src_dir / "cmd" / "kailash-tunnel-client-ui"
            placed_syso.append(_place_syso(syso_path, cli_package_dir, target.goarch))
            go_build(
                "./cmd/kailash-tunnel-client", out_dir / "kailash-tunnel-client.exe", windowsgui=False
            )
            go_build(
                "./cmd/kailash-tunnel-client", out_dir / "kailash-tunnel-clientw.exe", windowsgui=True
            )
            placed_syso.append(_place_syso(syso_path, ui_package_dir, target.goarch))
            go_build(
                "./cmd/kailash-tunnel-client-ui",
                out_dir / "kailash-tunnel-client-ui.exe",
                windowsgui=True,
            )
        else:
            go_build(
                "./cmd/kailash-tunnel-client",
                out_dir / f"kailash-tunnel-client{target.exe_suffix}",
                windowsgui=False,
            )
            go_build(
                "./cmd/kailash-tunnel-client-ui",
                out_dir / f"kailash-tunnel-client-ui{target.exe_suffix}",
                windowsgui=False,
            )
    finally:

        for path in placed_syso:
            path.unlink(missing_ok=True)

def target_platform(target: BuildTarget) -> str:

    if target.goos == "darwin":
        return "macos"
    return target.goos

def compile_platforms(
    platforms: Sequence[str],
    version: str,
    *,
    commit: str = "",
    build_stamp: str | None = None,
    supply: ToolSupply | None = None,
    stage_dir: Path = STAGE_DIR,
    dist_dir: Path = BUILD_DIST_DIR,
    go_src_dir: Path = GO_SRC_DIR,
    runner: CommandRunner = run_command,
    download: DownloadFunc = download_url,
) -> None:

    stamp: str = build_stamp if build_stamp is not None else build_stamp_now()
    verify_committed_icons()
    resolved_supply: ToolSupply = _resolve_supply(supply)
    go_bin: Path = resolved_supply.go_bin()
    wanted: frozenset[str] = frozenset(platforms)
    for target in TARGETS:
        if target_platform(target) not in wanted:
            continue
        compile_target(
            target,
            version,
            go_bin,
            go_src_dir,
            dist_dir,
            stage_dir,
            commit=commit,
            build_stamp=stamp,
            supply=resolved_supply,
            runner=runner,
            download=download,
        )

def compile_all(
    version: str,
    *,
    commit: str = "",
    build_stamp: str | None = None,
    supply: ToolSupply | None = None,
    stage_dir: Path = STAGE_DIR,
    dist_dir: Path = BUILD_DIST_DIR,
    go_src_dir: Path = GO_SRC_DIR,
    runner: CommandRunner = run_command,
    download: DownloadFunc = download_url,
) -> None:

    compile_platforms(
        PLATFORMS,
        version,
        commit=commit,
        build_stamp=build_stamp,
        supply=supply,
        stage_dir=stage_dir,
        dist_dir=dist_dir,
        go_src_dir=go_src_dir,
        runner=runner,
        download=download,
    )

MACOS_APP_DIR_NAME: str = "Kailash Tunnel Client.app"

MACOS_CONTENTS_DIR_NAME: str = "Contents"
MACOS_MACOS_DIR_NAME: str = "MacOS"
MACOS_RESOURCES_DIR_NAME: str = "Resources"
MACOS_CLI_BIN_NAME: str = "kailash-tunnel-client"
MACOS_TRAY_BIN_NAME: str = "kailash-tunnel-client-ui"
MACOS_CHISEL_BIN_NAME: str = "chisel"
MACOS_EXECUTABLE_NAMES: tuple[str, ...] = (
    MACOS_CLI_BIN_NAME,
    MACOS_TRAY_BIN_NAME,
    MACOS_CHISEL_BIN_NAME,
)
MACOS_ICON_FILE_NAME: str = "kailash-tunnel-client.icns"
MACOS_INFO_PLIST_TEMPLATE: Path = TUNNEL_ROOT / "packaging" / "macos" / "Info.plist"

MACOS_MIN_SYSTEM_VERSION: str = "13.0"

VERSION_PLACEHOLDER: str = "{{VERSION}}"
MIN_MACOS_PLACEHOLDER: str = "{{MIN_MACOS}}"

def render_info_plist(template_path: Path, version: str, min_macos: str) -> str:

    text: str = template_path.read_text(encoding="utf-8")
    for placeholder, value in (
        (VERSION_PLACEHOLDER, version),
        (MIN_MACOS_PLACEHOLDER, min_macos),
    ):
        if placeholder not in text:
            raise RuntimeError(f"Info.plist 模板 {template_path} 缺少占位符 {placeholder}")
        text = text.replace(placeholder, value)
    if "{{" in text:
        raise RuntimeError(f"Info.plist 渲染后仍有未替换的占位符：{template_path}")
    return text

def _assert_no_bundle_signature(app_path: Path) -> None:

    seal: Path = app_path / MACOS_CONTENTS_DIR_NAME / "_CodeSignature"
    if seal.exists():
        raise RuntimeError(
            f"应用包里出现了整包签名封印 {seal}；设计 §9.4 明确应用包不签名"
            f"（三个可执行文件自带 ad hoc 签名，见 go.dev 与 fork release）"
        )

def assemble_macos_app(
    target: BuildTarget,
    version: str,
    build_dir: Path,
    icons_dir: Path,
    template_path: Path,
    out_dir: Path,
) -> Path:

    if target.goos != "darwin":
        raise RuntimeError(f"只有 darwin 目标能组装 .app，收到 {target.goos}-{target.goarch}")

    missing: list[str] = [
        name for name in MACOS_EXECUTABLE_NAMES if not (build_dir / name).is_file()
    ]
    if missing:
        raise RuntimeError(
            f"{build_dir} 缺少可执行文件 {', '.join(missing)}；"
            f"它们由 compile_target 产出，先编译再组装"
        )
    icon_source: Path = icons_dir / MACOS_ICON_FILE_NAME
    if not icon_source.is_file():
        raise RuntimeError(
            f"找不到 {icon_source}；图标产物已入库，缺它说明源仓未生成/未提交"
        )

    plist_text: str = render_info_plist(template_path, version, MACOS_MIN_SYSTEM_VERSION)

    app_path: Path = out_dir / MACOS_APP_DIR_NAME
    macos_dir: Path = app_path / MACOS_CONTENTS_DIR_NAME / MACOS_MACOS_DIR_NAME
    resources_dir: Path = app_path / MACOS_CONTENTS_DIR_NAME / MACOS_RESOURCES_DIR_NAME
    macos_dir.mkdir(parents=True, exist_ok=True)
    resources_dir.mkdir(parents=True, exist_ok=True)

    (app_path / MACOS_CONTENTS_DIR_NAME / "Info.plist").write_text(plist_text, encoding="utf-8")
    for name in MACOS_EXECUTABLE_NAMES:
        destination: Path = macos_dir / name
        shutil.copyfile(build_dir / name, destination)
        destination.chmod(0o755)
    shutil.copyfile(icon_source, resources_dir / MACOS_ICON_FILE_NAME)

    shutil.copyfile(CHISEL_LICENSE_SOURCE, macos_dir / CHISEL_LICENSE_NAME)

    _assert_no_bundle_signature(app_path)
    return app_path

DMG_FILE_NAME_TEMPLATE: str = "kailash-tunnel-client-{version}-macos-{goarch}.dmg"

def build_macos_dmg(
    target: BuildTarget,
    version: str,
    app_path: Path,
    output_dir: Path,
    *,
    supply: ToolSupply | None = None,
    runner: CommandRunner = run_command,
) -> Path:

    zapp_bin: Path = _resolve_supply(supply).zapp_bin()
    output_dir.mkdir(parents=True, exist_ok=True)
    dmg_path: Path = output_dir / DMG_FILE_NAME_TEMPLATE.format(
        version=version, goarch=target.goarch
    )
    argv: list[str] = [
        str(zapp_bin),
        "dmg",
        "--no-config",
        "--app",
        str(app_path),
        "--out",
        str(dmg_path),
        "--no-sign",
        "--no-notarize",
    ]
    runner(argv, output_dir, dict(os.environ))
    if not dmg_path.is_file() or dmg_path.stat().st_size == 0:
        raise RuntimeError(f"zapp 未产出 DMG 或产物为空：{dmg_path}")
    return dmg_path

def build_macos_dmgs(
    version: str,
    *,
    supply: ToolSupply | None = None,
    dist_dir: Path = BUILD_DIST_DIR,
    output_dir: Path = DIST_DIR,
    runner: CommandRunner = run_command,
) -> list[Path]:

    outputs: list[Path] = []
    for target in TARGETS:
        if target.goos != "darwin":
            continue
        app_path: Path = assemble_macos_app(
            target,
            version,
            dist_dir / target.dir_name,
            ICON_DIST_DIR,
            MACOS_INFO_PLIST_TEMPLATE,
            dist_dir / f"app-{target.dir_name}",
        )
        outputs.append(
            build_macos_dmg(
                target,
                version,
                app_path,
                output_dir,
                supply=supply,
                runner=runner,
            )
        )
    return outputs

PACKAGING_LINUX_DIR: Path = TUNNEL_ROOT / "packaging" / "linux"

DEB_PACKAGES: tuple[tuple[str, str], ...] = (
    ("base.yaml", "kailash-tunnel-client"),
    ("ui.yaml", "kailash-tunnel-client-ui"),
)

DEB_BASE_EXPECTED_FILES: dict[str, str] = {
    "usr/lib/kailash-tunnel-client/kailash-tunnel-client": "-rwxr-xr-x",
    "usr/lib/kailash-tunnel-client/chisel": "-rwxr-xr-x",
    "usr/bin/kailash-tunnel-client": "l---------",
    "usr/lib/systemd/system/kailash-tunnel-client.service": "-rw-r--r--",
    "etc/logrotate.d/kailash-tunnel-client": "-rw-r--r--",
    "usr/share/doc/kailash-tunnel-client/copyright": "-rw-r--r--",
    "usr/share/doc/kailash-tunnel-client/chisel-LICENSE.txt": "-rw-r--r--",
}
DEB_UI_EXPECTED_FILES: dict[str, str] = {
    "usr/lib/kailash-tunnel-client/kailash-tunnel-client-ui": "-rwxr-xr-x",
    "usr/share/applications/kailash-tunnel-client.desktop": "-rw-r--r--",
    "etc/xdg/autostart/kailash-tunnel-client-ui.desktop": "-rw-r--r--",
    "usr/share/doc/kailash-tunnel-client-ui/copyright": "-rw-r--r--",
    **{
        f"usr/share/icons/hicolor/{size}x{size}/apps/kailash-tunnel-client.png": "-rw-r--r--"
        for size in (16, 24, 32, 48, 64, 128, 256)
    },
}

HOST_SYSTEMD_UNIT_DIR: Path = Path("/usr/lib/systemd/system")

CommandOutputFunc = Callable[[Sequence[str], Path, Mapping[str, str]], str]

def command_output(argv: Sequence[str], cwd: Path, env: Mapping[str, str]) -> str:

    result: subprocess.CompletedProcess[str] = subprocess.run(
        list(argv), cwd=cwd, env=dict(env), capture_output=True, text=True, check=False
    )
    if result.returncode != 0:
        raise RuntimeError(
            f"命令失败（退出码 {result.returncode}）：{' '.join(argv)}\n"
            f"cwd={cwd}\nstdout={result.stdout}\nstderr={result.stderr}"
        )
    return result.stdout

def deb_output_name(package_name: str, version: str, arch: str) -> str:

    return f"{package_name}_{version}_{arch}.deb"

AR_MAGIC: bytes = b"!<arch>\n"
AR_HEADER_SIZE: int = 60

@dataclass(frozen=True)
class _ArMember:

    name: str
    data: bytes

def _read_ar_members(data: bytes, deb: Path) -> list[_ArMember]:

    if not data.startswith(AR_MAGIC):
        raise RuntimeError(f"{deb} 不是 ar 归档：开头是 {data[:8]!r}，期望 {AR_MAGIC!r}")
    long_names: bytes = b""
    members: list[_ArMember] = []
    offset: int = len(AR_MAGIC)
    while offset + AR_HEADER_SIZE <= len(data):
        header: bytes = data[offset : offset + AR_HEADER_SIZE]
        if header[58:60] != b"`\n":
            raise RuntimeError(f"{deb} 的 ar 成员头（偏移 {offset}）尾标不是反引号加换行")
        try:
            raw_name: str = header[0:16].decode("ascii").rstrip()
        except UnicodeDecodeError as error:
            raise RuntimeError(
                f"{deb} 的 ar 成员头（偏移 {offset}）的名字字段不是 ASCII：{error}"
            ) from None
        try:
            size_text: str = header[48:58].decode("ascii").strip()
        except UnicodeDecodeError as error:
            raise RuntimeError(
                f"{deb} 的 ar 成员头（偏移 {offset}）的 size 字段不是 ASCII：{error}"
            ) from None
        if not size_text.isdigit():
            raise RuntimeError(
                f"{deb} 的 ar 成员头（偏移 {offset}）的 size 字段不是数字：{size_text!r}"
            )
        size: int = int(size_text)
        body: bytes = data[offset + AR_HEADER_SIZE : offset + AR_HEADER_SIZE + size]
        if len(body) != size:
            raise RuntimeError(
                f"{deb} 的 ar 成员 {raw_name!r} 的数据越出文件末尾"
                f"（声明 {size} 字节，实际只剩 {len(body)} 字节）"
            )
        offset += AR_HEADER_SIZE + size + (size % 2)
        if raw_name == "//":
            long_names = body
            continue
        if raw_name == "/":
            continue
        name: str
        if raw_name.startswith("#1/"):
            length_text: str = raw_name[3:]
            if not length_text.isdigit():
                raise RuntimeError(
                    f"{deb} 的 ar 成员头的 BSD 长名长度字段不是数字：{raw_name!r}"
                )
            embedded_length: int = int(length_text)
            if embedded_length > len(body):
                raise RuntimeError(
                    f"{deb} 的 ar 成员头的 BSD 长名长度 {embedded_length}"
                    f"超过成员数据的 {len(body)} 字节（成员头坏了）"
                )
            name = body[:embedded_length].rstrip(b"\x00").decode("utf-8")
            body = body[embedded_length:]
        elif raw_name.startswith("/") and raw_name[1:].isdigit():
            start: int = int(raw_name[1:])
            end: int = long_names.find(b"\n", start)
            if end < 0:
                raise RuntimeError(f"{deb} 的 GNU 长名表偏移 {start} 处没有以换行结尾的名字")
            name = long_names[start:end].decode("utf-8").rstrip("/")
        else:
            name = raw_name.rstrip("/")
        members.append(_ArMember(name=name, data=body))
    if offset != len(data):
        raise RuntimeError(
            f"{deb} 的 ar 归档末尾有 {len(data) - offset} 字节残片（不足一个成员头）"
        )
    return members

def _decompress_deb_tar_member(deb: Path, member_name: str, data: bytes) -> bytes:

    suffix: str = member_name.rsplit(".", 1)[-1]
    if suffix == "gz":
        try:
            return gzip.decompress(data)
        except (gzip.BadGzipFile, EOFError, zlib.error) as error:
            raise RuntimeError(f"{deb} 的 {member_name} 不是合法的 gzip 流：{error}") from None
    if suffix == "xz":
        try:
            return lzma.decompress(data)
        except (lzma.LZMAError, EOFError) as error:
            raise RuntimeError(f"{deb} 的 {member_name} 不是合法的 xz 流：{error}") from None
    if suffix == "tar":
        return data
    raise RuntimeError(
        f"{member_name} 的压缩后缀不支持（只认 .gz / .xz / 不压缩的 .tar）：.{suffix}"
    )

def _load_deb_parts(deb: Path) -> tuple[bytes, bytes]:

    members: list[_ArMember] = _read_ar_members(deb.read_bytes(), deb)
    binaries: list[_ArMember] = [m for m in members if m.name == "debian-binary"]
    controls: list[_ArMember] = [
        m for m in members if m.name == "control.tar" or m.name.startswith("control.tar.")
    ]
    datas: list[_ArMember] = [
        m for m in members if m.name == "data.tar" or m.name.startswith("data.tar.")
    ]
    if len(binaries) != 1 or len(controls) != 1 or len(datas) != 1:
        raise RuntimeError(
            f"{deb} 的 ar 成员不是 debian-binary、control.tar.*、data.tar.* 各恰好一个："
            f"实际 {[m.name for m in members]}"
        )
    if binaries[0].data != b"2.0\n":
        raise RuntimeError(f"{deb} 的 debian-binary 内容是 {binaries[0].data!r}，期望 b'2.0\\n'")
    return (
        _decompress_deb_tar_member(deb, controls[0].name, controls[0].data),
        _decompress_deb_tar_member(deb, datas[0].name, datas[0].data),
    )

def _deb_member_path(member_name: str) -> str:

    return member_name.removeprefix("./")

def _deb_mode_string(member: tarfile.TarInfo) -> str:

    if member.issym():
        return "l---------"
    bits: int = member.mode
    chars: list[str] = ["-"]
    for shift, special_bit, special_set, special_clear in (
        (6, 0o4000, "s", "S"),
        (3, 0o2000, "s", "S"),
        (0, 0o1000, "t", "T"),
    ):
        triad: int = (bits >> shift) & 7
        chars.append("r" if triad & 4 else "-")
        chars.append("w" if triad & 2 else "-")
        if bits & special_bit:
            chars.append(special_set if triad & 1 else special_clear)
        else:
            chars.append("x" if triad & 1 else "-")
    return "".join(chars)

def deb_data_members(deb: Path) -> dict[str, str]:

    _control_tar, data_tar = _load_deb_parts(deb)
    members: dict[str, str] = {}
    try:
        with tarfile.open(fileobj=io.BytesIO(data_tar), mode="r:") as tar:
            for member in tar:
                if member.isdir():
                    continue
                if member.isfile() or member.issym():
                    members[_deb_member_path(member.name)] = _deb_mode_string(member)
                else:

                    _reject_special_member_type(member, deb)
    except tarfile.ReadError as error:
        raise RuntimeError(f"{deb} 的 data.tar 不是合法的 tar 归档：{error}") from None
    return members

def _parse_control_field(control_text: str, field: str) -> str:

    values: dict[str, str] = {}
    line_of: dict[str, int] = {}
    current: str | None = None
    for line_number, line in enumerate(control_text.split("\n"), start=1):
        if line.startswith((" ", "\t")):
            if current is None:
                raise RuntimeError(f"control 文件以续行开头（前面没有字段）：{line!r}")
            values[current] += " " + line.strip()
            continue
        if not line:
            current = None
            continue
        name, separator, value = line.partition(":")
        if not separator:
            raise RuntimeError(f"control 文件的行既不是「字段名: 值」也不是续行：{line!r}")
        current = name.strip()
        if current in values:
            raise RuntimeError(
                f"control 文件的字段 {current!r} 重复出现：第 {line_of[current]} 行已有，"
                f"第 {line_number} 行又写了一次（dpkg 对重复字段报错拒绝装包，核对不放行）"
            )
        values[current] = value.strip()
        line_of[current] = line_number
    return values.get(field, "")

def deb_control_field(deb: Path, field: str) -> str:

    control_tar, _data_tar = _load_deb_parts(deb)
    try:
        with tarfile.open(fileobj=io.BytesIO(control_tar), mode="r:") as tar:
            for member in tar:
                if _deb_member_path(member.name) != "control":
                    continue
                if not member.isfile():
                    raise RuntimeError(f"{deb} 的 control.tar 里 control 不是普通文件")
                fileobj = tar.extractfile(member)
                if fileobj is None:
                    raise RuntimeError(f"{deb} 的 control.tar 里 control 读不出内容")
                raw: bytes = fileobj.read()
                try:
                    control_text: str = raw.decode("utf-8")
                except UnicodeDecodeError:
                    raise RuntimeError(
                        f"{deb} 的 control.tar 里 control 的 {len(raw)} 字节"
                        f"不是合法 UTF-8（dpkg 不要求 UTF-8，核对按 UTF-8 读）"
                    ) from None
                return _parse_control_field(control_text, field)
    except tarfile.ReadError as error:
        raise RuntimeError(f"{deb} 的 control.tar 不是合法的 tar 归档：{error}") from None
    raise RuntimeError(f"{deb} 的 control.tar 里没有 control 文件")

def _deb_symlink_stays_in_root(member_name: str, link_target: str) -> bool:

    link_dir_parts: tuple[str, ...] = tuple(
        part for part in PurePosixPath(member_name).parts[:-1] if part not in (".", "")
    )
    target: PurePosixPath = PurePosixPath(link_target)
    resolved: list[str] = [] if target.is_absolute() else list(link_dir_parts)
    for part in target.parts:
        if part in (".", "", "/"):
            continue
        if part == "..":
            if not resolved:
                return False
            resolved.pop()
            continue
        resolved.append(part)
    return True

def _reject_path_through_symlink(root: Path, member_name: str) -> None:

    current: Path = root
    for part in PurePosixPath(member_name).parts:
        if part in (".", ""):
            continue
        current = current / part
        if current.is_symlink():
            raise RuntimeError(
                f"成员 {member_name} 的落盘路径经过已是符号链接的一级：{current}"
            )

def _deb_disk_symlink_target(root: Path, link_dir: Path, link_target: str) -> str:

    target: PurePosixPath = PurePosixPath(link_target)
    if not target.is_absolute():
        return link_target
    inside_root: Path = root / link_target.lstrip("/")
    return os.path.relpath(inside_root, link_dir)

def extract_deb_data(deb: Path, root: Path) -> None:

    if not root.is_dir() or any(root.iterdir()):
        raise RuntimeError(f"解包根必须是新建的空目录：{root}")
    _control_tar, data_tar = _load_deb_parts(deb)
    dir_modes: list[tuple[Path, int]] = []
    try:
        with tarfile.open(fileobj=io.BytesIO(data_tar), mode="r:") as tar:
            for member in tar:
                _reject_unsafe_member_name(member.name, deb)
                _reject_path_through_symlink(root, member.name)
                target: Path = root / _deb_member_path(member.name)
                if member.isdir():
                    target.mkdir(parents=True, exist_ok=True)
                    dir_modes.append((target, member.mode))
                elif member.isfile():
                    target.parent.mkdir(parents=True, exist_ok=True)
                    fileobj = tar.extractfile(member)
                    if fileobj is None:
                        raise RuntimeError(f"{deb} 的数据成员 {member.name} 读不出内容")
                    target.write_bytes(fileobj.read())
                    target.chmod(member.mode)
                elif member.issym():
                    if not _deb_symlink_stays_in_root(member.name, member.linkname):
                        raise RuntimeError(
                            f"{deb} 的符号链接按解包根看跑出根：{member.name} -> {member.linkname}"
                        )
                    target.parent.mkdir(parents=True, exist_ok=True)
                    target.symlink_to(_deb_disk_symlink_target(root, target.parent, member.linkname))
                else:
                    _reject_special_member_type(member, deb)
    except tarfile.ReadError as error:
        raise RuntimeError(f"{deb} 的 data.tar 不是合法的 tar 归档：{error}") from None
    for directory, mode in dir_modes:
        directory.chmod(mode)

def deb_verify_contents(deb: Path, package_name: str, version: str, arch: str) -> None:

    expected: dict[str, str] = (
        DEB_BASE_EXPECTED_FILES if package_name == "kailash-tunnel-client" else DEB_UI_EXPECTED_FILES
    )
    members: dict[str, str] = deb_data_members(deb)
    missing: list[str] = sorted(set(expected) - set(members))
    extra: list[str] = sorted(set(members) - set(expected))
    if missing or extra:
        raise RuntimeError(
            f"{deb.name} 的数据成员与设计 §8.2 期望文件表不符："
            f"缺失 {missing}，多余 {extra}"
        )
    for path in sorted(expected):
        if members[path] != expected[path]:
            raise RuntimeError(
                f"{deb.name} 里 {path} 的权限位是 {members[path]}，期望 {expected[path]}"
            )

    actual_version: str = deb_control_field(deb, "Version")
    if actual_version != version:
        raise RuntimeError(f"{deb.name} 的 Version 是 {actual_version!r}，期望注入的 {version!r}")
    actual_arch: str = deb_control_field(deb, "Architecture")
    if actual_arch != arch:
        raise RuntimeError(f"{deb.name} 的 Architecture 是 {actual_arch!r}，期望注入的 {arch!r}")

    actual_depends: str = deb_control_field(deb, "Depends")
    wanted_depends: str = (
        "" if package_name == "kailash-tunnel-client"
        else f"kailash-tunnel-client (= {version}), libgtk-4-1 (>= 4.14)"
    )
    if actual_depends != wanted_depends:
        raise RuntimeError(
            f"{deb.name} 的 Depends 是 {actual_depends!r}，期望 {wanted_depends!r}"
        )

def deb_verify_systemd_unit(deb: Path, *, runner: CommandRunner = run_command) -> None:

    root: Path = Path(tempfile.mkdtemp(prefix="deb-verify-root."))
    try:
        extract_deb_data(deb, root)
        shutil.copytree(HOST_SYSTEMD_UNIT_DIR, root / "usr/lib/systemd/system", dirs_exist_ok=True)
        runner(
            [
                "systemd-analyze", "verify", f"--root={root}",
                "/usr/lib/systemd/system/kailash-tunnel-client.service",
            ],
            TUNNEL_ROOT,
            dict(os.environ),
        )
    finally:
        shutil.rmtree(root, ignore_errors=True)

def package_deb(
    config_name: str,
    package_name: str,
    version: str,
    arch: str,
    nfpm_bin: Path,
    dist_dir: Path,
    *,
    runner: CommandRunner = run_command,
) -> Path:

    if version.startswith("v"):
        raise ValueError(f"deb 版本不能带 v 前缀（nfpm 会把它当版本的一部分）：{version!r}")
    dist_dir.mkdir(parents=True, exist_ok=True)
    env: dict[str, str] = dict(os.environ)
    env["VERSION"] = version
    env["ARCH"] = arch
    runner(
        [str(nfpm_bin), "package", "-f", config_name, "-p", "deb", "-t", str(dist_dir)],
        PACKAGING_LINUX_DIR,
        env,
    )
    output: Path = dist_dir / deb_output_name(package_name, version, arch)
    if not output.is_file():
        raise RuntimeError(
            f"nfpm 没有按设计 §9.2 的名字产出：期望 {output}（检查 nfpm 配置的 name/版本注入）"
        )
    return output

def package_all_debs(
    version: str,
    *,
    supply: ToolSupply | None = None,
    dist_dir: Path = DIST_DIR,
    runner: CommandRunner = run_command,
) -> list[Path]:

    nfpm_bin: Path = _resolve_supply(supply).nfpm_bin()
    outputs: list[Path] = []
    for target in TARGETS:
        if target.goos != "linux":
            continue
        for config_name, package_name in DEB_PACKAGES:
            deb: Path = package_deb(
                config_name, package_name, version, target.goarch, nfpm_bin, dist_dir, runner=runner
            )
            deb_verify_contents(deb, package_name, version, target.goarch)
            if package_name == "kailash-tunnel-client":
                deb_verify_systemd_unit(deb, runner=runner)
            outputs.append(deb)
    return outputs

TARBALL_TOP_DIR: str = "kailash-tunnel-client"

TARBALL_EXECUTABLE_NAMES: tuple[str, str, str] = (
    "kailash-tunnel-client",
    "kailash-tunnel-client-ui",
    "chisel",
)

TARBALL_README_NAMES: tuple[str, str] = ("README.md", "README.zh.md")
TARBALL_README_SOURCES: dict[str, Path] = {
    "README.md": PACKAGING_LINUX_DIR / "tarball-README.md",
    "README.zh.md": PACKAGING_LINUX_DIR / "tarball-README.zh.md",
}

CHISEL_LICENSE_NAME: str = "chisel-LICENSE.txt"
CHISEL_LICENSE_SOURCE: Path = TUNNEL_ROOT / "packaging" / "third-party" / "chisel" / "LICENSE.txt"

def targz_output_name(version: str, arch: str) -> str:

    return f"kailash-tunnel-client-{version}-linux-{arch}.tar.gz"

def package_linux_targz(
    version: str,
    arch: str,
    dist_dir: Path = BUILD_DIST_DIR,
    output_dir: Path = DIST_DIR,
) -> Path:

    build_dir: Path = dist_dir / f"linux-{arch}"
    sources: dict[str, Path] = {name: build_dir / name for name in TARBALL_EXECUTABLE_NAMES}
    sources.update(TARBALL_README_SOURCES)
    sources[CHISEL_LICENSE_NAME] = CHISEL_LICENSE_SOURCE
    for name, path in sources.items():
        if not path.is_file():
            raise RuntimeError(f"压缩包输入缺失：{name}（{path}）——先编译或补齐再打包")

    output_dir.mkdir(parents=True, exist_ok=True)
    output: Path = output_dir / targz_output_name(version, arch)
    with tarfile.open(output, "w:gz") as tar:
        directory: tarfile.TarInfo = tarfile.TarInfo(TARBALL_TOP_DIR)
        directory.type = tarfile.DIRTYPE
        directory.mode = 0o755
        directory.uid = directory.gid = 0
        directory.uname = directory.gname = ""
        tar.addfile(directory)
        for name in (*TARBALL_EXECUTABLE_NAMES, *TARBALL_README_NAMES, CHISEL_LICENSE_NAME):
            source: Path = sources[name]
            info: tarfile.TarInfo = tar.gettarinfo(str(source), arcname=f"{TARBALL_TOP_DIR}/{name}")

            info.mode = 0o755 if name in TARBALL_EXECUTABLE_NAMES else 0o644
            info.uid = info.gid = 0
            info.uname = info.gname = ""
            with source.open("rb") as handle:
                tar.addfile(info, handle)
    return output

def package_all_targzs(
    version: str,
    *,
    dist_dir: Path = BUILD_DIST_DIR,
    output_dir: Path = DIST_DIR,
) -> list[Path]:

    return [
        package_linux_targz(version, target.goarch, dist_dir, output_dir)
        for target in TARGETS
        if target.goos == "linux"
    ]

MSI_UPGRADE_CODES: dict[str, str] = {
    "amd64": "{E3B64705-A5C1-4659-B592-EA820AE2D86B}",
    "arm64": "{CD8A462D-4982-4C7E-B47C-F4FB6FE7CB6E}",
}

MSI_CONFIG_DIR: Path = TUNNEL_ROOT / "packaging" / "windows"
MSI_CONFIG_TEMPLATE: Path = MSI_CONFIG_DIR / "base.yaml"

MSI_UPGRADE_CODE_PLACEHOLDER: str = "${MSI_UPGRADE_CODE}"

MSI_LICENSE_SUMMARY_PLACEHOLDER: str = "${MSI_LICENSE_SUMMARY}"

MSI_SHORTCUT_ICON_PLACEHOLDER: str = "${MSI_SHORTCUT_ICON_UI}"
MSI_RENDER_DIR: Path = TUNNEL_ROOT / "dist" / "msi"

MSI_PACKAGE_EXES: tuple[str, ...] = (
    "kailash-tunnel-client.exe",
    "kailash-tunnel-clientw.exe",
    "kailash-tunnel-client-ui.exe",
    "chisel.exe",
)

MSI_LICENSE_SUMMARY_NAME: str = "LICENSE-SUMMARY.txt"
MSI_LICENSE_PARAMETERS_HEADING: str = "Parameters"

MSI_LICENSE_NOTICE_HEADING: str = "Notice"

MSI_LICENSE_SUMMARY_KEYS: tuple[str, ...] = (
    "Licensor:",
    "Licensed Work:",
    "Change Date:",
    "Change License:",
)
MSI_LICENSE_SUMMARY_POINTER: str = (
    "The complete text of this license (Business Source License 1.1) "
    "is provided in the LICENSE file installed with this program."
)

def msi_license_summary(license_text: str) -> str:

    lines: list[str] = license_text.splitlines()
    kept: list[str] = []

    for line in lines:
        if not line.strip():
            break
        kept.append(line)

    params_index: int | None = None
    for index, line in enumerate(lines):
        if line.strip() == MSI_LICENSE_PARAMETERS_HEADING:
            params_index = index
            break
    if params_index is None:
        raise RuntimeError(
            f"LICENSE 里没有 {MSI_LICENSE_PARAMETERS_HEADING!r} 标题行，"
            "无法派生欢迎页许可框的文字；LICENSE 的格式变了就改 msi_license_summary"
        )
    kept.append(lines[params_index])
    kept.append("")

    found: set[str] = set()
    last_key_kept: bool = False
    for line in lines[params_index + 1 :]:
        stripped: str = line.strip()
        if stripped == MSI_LICENSE_NOTICE_HEADING:
            break
        matched: str | None = next(
            (key for key in MSI_LICENSE_SUMMARY_KEYS if stripped.startswith(key)),
            None,
        )
        if matched is not None:
            kept.append(" ".join(stripped.split()))
            found.add(matched)
            last_key_kept = True
        elif stripped and line[0].isspace() and last_key_kept:
            kept[-1] = kept[-1] + " " + " ".join(stripped.split())
        else:
            last_key_kept = False
    missing: list[str] = [key for key in MSI_LICENSE_SUMMARY_KEYS if key not in found]
    if missing:
        raise RuntimeError(
            f"LICENSE 的 {MSI_LICENSE_PARAMETERS_HEADING!r} 块里找不到"
            f" {', '.join(missing)}，无法派生欢迎页许可框的文字；"
            "LICENSE 的格式变了就改 msi_license_summary"
        )
    kept.append("")
    kept.append(MSI_LICENSE_SUMMARY_POINTER)
    return "\n".join(kept) + "\n"

def msi_render_config(
    arch: str,
    *,
    template: Path = MSI_CONFIG_TEMPLATE,
    render_dir: Path = MSI_RENDER_DIR,
    license_path: Path = LICENSE_PATH,
) -> Path:

    if arch not in MSI_UPGRADE_CODES:
        raise RuntimeError(
            f"没有架构 {arch} 的升级码（已知：{', '.join(sorted(MSI_UPGRADE_CODES))}）"
        )
    text: str = template.read_text(encoding="utf-8")
    for placeholder, expected in (
        (MSI_UPGRADE_CODE_PLACEHOLDER, 1),
        (MSI_LICENSE_SUMMARY_PLACEHOLDER, 1),
        (MSI_SHORTCUT_ICON_PLACEHOLDER, 2),
    ):
        count: int = text.count(placeholder)
        if count != expected:
            raise RuntimeError(
                f"{template} 里 {placeholder} 出现 {count} 次（应恰好 {expected} 次）,"
                "模板被改坏了"
            )
    if not license_path.is_file():
        raise RuntimeError(
            f"许可文件不存在：{license_path}——欢迎页许可框的文字要从它现算（D26）"
        )
    license_summary: str = msi_license_summary(license_path.read_text(encoding="utf-8"))
    render_dir.mkdir(parents=True, exist_ok=True)
    summary_path: Path = render_dir / MSI_LICENSE_SUMMARY_NAME
    summary_path.write_text(license_summary, encoding="utf-8")
    summary_src: str = Path(os.path.relpath(summary_path, MSI_CONFIG_DIR)).as_posix()
    rendered: str = (
        text.replace(MSI_UPGRADE_CODE_PLACEHOLDER, MSI_UPGRADE_CODES[arch])
        .replace(MSI_LICENSE_SUMMARY_PLACEHOLDER, summary_src)
        .replace(
            MSI_SHORTCUT_ICON_PLACEHOLDER,
            f"../../dist/build/windows-{arch}/kailash-tunnel-client-ui.exe",
        )
    )
    destination: Path = render_dir / f"windows-{arch}.nfpm.yaml"
    destination.write_text(rendered, encoding="utf-8")
    return destination

def msi_output_name(version: str, arch: str) -> str:

    return f"kailash-tunnel-client-{version}-win-{arch}.msi"

def msi_package(
    target: BuildTarget,
    version: str,
    *,
    supply: ToolSupply | None = None,
    dist_dir: Path = BUILD_DIST_DIR,
    output_dir: Path = DIST_DIR,
    render_dir: Path = MSI_RENDER_DIR,
    runner: CommandRunner = run_command,
) -> Path:

    if not target.is_windows:
        raise ValueError(f"msi_package 只接受 Windows 目标，收到 {target.dir_name}")
    build_dir: Path = dist_dir / target.dir_name
    missing: list[str] = [
        name for name in MSI_PACKAGE_EXES if not (build_dir / name).is_file()
    ]
    if missing:
        raise RuntimeError(
            f"{build_dir} 缺少打包输入（先跑编译，--compile-only）：{', '.join(missing)}"
        )
    nfpm_bin: Path = _resolve_supply(supply).nfpm_bin()
    rendered: Path = msi_render_config(target.goarch, render_dir=render_dir)
    env: dict[str, str] = dict(os.environ)
    env["VERSION"] = version
    env["ARCH"] = target.goarch
    output_dir.mkdir(parents=True, exist_ok=True)
    out_path: Path = output_dir / msi_output_name(version, target.goarch)
    runner(
        [str(nfpm_bin), "package", "-p", "msi", "-f", str(rendered), "-t", str(out_path)],
        MSI_CONFIG_DIR,
        env,
    )
    return out_path

def _load_sibling_module(name: str) -> ModuleType:

    path: Path = TUNNEL_ROOT / f"{name}.py"
    spec: ModuleSpec | None = importlib.util.spec_from_file_location(
        f"tunnel_client_{name}", path
    )
    if spec is None or spec.loader is None:
        raise RuntimeError(f"无法加载同目录模块 {name}：{path}")
    module: ModuleType = importlib.util.module_from_spec(spec)
    sys.modules[spec.name] = module
    spec.loader.exec_module(module)
    return module

if TYPE_CHECKING:

    from msi_reader import TableData, read_summary, read_table
else:

    _msi_reader: ModuleType = _load_sibling_module("msi_reader")
    read_table = _msi_reader.read_table
    read_summary = _msi_reader.read_summary

def _msi_cell_text(table: TableData, row: int, column: str) -> str:

    value = table.cell(row, column)
    if not isinstance(value, str):
        raise RuntimeError(f"{table.name} 第 {row} 行的 {column} 不是文本（实际 {value!r}）")
    return value

def _msi_optional_text(table: TableData, row: int, column: str) -> str:

    value = table.cell(row, column)
    if value is None:
        return ""
    if not isinstance(value, str):
        raise RuntimeError(f"{table.name} 第 {row} 行的 {column} 不是文本（实际 {value!r}）")
    return value

def _msi_cell_int(table: TableData, row: int, column: str) -> int:

    value = table.cell(row, column)
    if not isinstance(value, int):
        raise RuntimeError(f"{table.name} 第 {row} 行的 {column} 不是整数（实际 {value!r}）")
    return value

def _msi_decode_script(custom_action_target: str) -> bytes:

    match: re.Match[str] | None = re.search(r"-EncodedCommand\s+(\S+)", custom_action_target)
    if match is None:
        raise RuntimeError(f"自定义动作 Target 里没有 -EncodedCommand：{custom_action_target[:80]}…")
    boot: str = base64.b64decode(match.group(1)).decode("utf-16-le")
    inner: re.Match[str] | None = re.search(r"FromBase64String\('([^']+)'\)", boot)
    if inner is None:
        raise RuntimeError("PowerShell 引导段里没有 FromBase64String 内嵌脚本")
    return base64.b64decode(inner.group(1))

def msi_verify_package(
    msi_path: Path,
    *,
    version: str,
    arch: str,
    license_path: Path,
    scripts_dir: Path = MSI_CONFIG_DIR,
) -> None:

    if arch not in MSI_UPGRADE_CODES:
        raise RuntimeError(f"未知架构 {arch}，没有对应的升级码可核对")

    properties: TableData = read_table(msi_path, "Property")
    forbidden: list[str] = []
    property_values: dict[str, str] = {}
    for row_index in range(len(properties.rows)):
        name = _msi_cell_text(properties, row_index, "Property")
        property_values[name] = _msi_cell_text(properties, row_index, "Value")
        if name.upper() in ("ALLUSERS", "MSIINSTALLPERUSER"):
            forbidden.append(name)
    if forbidden:
        raise RuntimeError(f"属性表出现了按机器安装的属性：{', '.join(forbidden)}（第 3 项）")
    product_version = property_values.get("ProductVersion")
    if product_version is None:
        raise RuntimeError("属性表没有 ProductVersion（第 4 项）")
    if product_version != version:
        raise RuntimeError(f"ProductVersion={product_version!r}，应为注入的 {version!r}（第 4 项）")
    upgrade_code = property_values.get("UpgradeCode")
    if upgrade_code is None:
        raise RuntimeError("属性表没有 UpgradeCode（第 5 项）")
    if upgrade_code != MSI_UPGRADE_CODES[arch]:
        raise RuntimeError(
            f"UpgradeCode={upgrade_code!r}，应为 {arch} 写死的 {MSI_UPGRADE_CODES[arch]!r}（第 5 项）"
        )
    summary: dict[int, str | int] = read_summary(msi_path)
    word_count = summary.get(15)
    if word_count != 10:
        raise RuntimeError(
            f"摘要信息字数统计（编号 15）是 {word_count!r}，应为 10"
            "（不需要提权标志缺失）（第 3 项）"
        )

    files: TableData = read_table(msi_path, "File")
    long_names: set[str] = set()
    component_of: dict[str, str] = {}
    for row_index in range(len(files.rows)):
        file_name = _msi_cell_text(files, row_index, "FileName").split("|")[-1]
        long_names.add(file_name)
        component_of[file_name] = _msi_cell_text(files, row_index, "Component_")
    expected_files: set[str] = set(MSI_PACKAGE_EXES) | {
        "LICENSE",
        MSI_LICENSE_SUMMARY_NAME,
        CHISEL_LICENSE_NAME,
    }
    if long_names != expected_files:
        raise RuntimeError(
            f"文件表内容不符：实际 {sorted(long_names)}，应为 {sorted(expected_files)}（第 1 项）"
        )
    components: TableData = read_table(msi_path, "Component")
    component_dirs: dict[str, str] = {}
    for row_index in range(len(components.rows)):
        component_dirs[_msi_cell_text(components, row_index, "Component")] = _msi_cell_text(
            components, row_index, "Directory_"
        )
    bad_dirs: list[str] = [
        f"{name}->{component_of[name]}={component_dirs.get(component_of[name])}"
        for name in sorted(expected_files)
        if component_dirs.get(component_of[name]) != "INSTALLFOLDER"
    ]
    if bad_dirs:
        raise RuntimeError(f"文件组件没有全落 INSTALLFOLDER：{'; '.join(bad_dirs)}（第 1 项）")
    directories: TableData = read_table(msi_path, "Directory")
    install_folder_default = ""
    for row_index in range(len(directories.rows)):
        if _msi_cell_text(directories, row_index, "Directory") == "INSTALLFOLDER":
            install_folder_default = _msi_cell_text(directories, row_index, "DefaultDir")
            break
    if not install_folder_default.endswith("|Kailash Tunnel Client"):
        raise RuntimeError(
            f"目录表 INSTALLFOLDER 的 DefaultDir={install_folder_default!r}，"
            "应以 Kailash Tunnel Client 结尾（第 1 项）"
        )

    license_text: str = license_path.read_text(encoding="utf-8")
    expected_license_cell: str = msi_license_summary(license_text)
    controls: TableData = read_table(msi_path, "Control")
    license_cell: str | None = None
    for row_index in range(len(controls.rows)):
        if (
            _msi_cell_text(controls, row_index, "Dialog_") == "WelcomeDlg"
            and _msi_cell_text(controls, row_index, "Control") == "License"
        ):
            license_cell = _msi_cell_text(controls, row_index, "Text")
            break
    if license_cell is None:
        raise RuntimeError("Control 表里没有 WelcomeDlg/License 行（第 2 项）")
    if license_cell != expected_license_cell:
        raise RuntimeError(
            f"控件表许可框文字与 LICENSE 派生的许可摘要不逐字相同"
            f"（包内 {len(license_cell)} 字符，期望 {len(expected_license_cell)} 字符）（第 2 项）"
        )

    registry: TableData = read_table(msi_path, "Registry")
    if len(registry.rows) != 1:
        raise RuntimeError(
            f"注册表表有 {len(registry.rows)} 行数据，应只有 nfpm 记安装位置的一行（第 6 项）"
        )
    registry_name = _msi_cell_text(registry, 0, "Name")
    registry_key = _msi_cell_text(registry, 0, "Key")
    if registry_name != "InstallFolder":
        raise RuntimeError(
            f"注册表表唯一一行不是 InstallFolder 记录：Name={registry_name!r}，"
            f"Key={registry_key!r}（第 6 项）"
        )
    if f"Software\\nFPM\\MSI\\{MSI_UPGRADE_CODES[arch]}\\" not in registry_key:
        raise RuntimeError(
            f"注册表 Key {registry_key!r} 不含本架构升级码路径（第 6 项）"
        )

    custom_actions: TableData = read_table(msi_path, "CustomAction")
    expected_scripts: dict[str, str] = {
        "NfpmPreInstall": "preinstall.bat",
        "NfpmPostInstall": "postinstall.bat",
        "NfpmPreRemove": "preremove.bat",
    }
    action_targets: dict[str, str] = {}
    for row_index in range(len(custom_actions.rows)):
        action_targets[_msi_cell_text(custom_actions, row_index, "Action")] = _msi_cell_text(
            custom_actions, row_index, "Target"
        )
    for action, script_name in expected_scripts.items():
        target_text = action_targets.get(action)
        if target_text is None:
            raise RuntimeError(f"自定义动作表缺 {action}（第 7 项）")
        script: bytes = _msi_decode_script(target_text)
        wanted: bytes = (scripts_dir / script_name).read_bytes()
        if script != wanted:
            raise RuntimeError(
                f"{action} 内嵌脚本和 {script_name} 不一致"
                f"（包内 {len(script)} 字节，文件 {len(wanted)} 字节）（第 7 项）"
            )
        decoded: str = script.decode("ascii")
        if "[INSTALLFOLDER]" in decoded:
            raise RuntimeError(f"{action} 的脚本里残留 [INSTALLFOLDER]（第 7 项）")
        if "%LOCALAPPDATA%\\Programs\\Kailash Tunnel Client\\" not in decoded:
            raise RuntimeError(
                f"{action} 的脚本没有写死的安装路径 %LOCALAPPDATA%\\Programs\\Kailash Tunnel Client\\（第 7 项）"
            )

    sequences: TableData = read_table(msi_path, "InstallExecuteSequence")
    expected_sequence: dict[str, tuple[int, str]] = {
        "NfpmPreInstall": (3999, "NOT Installed"),
        "NfpmPostInstall": (4001, "NOT Installed"),
        "NfpmPreRemove": (3499, 'REMOVE="ALL" AND NOT UPGRADINGPRODUCTCODE'),
    }
    sequence_by_name: dict[str, tuple[int, str]] = {}
    for row_index in range(len(sequences.rows)):
        sequence_by_name[_msi_cell_text(sequences, row_index, "Action")] = (
            _msi_cell_int(sequences, row_index, "Sequence"),
            _msi_optional_text(sequences, row_index, "Condition"),
        )
    for action, (sequence, condition) in expected_sequence.items():
        actual = sequence_by_name.get(action)
        if actual != (sequence, condition):
            raise RuntimeError(
                f"{action} 的序号/条件实际 {actual}，应为 ({sequence}, {condition!r})（第 8 项）"
            )

    shortcuts: TableData = read_table(msi_path, "Shortcut")
    if len(shortcuts.rows) != 2:
        raise RuntimeError(
            f"快捷方式表有 {len(shortcuts.rows)} 行数据，应为开始菜单加桌面两条（第 9 项）"
        )
    ui_component: str | None = None
    for row_index in range(len(files.rows)):
        if _msi_cell_text(files, row_index, "FileName").split("|")[-1] == "kailash-tunnel-client-ui.exe":
            ui_component = _msi_cell_text(files, row_index, "Component_")
            break
    if ui_component is None:
        raise RuntimeError("文件表里没有托盘程序 kailash-tunnel-client-ui.exe（第 9 项）")
    shortcut_dirs: set[str] = set()
    for row_index in range(len(shortcuts.rows)):
        name = _msi_cell_text(shortcuts, row_index, "Name").split("|")[-1]
        if name != "Kailash Tunnel Client":
            raise RuntimeError(f"快捷方式名 {name!r}，应为 Kailash Tunnel Client（第 9 项）")
        if _msi_cell_text(shortcuts, row_index, "Component_") != ui_component:
            raise RuntimeError(f"快捷方式 {name!r} 没有挂在托盘程序的组件上（第 9 项）")
        if _msi_cell_text(shortcuts, row_index, "Target") != "MainFeature":
            raise RuntimeError(
                f"快捷方式 {name!r} 的 Target={_msi_cell_text(shortcuts, row_index, 'Target')!r}，"
                "应为主功能 MainFeature（第 9 项）"
            )
        if _msi_cell_text(shortcuts, row_index, "Icon_") == "":
            raise RuntimeError(
                f"快捷方式 {name!r} 没有图标资源（Icon_ 为空，资源管理器会显示空白图标）"
                "（第 9 项）"
            )
        shortcut_dirs.add(_msi_cell_text(shortcuts, row_index, "Directory_"))
    if shortcut_dirs != {"ProgramMenuFolder", "DesktopFolder"}:
        raise RuntimeError(
            f"快捷方式的落点是 {sorted(shortcut_dirs)}，应为开始菜单加桌面各一条（第 9 项）"
        )

REVISION_LINE_RE: re.Pattern[str] = re.compile(r"-Drevision=(\S+)")
VERSION_VALUE_RE: re.Pattern[str] = re.compile(r"\d+\.\d+\.\d+")

FINGERPRINT_FILE_TEMPLATE: str = ".inputs-{platform}.sha"
CHECKSUMS_FILE_NAME: str = "SHA256SUMS.txt"

def _assert_version_shape(version: str, source: str) -> None:

    if VERSION_VALUE_RE.fullmatch(version) is None:
        raise ValueError(
            f"{source} 不是 X.Y.Z 三段数字形态（如 0.10.4）；"
            "它要直接进产物文件名和 deb/MSI/plist 的版本字段"
        )

def read_maven_version(path: Path) -> str:

    if not path.is_file():
        raise ValueError(
            f"版本单一源不存在：{path}（缺少 -Drevision 行就无法推导版本号；"
            "可用 --version 显式指定）"
        )
    revisions: list[str] = []
    for line_number, raw_line in enumerate(path.read_text(encoding="utf-8").splitlines(), 1):
        line: str = raw_line.strip()
        if not line or line.startswith("#"):
            continue
        match: re.Match[str] | None = REVISION_LINE_RE.fullmatch(line)
        if match is not None:
            revisions.append(match.group(1))
    if not revisions:
        raise ValueError(
            f"{path} 里没有 -Drevision=X.Y.Z 行，无法推导版本号（可用 --version 显式指定）"
        )
    if len(revisions) > 1:
        raise ValueError(
            f"{path} 里 -Drevision 出现 {len(revisions)} 次（{revisions}），版本号必须唯一"
        )
    version: str = revisions[0]
    _assert_version_shape(version, f"{path} 的 revision 值 {version!r}")
    return version

def _directory_input_files(root: Path) -> list[Path]:

    if not root.is_dir():
        raise RuntimeError(f"指纹输入目录不存在：{root}")
    files: list[Path] = [
        path
        for path in root.rglob("*")
        if path.is_file() and "__pycache__" not in path.parts and path.suffix != ".pyc"
    ]
    if not files:
        raise RuntimeError(f"指纹输入目录是空的：{root}")
    return files

def _go_source_input_files(root: Path) -> list[Path]:

    if not root.is_dir():
        raise RuntimeError(f"指纹输入目录不存在：{root}")
    files: list[Path] = [
        path for path in root.rglob("*.go") if not path.name.endswith("_test.go")
    ]
    files.extend(root.rglob("go.mod"))
    files.extend(root.rglob("go.sum"))
    return files

def platform_input_files(
    platform: str,
    *,
    supply_mode: str = "envtools",
    tunnel_root: Path = TUNNEL_ROOT,
    repo_root: Path = REPO_ROOT,
) -> list[Path]:

    inputs: list[Path] = [
        tunnel_root / "build-packages.py",
        tunnel_root / "msi_reader.py",
        repo_root / "brand" / "kailash-logo-color.svg",
    ]
    if supply_mode == "envtools":
        inputs.append(repo_root / "envtools.py")
    inputs.extend(_directory_input_files(tunnel_root / "packaging" / "icons"))
    inputs.extend(_go_source_input_files(tunnel_root / "go-src"))
    inputs.extend(
        tunnel_root / "go-src" / "internal" / "tray" / "assets" / f"tray-{state}{suffix}.png"
        for state in TRAY_ICON_STATES
        for suffix in TRAY_ICON_SUFFIXES
    )
    if platform in ("linux", "windows"):
        inputs.append(repo_root / "LICENSE")
    inputs.extend(_directory_input_files(tunnel_root / "packaging" / platform))
    return sorted(inputs)

def _fingerprint_display_path(path: Path, repo_root: Path) -> str:

    try:
        return path.relative_to(repo_root).as_posix()
    except ValueError:
        return path.as_posix()

def compute_platform_fingerprint(
    platform: str,
    version: str,
    *,
    commit: str = "",
    supply_mode: str = "envtools",
    tunnel_root: Path = TUNNEL_ROOT,
    repo_root: Path = REPO_ROOT,
) -> str:

    lines: list[str] = []
    for path in platform_input_files(
        platform, supply_mode=supply_mode, tunnel_root=tunnel_root, repo_root=repo_root
    ):
        if not path.is_file():
            raise RuntimeError(f"指纹输入缺失：{path}")
        digest: str = _file_sha256(path)
        display: str = _fingerprint_display_path(path, repo_root)
        lines.append(f"{digest}  {display}")
    version_digest: str = hashlib.sha256(version.encode("utf-8")).hexdigest()
    lines.append(f"{version_digest}  version={version}")
    commit_digest: str = hashlib.sha256(commit.encode("utf-8")).hexdigest()
    lines.append(f"{commit_digest}  commit={commit}")
    lines.sort()
    total: str = hashlib.sha256("\n".join(lines).encode("utf-8")).hexdigest()
    return "\n".join(lines) + f"\nTOTAL  {total}\n"

def fingerprint_file_path(platform: str, dist_dir: Path) -> Path:

    return dist_dir / FINGERPRINT_FILE_TEMPLATE.format(platform=platform)

def _fingerprint_unchanged(path: Path, current_text: str) -> bool:

    return path.is_file() and path.read_text(encoding="utf-8") == current_text

def platform_artifact_names(platform: str, version: str) -> list[str]:

    if platform == "linux":
        names: list[str] = [targz_output_name(version, arch) for arch in ("amd64", "arm64")]
        for arch in ("amd64", "arm64"):
            for _config, package_name in DEB_PACKAGES:
                names.append(deb_output_name(package_name, version, arch))
        return names
    if platform == "windows":
        return [msi_output_name(version, arch) for arch in ("amd64", "arm64")]
    if platform == "macos":
        return [
            DMG_FILE_NAME_TEMPLATE.format(version=version, goarch=arch)
            for arch in ("amd64", "arm64")
        ]
    raise RuntimeError(f"未知平台：{platform}（已知：{', '.join(PLATFORMS)}）")

def all_artifact_names(version: str) -> list[str]:

    names: list[str] = []
    for platform in PLATFORMS:
        names.extend(platform_artifact_names(platform, version))
    return names

def platform_artifacts_present(platform: str, version: str, dist_dir: Path) -> bool:

    return all((dist_dir / name).is_file() for name in platform_artifact_names(platform, version))

def assert_built_cli_version(version: str, *, capture: CommandOutputFunc = command_output) -> None:

    cli: Path = BUILD_DIST_DIR / f"linux-{host_arch()}" / "kailash-tunnel-client"
    if not cli.is_file():
        raise RuntimeError(f"找不到编译产物 {cli}，无法核对 version 输出（编译步骤没跑？）")
    output: str = capture([str(cli), "version"], cli.parent, dict(os.environ)).strip()
    first_line: str = output.split("\n", 1)[0]
    if first_line != version:
        raise RuntimeError(f"{cli} 的 version 输出是 {output!r}，期望注入的 {version!r}")

def assert_app_plist_versions(version: str) -> None:

    for goarch in ("amd64", "arm64"):
        plist_path: Path = (
            BUILD_DIST_DIR
            / f"app-darwin-{goarch}"
            / MACOS_APP_DIR_NAME
            / MACOS_CONTENTS_DIR_NAME
            / "Info.plist"
        )
        if not plist_path.is_file():
            raise RuntimeError(f"找不到 {plist_path}，无法核对 Info.plist 版本（组装步骤没跑？）")
        with plist_path.open("rb") as handle:
            plist: dict[str, Any] = plistlib.load(handle)
        actual: str = plist.get("CFBundleShortVersionString", "")
        if actual != version:
            raise RuntimeError(
                f"{plist_path} 的 CFBundleShortVersionString 是 {actual!r}，期望注入的 {version!r}"
            )

def package_platform(
    platform: str,
    version: str,
    *,
    supply: ToolSupply | None = None,
    runner: CommandRunner = run_command,
    output_dir: Path = DIST_DIR,
) -> None:

    if platform == "linux":
        package_all_targzs(version, output_dir=output_dir)
        package_all_debs(version, dist_dir=output_dir, supply=supply, runner=runner)
        assert_built_cli_version(version)
    elif platform == "windows":
        for target in TARGETS:
            if target.goos != "windows":
                continue
            msi: Path = msi_package(
                target, version, output_dir=output_dir, supply=supply, runner=runner
            )
            msi_verify_package(
                msi,
                version=version,
                arch=target.goarch,
                license_path=LICENSE_PATH,
            )
    elif platform == "macos":
        build_macos_dmgs(version, output_dir=output_dir, supply=supply, runner=runner)
        assert_app_plist_versions(version)
    else:
        raise RuntimeError(f"未知平台：{platform}（已知：{', '.join(PLATFORMS)}）")

def build_selected_platforms(
    selected: Sequence[str],
    version: str,
    *,
    commit: str = "",
    supply: ToolSupply | None = None,
    runner: CommandRunner = run_command,
    download: DownloadFunc = download_url,
    dist_dir: Path = DIST_DIR,
) -> list[str]:

    resolved: ToolSupply = _resolve_supply(supply)
    to_build: list[tuple[str, str]] = []
    for platform in selected:
        fingerprint_text: str = compute_platform_fingerprint(
            platform, version, commit=commit, supply_mode=resolved.mode
        )
        fingerprint_path: Path = fingerprint_file_path(platform, dist_dir)
        if _fingerprint_unchanged(fingerprint_path, fingerprint_text) and platform_artifacts_present(
            platform, version, dist_dir
        ):
            print(f"[{platform}] 输入指纹未变化且产物齐全，跳过")
            continue
        to_build.append((platform, fingerprint_text))
    if not to_build:
        print("全部选中平台均为最新，无需构建")
        return []
    compile_platforms(
        [name for name, _text in to_build],
        version,
        commit=commit,
        supply=resolved,
        runner=runner,
        download=download,
    )
    built: list[str] = []
    for platform, fingerprint_text in to_build:
        package_platform(
            platform, version, supply=resolved, runner=runner, output_dir=dist_dir,
        )
        fingerprint_file_path(platform, dist_dir).write_text(fingerprint_text, encoding="utf-8")
        built.append(platform)
        print(f"[{platform}] 构建完成，输入指纹已记录")
    return built

def write_checksums(artifact_names: Sequence[str], output_dir: Path) -> Path:

    lines: list[str] = [
        f"{_file_sha256(output_dir / name)}  {name}" for name in artifact_names
    ]
    path: Path = output_dir / CHECKSUMS_FILE_NAME
    path.write_text("\n".join(lines) + "\n", encoding="utf-8")
    return path

def assert_release_files_complete(
    selected: Sequence[str], version: str, output_dir: Path, *, include_checksums: bool
) -> None:

    expected: list[str] = []
    for platform in selected:
        expected.extend(platform_artifact_names(platform, version))
    if include_checksums:
        expected.append(CHECKSUMS_FILE_NAME)
    missing: list[str] = [
        name for name in expected if not (output_dir / name).is_file()
    ]
    if missing:
        raise RuntimeError(
            f"产物缺失（设计 §9.2 清单）：{', '.join(missing)}（期望目录 {output_dir}）"
        )

def finalize_outputs(
    selected: Sequence[str], version: str, *, output_dir: Path = DIST_DIR
) -> None:

    complete: bool = sorted(selected) == sorted(PLATFORMS)
    if complete:
        write_checksums(all_artifact_names(version), output_dir)
        print(f"{CHECKSUMS_FILE_NAME} 已写入（覆盖 10 个产物）")
    assert_release_files_complete(selected, version, output_dir, include_checksums=complete)

def make_arg_parser() -> argparse.ArgumentParser:

    parser: argparse.ArgumentParser = argparse.ArgumentParser(
        prog="build-packages.py", description="构建 tunnel-client 的全部原生安装包。"
    )
    parser.add_argument(
        "--linux", action="store_true", help="构建 Linux 产物（2 个 tar.gz + 4 个 deb）"
    )
    parser.add_argument("--macos", action="store_true", help="构建 macOS 产物（2 个 DMG）")
    parser.add_argument(
        "--windows",
        action="store_true",
        help="构建 Windows 产物（2 个 MSI；内容核对由脚本自带的 msi_reader 完成）",
    )
    parser.add_argument(
        "--version",
        help="版本号（X.Y.Z）；不给则从仓根 .mvn/maven.config 的 -Drevision 读",
    )
    parser.add_argument(
        "--commit",
        default="",
        help="代码提交标识（如 GITHUB_SHA），经 ldflags 注进二进制、写进"
        " version 命令输出与平台指纹；不给则注入空串（本机构建不传）",
    )
    parser.add_argument(
        "--supply",
        choices=sorted(SUPPLY_MODES),
        default="envtools",
        help="四件工具（go/nfpm/zapp/rsrc）的供给模式：envtools = 内网 env.py 供给"
        "的 tools/<工具>/<版本>/ 固定路径（默认）；self = 按本文件钉值下载 + sha256"
        " 校验 + stage/ 缓存自取（公开 GitHub runner 用，零内网依赖）",
    )
    parser.add_argument(
        "--compile-only",
        action="store_true",
        help="只交叉编译选中平台的目标，不打包（调试用）",
    )
    return parser

def selected_platforms(args: argparse.Namespace) -> list[str]:

    flags: Mapping[str, bool] = {
        "linux": args.linux,
        "macos": args.macos,
        "windows": args.windows,
    }
    chosen: list[str] = [name for name in PLATFORMS if flags[name]]
    return chosen or list(PLATFORMS)

PythonVersionInfo = tuple[int, int, int, str, int]

MINIMUM_PYTHON_VERSION: tuple[int, int] = (3, 11)

def assert_prerequisites(
    platforms: Sequence[str],
    *,
    compile_only: bool,
    version_info: PythonVersionInfo = sys.version_info,
    path: str | None = None,
) -> None:

    problems: list[str] = []
    if version_info[:2] < MINIMUM_PYTHON_VERSION:
        actual_version: str = ".".join(str(part) for part in version_info[:3])
        minimum_version: str = ".".join(str(part) for part in MINIMUM_PYTHON_VERSION)
        problems.append(
            f"Python 版本太低：本机是 {actual_version}，需要不低于 {minimum_version}"
            f"（脚本用了 {minimum_version} 才有的 hashlib.file_digest）。"
            f"换用 Python {minimum_version} 或更新的版本再跑。"
        )

    needs_systemd_analyze: bool = not compile_only and "linux" in platforms
    if needs_systemd_analyze and shutil.which("systemd-analyze", path=path) is None:
        problems.append(
            "PATH 上找不到 systemd-analyze：核对 Linux .deb 包里的 systemd 单元文件要用它"
            "（这个工具按构建机上的 systemd 推导单元之间的依赖关系，没有标准库能替代）。"
            "Debian、Ubuntu 自带；容器里要装 systemd 这个包。"
            "不带 systemd 的机器（容器、Alpine）打不了 Linux 的包，只能用 --windows、--macos 打另外两个平台的。"
        )

    if problems:
        raise RuntimeError(
            f"前提检查没通过，构建没有开始。缺 {len(problems)} 样：\n"
            + "\n".join(f"{number}. {problem}" for number, problem in enumerate(problems, 1))
        )

def main(argv: Sequence[str] | None = None) -> None:

    args: argparse.Namespace = make_arg_parser().parse_args(argv)
    version: str = args.version if args.version else read_maven_version(MAVEN_CONFIG_PATH)

    _assert_version_shape(version, f"--version 的值 {version!r}")
    platforms: list[str] = selected_platforms(args)
    commit: str = args.commit
    supply: ToolSupply = ToolSupply(args.supply)

    assert_prerequisites(platforms, compile_only=args.compile_only)

    if args.compile_only:
        compile_platforms(platforms, version, commit=commit, supply=supply)
        print(
            f"{'+'.join(platforms)} 平台的编译完成（版本 {version}），产物在 {BUILD_DIST_DIR}/"
        )
        return

    build_selected_platforms(platforms, version, commit=commit, supply=supply)
    finalize_outputs(platforms, version)
    print(f"构建完成（版本 {version}），产物在 {DIST_DIR}/")

if __name__ == "__main__":
    main()
