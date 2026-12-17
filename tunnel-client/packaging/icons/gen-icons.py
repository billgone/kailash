#
# Copyright (c) 2026 Yiting Qiang
# SPDX-License-Identifier: BUSL-1.1
#

from __future__ import annotations

import argparse
import importlib.util
from importlib.machinery import ModuleSpec
import os
from pathlib import Path
import platform
import re
import shutil
import struct
import subprocess
import sys
import tarfile
import tempfile
from types import ModuleType
from typing import Callable, Mapping, Protocol, cast
import zlib

ICONS_DIR: Path = Path(__file__).resolve().parent
TUNNEL_ROOT: Path = ICONS_DIR.parents[1]
REPO_ROOT: Path = ICONS_DIR.parents[2]
LOGO_PATH: Path = REPO_ROOT / "brand" / "kailash-logo-color.svg"
PINS_PATH: Path = TUNNEL_ROOT / "pins.env"
TEMPLATE_PATH: Path = ICONS_DIR / "tray-template.svg"
STAGE_DIR: Path = TUNNEL_ROOT / "stage"
ICON_OUTPUT_DIR: Path = TUNNEL_ROOT / "dist" / "build" / "icons"
TRAY_ASSETS_DIR: Path = TUNNEL_ROOT / "go-src" / "internal" / "tray" / "assets"

APP_SIZES: tuple[int, ...] = (16, 24, 32, 48, 64, 128, 256)
STATE_COLORS: dict[str, str] = {
    "green": "#2fb344",
    "yellow": "#e0a800",
    "red": "#e5484d",
}
ICNS_CHUNK_TYPES: dict[int, bytes] = {16: b"icp4", 32: b"icp5", 128: b"ic07", 256: b"ic08"}
PATH_RE: re.Pattern[bytes] = re.compile(rb"<path\b[^>]*?/>", re.DOTALL)
COMMENT_RE: re.Pattern[bytes] = re.compile(rb"<!--.*?-->", re.DOTALL)
PNG_SIGNATURE: bytes = b"\x89PNG\r\n\x1a\n"

class BuildPackages(Protocol):

    def read_pins(self, path: Path) -> dict[str, str]: ...

    def fetch(
        self,
        name: str,
        url: str,
        sha256: str,
        stage_dir: Path,
        *,
        download: Callable[[str, Path], None] = ...,
    ) -> Path: ...

def load_build_packages() -> BuildPackages:

    path: Path = TUNNEL_ROOT / "build-packages.py"
    spec: ModuleSpec | None = importlib.util.spec_from_file_location("tunnel_client_build_packages", path)
    if spec is None or spec.loader is None:
        raise RuntimeError(f"无法加载构建工具模块：{path}")
    module: ModuleType = importlib.util.module_from_spec(spec)
    sys.modules[spec.name] = module
    spec.loader.exec_module(module)
    return cast(BuildPackages, module)

def extract_logo_paths(source: bytes) -> tuple[bytes, ...]:

    paths: tuple[bytes, ...] = tuple(PATH_RE.findall(COMMENT_RE.sub(b"", source)))
    if not paths:
        raise ValueError("彩色 logo 中没有找到 <path .../> 元素")
    return paths

def render_tray_svg(template: bytes, paths: tuple[bytes, ...], state_color: str) -> bytes:

    if template.count(b"{{LOGO_PATHS}}") != 1 or template.count(b"{{STATE_COLOR}}") != 1:
        raise ValueError("托盘模板必须各包含一个 {{LOGO_PATHS}} 和 {{STATE_COLOR}} 占位符")
    rendered: bytes = template.replace(b"{{STATE_COLOR}}", state_color.encode("ascii"))
    return rendered.replace(b"{{LOGO_PATHS}}", b"\n    ".join(paths))

def atomic_write(destination: Path, data: bytes) -> None:

    destination.parent.mkdir(parents=True, exist_ok=True)
    descriptor: int
    temporary_name: str
    descriptor, temporary_name = tempfile.mkstemp(
        prefix=f".{destination.name}.", suffix=".tmp", dir=destination.parent
    )
    temporary: Path = Path(temporary_name)
    try:
        with os.fdopen(descriptor, "wb") as target:
            target.write(data)
            target.flush()
            os.fsync(target.fileno())
        temporary.chmod(0o644)
        os.replace(temporary, destination)
    finally:
        temporary.unlink(missing_ok=True)

def write_ico(images: Mapping[int, bytes], destination: Path) -> None:

    if not images:
        raise ValueError("ICO 至少需要一张 PNG")
    sizes: list[int] = sorted(images)
    offset: int = 6 + 16 * len(sizes)
    entries: list[bytes] = []
    payloads: list[bytes] = []
    for size in sizes:
        if not 1 <= size <= 256:
            raise ValueError(f"ICO 尺寸必须介于 1 到 256：{size}")
        png: bytes = images[size]
        dimension: int = size if size < 256 else 0
        entries.append(struct.pack("<BBBBHHII", dimension, dimension, 0, 0, 1, 32, len(png), offset))
        payloads.append(png)
        offset += len(png)
    atomic_write(
        destination, struct.pack("<HHH", 0, 1, len(sizes)) + b"".join(entries + payloads)
    )

def write_icns(images: Mapping[int, bytes], destination: Path) -> None:

    chunks: list[bytes] = []
    for size, kind in sorted(ICNS_CHUNK_TYPES.items()):
        if size not in images:
            raise ValueError(f"ICNS 缺少 {size}×{size} 的 PNG")
        png: bytes = images[size]
        chunks.append(kind + struct.pack(">I", len(png) + 8) + png)
    body: bytes = b"".join(chunks)
    atomic_write(destination, b"icns" + struct.pack(">I", len(body) + 8) + body)

def validate_png(data: bytes, expected_size: int) -> None:

    if not data.startswith(PNG_SIGNATURE):
        raise ValueError("PNG 签名不正确")
    offset: int = len(PNG_SIGNATURE)
    compressed: list[bytes] = []
    saw_header: bool = False
    saw_idat: bool = False
    saw_end: bool = False
    idat_closed: bool = False
    while offset < len(data):
        if len(data) - offset < 12:
            raise ValueError("PNG 数据块头被截断")
        length: int = struct.unpack_from(">I", data, offset)[0]
        end: int = offset + 12 + length
        if end > len(data):
            raise ValueError("PNG 数据块被截断")
        kind: bytes = data[offset + 4 : offset + 8]
        payload: bytes = data[offset + 8 : offset + 8 + length]
        crc: int = struct.unpack_from(">I", data, offset + 8 + length)[0]
        if zlib.crc32(kind + payload) & 0xFFFFFFFF != crc:
            raise ValueError("PNG 数据块 CRC 不正确")
        if not saw_header:
            if kind != b"IHDR" or length != 13:
                raise ValueError("PNG 缺少合法 IHDR")
            width, height, depth, color, compression, filtering, interlace = struct.unpack(">IIBBBBB", payload)
            if (width, height) != (expected_size, expected_size):
                raise ValueError(f"PNG 尺寸错误：{width}×{height}，期望 {expected_size}×{expected_size}")
            if (depth, color, compression, filtering, interlace) != (8, 6, 0, 0, 0):
                raise ValueError("PNG 必须是未交织的 8 位 RGBA")
            saw_header = True
        elif kind == b"IHDR":
            raise ValueError("PNG 包含重复 IHDR")
        elif kind == b"IDAT":
            if saw_end or idat_closed:
                raise ValueError("PNG IDAT 块顺序不正确")
            compressed.append(payload)
            saw_idat = True
        elif kind == b"IEND":
            if length != 0 or end != len(data):
                raise ValueError("PNG IEND 长度或位置不正确")
            saw_end = True
        else:
            if saw_idat:
                idat_closed = True
        offset = end
    if not saw_header or not saw_end or not compressed:
        raise ValueError("PNG 缺少 IHDR、IDAT 或 IEND")
    try:
        pixels: bytes = zlib.decompress(b"".join(compressed))
    except zlib.error as error:
        raise ValueError(f"PNG IDAT 无法解压：{error}") from error
    stride: int = 1 + expected_size * 4
    if len(pixels) != stride * expected_size:
        raise ValueError("PNG 解压后的扫描线长度不正确")
    for row in range(expected_size):
        if pixels[row * stride] > 4:
            raise ValueError("PNG 扫描线滤波器编号非法")

def validate_ico(data: bytes) -> None:

    if len(data) < 6:
        raise ValueError("ICO 头被截断")
    reserved, image_type, count = struct.unpack_from("<HHH", data)
    if (reserved, image_type, count) != (0, 1, len(APP_SIZES)):
        raise ValueError("ICO 头或图标数量不正确")
    directory_end: int = 6 + 16 * count
    if len(data) < directory_end:
        raise ValueError("ICO 目录被截断")
    ranges: list[tuple[int, int]] = []
    sizes: list[int] = []
    for index in range(count):
        width, height, _, _, planes, bits, length, offset = struct.unpack_from(
            "<BBBBHHII", data, 6 + index * 16
        )
        size: int = width or 256
        if height != width or planes != 1 or bits != 32:
            raise ValueError("ICO 目录字段不正确")
        if offset < directory_end or length < 8 or offset + length > len(data):
            raise ValueError("ICO 图像块边界不正确")
        validate_png(data[offset : offset + length], size)
        sizes.append(size)
        ranges.append((offset, offset + length))
    if sizes != list(APP_SIZES):
        raise ValueError(f"ICO 尺寸不正确：{sizes}")
    ordered: list[tuple[int, int]] = sorted(ranges)
    if any(current[0] < previous[1] for previous, current in zip(ordered, ordered[1:])):
        raise ValueError("ICO 图像块互相重叠")

def validate_icns(data: bytes) -> None:

    if len(data) < 8 or data[:4] != b"icns":
        raise ValueError("ICNS 头不正确")
    if struct.unpack_from(">I", data, 4)[0] != len(data):
        raise ValueError("ICNS 总长度与实际文件不一致")
    offset: int = 8
    expected: list[tuple[int, bytes]] = sorted(ICNS_CHUNK_TYPES.items())
    for expected_size, expected_kind in expected:
        if offset + 8 > len(data):
            raise ValueError("ICNS 块头被截断")
        kind: bytes = data[offset : offset + 4]
        length: int = struct.unpack_from(">I", data, offset + 4)[0]
        if kind != expected_kind or length < 8 or offset + length > len(data):
            raise ValueError("ICNS 块类型或长度不正确")
        validate_png(data[offset + 8 : offset + length], expected_size)
        offset += length
    if offset != len(data):
        raise ValueError("ICNS 存在多余数据")

def validate_outputs(outputs: tuple[Path, ...]) -> None:

    for path in outputs:
        data: bytes = path.read_bytes()
        if path.suffix == ".png":

            if path.parent.name == "apps":
                match: re.Match[str] | None = re.fullmatch(r"(\d+)x(\d+)", path.parent.parent.name)
                if match is None:
                    raise ValueError(f"hicolor 图标路径缺尺寸目录：{path}")
                size: int = int(match.group(1))
            else:
                match = re.fullmatch(r"(\d+)x(\d+)", path.parent.name)
                size = int(match.group(1)) if match is not None else (32 if "@2x" in path.name else 16)
            validate_png(data, size)
        elif path.suffix == ".ico":
            validate_ico(data)
        elif path.suffix == ".icns":
            validate_icns(data)
        else:
            raise ValueError(f"未知产物类型：{path}")

def host_arch() -> str:

    machine: str = platform.machine().lower()
    aliases: dict[str, str] = {"x86_64": "amd64", "amd64": "amd64", "aarch64": "arm64", "arm64": "arm64"}
    if machine not in aliases:
        raise RuntimeError(f"不支持的构建机架构：{platform.machine()}")
    return aliases[machine]

def resvg_asset(version: str, arch: str) -> tuple[str, str]:

    release_arch: str = {"amd64": "x86_64", "arm64": "aarch64"}[arch]
    cache_name: str = f"resvg-{version}-linux-{arch}.tar.gz"
    url: str = f"https://github.com/linebender/resvg/releases/download/v{version}/resvg-linux-{release_arch}.tar.gz"
    return cache_name, url

def ensure_resvg(pins: Mapping[str, str], arch: str) -> Path:

    version: str = pins["RESVG_VERSION"]
    filename, url = resvg_asset(version, arch)
    archive: Path = load_build_packages().fetch(
        filename, url, pins[f"RESVG_LINUX_{arch.upper()}_SHA256"], STAGE_DIR
    )

    output_dir: Path = STAGE_DIR / f"resvg-{version}-linux-{arch}"
    output_dir.mkdir(parents=True, exist_ok=True)
    executable: Path = output_dir / "resvg"
    with tarfile.open(archive, "r:gz") as bundle:
        members: list[tarfile.TarInfo] = bundle.getmembers()
        if len(members) != 1 or members[0].name != "resvg" or not members[0].isfile():
            raise RuntimeError(f"resvg 归档内容不符合预期：{archive}")
        source = bundle.extractfile(members[0])
        if source is None:
            raise RuntimeError(f"无法读取 resvg 归档成员：{archive}")
        with source, executable.open("wb") as target:
            shutil.copyfileobj(source, target)
    executable.chmod(0o755)
    return executable

def render_png(resvg: Path, source: Path, destination: Path, size: int) -> None:

    destination.parent.mkdir(parents=True, exist_ok=True)
    descriptor: int
    temporary_name: str
    descriptor, temporary_name = tempfile.mkstemp(
        prefix=f".{destination.name}.", suffix=".tmp", dir=destination.parent
    )
    os.close(descriptor)
    temporary: Path = Path(temporary_name)
    temporary.unlink()
    try:
        result: subprocess.CompletedProcess[str] = subprocess.run(
            [str(resvg), "--width", str(size), "--height", str(size), str(source), str(temporary)],
            capture_output=True,
            text=True,
            check=False,
        )
        if result.returncode != 0:
            raise RuntimeError(f"resvg 渲染失败：{source} → {destination}，退出码={result.returncode}，stderr={result.stderr}")
        validate_png(temporary.read_bytes(), size)
        os.replace(temporary, destination)
    finally:
        temporary.unlink(missing_ok=True)

def output_paths() -> tuple[Path, ...]:

    tray: tuple[Path, ...] = tuple(
        TRAY_ASSETS_DIR / f"tray-{state}{suffix}.png"
        for state in STATE_COLORS
        for suffix in ("", "@2x")
    )
    hicolor: tuple[Path, ...] = tuple(
        ICON_OUTPUT_DIR / "hicolor" / f"{size}x{size}" / "apps" / "kailash-tunnel-client.png"
        for size in APP_SIZES
    )
    return tray + hicolor + (ICON_OUTPUT_DIR / "kailash-tunnel-client.ico", ICON_OUTPUT_DIR / "kailash-tunnel-client.icns")

def generation_inputs() -> tuple[Path, ...]:

    return (LOGO_PATH, TEMPLATE_PATH, PINS_PATH, Path(__file__).resolve())

def outputs_current(inputs: tuple[Path, ...], outputs: tuple[Path, ...]) -> bool:

    if not all(path.is_file() for path in outputs):
        return False
    try:
        validate_outputs(outputs)
    except (OSError, ValueError):
        return False
    oldest_output: float = min(path.stat().st_mtime_ns for path in outputs)
    return all(path.stat().st_mtime_ns <= oldest_output for path in inputs)

def generate(resvg: Path, force: bool) -> None:

    inputs: tuple[Path, ...] = generation_inputs()
    outputs: tuple[Path, ...] = output_paths()
    if not force and outputs_current(inputs, outputs):
        print("图标产物已是最新，跳过生成")
        return

    paths: tuple[bytes, ...] = extract_logo_paths(LOGO_PATH.read_bytes())
    template: bytes = TEMPLATE_PATH.read_bytes()
    svg_dir: Path = STAGE_DIR / "icons"
    svg_dir.mkdir(parents=True, exist_ok=True)
    for state, color in STATE_COLORS.items():
        svg: Path = svg_dir / f"tray-{state}.svg"
        atomic_write(svg, render_tray_svg(template, paths, color))
        render_png(resvg, svg, TRAY_ASSETS_DIR / f"tray-{state}.png", 16)
        render_png(resvg, svg, TRAY_ASSETS_DIR / f"tray-{state}@2x.png", 32)

    app_images: dict[int, bytes] = {}
    for size in APP_SIZES:
        png: Path = ICON_OUTPUT_DIR / "hicolor" / f"{size}x{size}" / "apps" / "kailash-tunnel-client.png"
        render_png(resvg, LOGO_PATH, png, size)
        app_images[size] = png.read_bytes()
    write_ico(app_images, ICON_OUTPUT_DIR / "kailash-tunnel-client.ico")
    write_icns(app_images, ICON_OUTPUT_DIR / "kailash-tunnel-client.icns")
    print(f"已生成 {len(outputs)} 个图标产物")

def main() -> None:

    parser: argparse.ArgumentParser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--force", action="store_true", help="即使产物已是最新也重新生成")
    args: argparse.Namespace = parser.parse_args()
    if not args.force and outputs_current(generation_inputs(), output_paths()):
        print("图标产物已是最新，跳过生成")
        return
    pins: dict[str, str] = load_build_packages().read_pins(PINS_PATH)
    resvg: Path = ensure_resvg(pins, host_arch())
    generate(resvg, args.force)

if __name__ == "__main__":
    main()
