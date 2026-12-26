#
# Copyright (c) 2026 Yiting Qiang
# SPDX-License-Identifier: BUSL-1.1
#

from __future__ import annotations

import importlib.util
from collections.abc import Iterator
from importlib.machinery import ModuleSpec
import os
from pathlib import Path
import struct
import subprocess
import sys
from types import ModuleType
from typing import Callable, Protocol, cast
import zlib

import pytest

ICONS_DIR: Path = Path(__file__).resolve().parents[1] / "packaging" / "icons"
GEN_ICONS_PATH: Path = ICONS_DIR / "gen-icons.py"
LOGO_PATH: Path = Path(__file__).resolve().parents[2] / "brand" / "kailash-logo-color.svg"

REPO_ROOT: Path = Path(__file__).resolve().parents[2]

class GenIcons(Protocol):

    ICON_OUTPUT_DIR: Path

    def output_paths(self) -> tuple[Path, ...]: ...

    def extract_logo_paths(self, source: bytes) -> tuple[bytes, ...]: ...

    def extract_logo_defs(self, source: bytes) -> bytes: ...

    def render_tray_svg(
        self, template: bytes, defs: bytes, paths: tuple[bytes, ...], state_color: str
    ) -> bytes: ...

    def write_ico(self, images: dict[int, bytes], destination: Path) -> None: ...

    def write_icns(self, images: dict[int, bytes], destination: Path) -> None: ...

    def outputs_current(self, inputs: tuple[Path, ...], outputs: tuple[Path, ...]) -> bool: ...

    def generate(self, resvg: Path, force: bool) -> None: ...

    def main(self) -> None: ...

def load_module() -> ModuleType:

    spec: ModuleSpec | None = importlib.util.spec_from_file_location("gen_icons_under_test", GEN_ICONS_PATH)
    assert spec is not None and spec.loader is not None
    module: ModuleType = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(module)
    return module

@pytest.fixture
def envtools_stub(tmp_path: Path) -> Iterator[ModuleType]:

    stub_file: Path = tmp_path / "envtools-stub.py"
    stub_file.write_text("# envtools 桩（__file__ 锚点，不存在 resvg 钉版常量）\n", encoding="utf-8")
    stub: ModuleType = ModuleType("envtools")
    stub.__file__ = str(stub_file)

    def unconfigured_resvg_bin() -> Path:

        raise AssertionError("测试没有配置 envtools 桩的 resvg_bin")

    setattr(stub, "resvg_bin", unconfigured_resvg_bin)
    original: ModuleType | None = sys.modules.get("envtools")
    sys.modules["envtools"] = stub
    try:
        yield stub
    finally:
        if original is None:
            del sys.modules["envtools"]
        else:
            sys.modules["envtools"] = original

def png_chunk(kind: bytes, data: bytes) -> bytes:

    return struct.pack(">I", len(data)) + kind + data + struct.pack(">I", zlib.crc32(kind + data))

def make_png(width: int, height: int) -> bytes:

    header: bytes = struct.pack(">IIBBBBB", width, height, 8, 6, 0, 0, 0)
    pixels: bytes = (b"\x00" + b"\x00" * width * 4) * height
    return b"\x89PNG\r\n\x1a\n" + png_chunk(b"IHDR", header) + png_chunk(b"IDAT", zlib.compress(pixels)) + png_chunk(b"IEND", b"")

def stage_fake_resvg(tmp_path: Path, stub: ModuleType) -> Path:

    resvg: Path = tmp_path / "tools" / "resvg" / "0.51.0" / "resvg"
    resvg.parent.mkdir(parents=True)
    resvg.write_text("#!/bin/sh\necho fake-resvg\n", encoding="utf-8")
    resvg.chmod(0o755)
    setattr(stub, "resvg_bin", lambda: resvg)
    return resvg

def test_icon_output_dir_is_the_committed_location() -> None:

    module: ModuleType = load_module()

    assert cast(GenIcons, module).ICON_OUTPUT_DIR == ICONS_DIR / "prebuilt"

def test_output_paths_are_not_ignored_by_git() -> None:

    paths: tuple[Path, ...] = cast(GenIcons, load_module()).output_paths()
    assert paths

    for path in paths:
        result: subprocess.CompletedProcess[bytes] = subprocess.run(
            ["git", "-C", str(REPO_ROOT), "check-ignore", "-q", str(path)],
            capture_output=True,
            check=False,
        )
        assert result.returncode != 0, (
            f"{path} 被 gitignore 忽略，图标产物入库被挡（落点不该落进 ignore 区）"
        )

def test_main_uses_envtools_fixed_resvg_path(
    tmp_path: Path, monkeypatch: pytest.MonkeyPatch, envtools_stub: ModuleType
) -> None:

    module: ModuleType = load_module()
    resvg: Path = stage_fake_resvg(tmp_path, envtools_stub)

    tray: Path = tmp_path / "tray"
    icons: Path = tmp_path / "icons"
    stage: Path = tmp_path / "stage"
    monkeypatch.setattr(module, "TRAY_ASSETS_DIR", tray)
    monkeypatch.setattr(module, "ICON_OUTPUT_DIR", icons)
    monkeypatch.setattr(module, "STAGE_DIR", stage)
    used: list[Path] = []

    def fake_render(resvg_bin: Path, source: Path, destination: Path, size: int) -> None:

        used.append(resvg_bin)
        destination.parent.mkdir(parents=True, exist_ok=True)
        destination.write_bytes(make_png(size, size))

    monkeypatch.setattr(module, "render_png", fake_render)
    monkeypatch.setattr(sys, "argv", ["gen-icons.py"])

    cast(GenIcons, module).main()

    assert used and all(path == resvg for path in used)
    assert (icons / "kailash-tunnel-client.ico").is_file()
    assert (icons / "kailash-tunnel-client.icns").is_file()

def test_main_fails_fast_when_resvg_missing(
    tmp_path: Path, monkeypatch: pytest.MonkeyPatch, envtools_stub: ModuleType
) -> None:

    module: ModuleType = load_module()

    def missing_resvg_bin() -> Path:

        raise SystemExit(
            "[envtools] ✗ resvg 缺失——先跑 `venv/bin/python env.py` 供给九工具，或手工放置钉版"
        )

    setattr(envtools_stub, "resvg_bin", missing_resvg_bin)
    monkeypatch.setattr(module, "TRAY_ASSETS_DIR", tmp_path / "tray")
    monkeypatch.setattr(module, "ICON_OUTPUT_DIR", tmp_path / "icons")
    monkeypatch.setattr(module, "STAGE_DIR", tmp_path / "stage")
    monkeypatch.setattr(sys, "argv", ["gen-icons.py"])

    with pytest.raises(SystemExit, match="env.py"):
        cast(GenIcons, module).main()

def prepare_outputs(tmp_path: Path, monkeypatch: pytest.MonkeyPatch) -> tuple[ModuleType, tuple[Path, ...]]:

    module: ModuleType = load_module()
    gen: GenIcons = cast(GenIcons, module)
    tray: Path = tmp_path / "tray"
    icons: Path = tmp_path / "icons"
    monkeypatch.setattr(module, "TRAY_ASSETS_DIR", tray)
    monkeypatch.setattr(module, "ICON_OUTPUT_DIR", icons)
    state: str
    for state in ("green", "yellow", "red"):
        tray.mkdir(parents=True, exist_ok=True)
        (tray / f"tray-{state}.png").write_bytes(make_png(16, 16))
        (tray / f"tray-{state}@2x.png").write_bytes(make_png(32, 32))
    images: dict[int, bytes] = {}
    size: int
    for size in (16, 24, 32, 48, 64, 128, 256):
        path: Path = icons / "hicolor" / f"{size}x{size}" / "apps" / "kailash-tunnel-client.png"
        path.parent.mkdir(parents=True, exist_ok=True)
        images[size] = make_png(size, size)
        path.write_bytes(images[size])
    gen.write_ico(images, icons / "kailash-tunnel-client.ico")
    gen.write_icns(images, icons / "kailash-tunnel-client.icns")
    return module, gen.output_paths()

def test_extract_logo_paths_preserves_source_bytes() -> None:

    gen: GenIcons = cast(GenIcons, load_module())
    source: bytes = LOGO_PATH.read_bytes()

    paths: tuple[bytes, ...] = gen.extract_logo_paths(source)

    assert len(paths) == 4
    position: int = 0
    path: bytes
    for path in paths:
        position = source.index(path, position) + len(path)

def test_extract_logo_defs_preserves_source_bytes() -> None:

    gen: GenIcons = cast(GenIcons, load_module())
    source: bytes = LOGO_PATH.read_bytes()

    defs: bytes = gen.extract_logo_defs(source)

    assert b"<linearGradient" in defs
    assert source.count(defs) == 1

def test_extract_logo_defs_ignores_xml_comments_and_rejects_missing() -> None:

    gen: GenIcons = cast(GenIcons, load_module())

    assert gen.extract_logo_defs(b'<svg><!-- <defs/> --><defs><x/></defs></svg>') == b"<defs><x/></defs>"
    with pytest.raises(ValueError, match="defs"):
        gen.extract_logo_defs(b'<svg xmlns="http://www.w3.org/2000/svg"></svg>')
    with pytest.raises(ValueError, match="defs"):
        gen.extract_logo_defs(b"<svg><defs/><defs/></svg>")

def test_extract_logo_paths_ignores_xml_comments() -> None:

    gen: GenIcons = cast(GenIcons, load_module())
    source: bytes = b'<svg><!-- <path d="comment"/> --><path d="real"/></svg>'

    assert gen.extract_logo_paths(source) == (b'<path d="real"/>',)

def test_extract_logo_paths_rejects_missing_paths() -> None:

    gen: GenIcons = cast(GenIcons, load_module())

    with pytest.raises(ValueError, match="path"):
        gen.extract_logo_paths(b'<svg xmlns="http://www.w3.org/2000/svg"></svg>')

def test_tray_svg_preserves_paths_and_only_state_fill_differs() -> None:

    gen: GenIcons = cast(GenIcons, load_module())
    template: bytes = (ICONS_DIR / "tray-template.svg").read_bytes()
    source: bytes = LOGO_PATH.read_bytes()
    defs: bytes = gen.extract_logo_defs(source)
    paths: tuple[bytes, ...] = gen.extract_logo_paths(source)

    rendered: dict[str, bytes] = {
        color: gen.render_tray_svg(template, defs, paths, color)
        for color in ("#2fb344", "#e0a800", "#e5484d")
    }

    svg: bytes
    for svg in rendered.values():
        assert defs in svg
        assert b'<g transform="translate(3.12,3.12) scale(0.74)">' in svg
        assert b"\n    ".join(paths) in svg
        assert b'cx="19.2" cy="19.2" r="5.6"' in svg
    normalized: set[bytes] = {
        svg.replace(color.encode(), b"{{STATE_COLOR}}") for color, svg in rendered.items()
    }
    assert len(normalized) == 1

def test_tray_svg_does_not_replace_placeholders_inside_paths() -> None:

    gen: GenIcons = cast(GenIcons, load_module())
    template: bytes = b'<svg>{{LOGO_DEFS}}<circle fill="{{STATE_COLOR}}"/>{{LOGO_PATHS}}</svg>'
    defs: bytes = b"<defs><linearGradient id=\"g\"/></defs>"
    path: bytes = b'<path d="M{{STATE_COLOR}} {{LOGO_PATHS}}"/>'

    rendered: bytes = gen.render_tray_svg(template, defs, (path,), "#2fb344")

    assert rendered == b'<svg><defs><linearGradient id="g\"/></defs><circle fill="#2fb344"/><path d="M{{STATE_COLOR}} {{LOGO_PATHS}}"/></svg>'

def test_write_ico_contains_all_png_sizes(tmp_path: Path) -> None:

    gen: GenIcons = cast(GenIcons, load_module())
    images: dict[int, bytes] = {size: make_png(size, size) for size in (16, 32, 256)}
    destination: Path = tmp_path / "icon.ico"

    gen.write_ico(images, destination)

    assert destination.stat().st_mode & 0o777 == 0o644
    data: bytes = destination.read_bytes()
    reserved, image_type, count = struct.unpack_from("<HHH", data)
    assert (reserved, image_type, count) == (0, 1, 3)
    sizes: list[int] = []
    index: int
    for index in range(count):
        width, height, _, _, planes, bits, length, offset = struct.unpack_from("<BBBBHHII", data, 6 + index * 16)
        assert planes == 1 and bits == 32
        assert width == height
        sizes.append(width or 256)
        assert data[offset : offset + 8] == b"\x89PNG\r\n\x1a\n"
        assert data[offset + 16 : offset + 24] == struct.pack(">II", width or 256, height or 256)
        assert len(data[offset : offset + length]) == length
    assert sizes == [16, 32, 256]

def test_write_icns_uses_png_chunk_types(tmp_path: Path) -> None:

    gen: GenIcons = cast(GenIcons, load_module())
    images: dict[int, bytes] = {size: make_png(size, size) for size in (16, 32, 128, 256)}
    destination: Path = tmp_path / "icon.icns"

    gen.write_icns(images, destination)

    assert destination.stat().st_mode & 0o777 == 0o644
    data: bytes = destination.read_bytes()
    assert data[:4] == b"icns"
    assert struct.unpack_from(">I", data, 4)[0] == len(data)
    offset: int = 8
    chunks: dict[bytes, int] = {}
    while offset < len(data):
        kind: bytes = data[offset : offset + 4]
        length: int = struct.unpack_from(">I", data, offset + 4)[0]
        payload: bytes = data[offset + 8 : offset + length]
        assert payload[:8] == b"\x89PNG\r\n\x1a\n"
        width, height = struct.unpack_from(">II", payload, 16)
        assert width == height
        chunks[kind] = width
        offset += length
    assert offset == len(data)
    assert chunks == {b"icp4": 16, b"icp5": 32, b"ic07": 128, b"ic08": 256}

@pytest.mark.parametrize("corruption", ["icns", "ico", "png"])
def test_outputs_current_rejects_truncated_artifacts(
    tmp_path: Path, monkeypatch: pytest.MonkeyPatch, corruption: str
) -> None:

    module: ModuleType
    module, outputs = prepare_outputs(tmp_path, monkeypatch)
    target: Path = next(
        path
        for path in outputs
        if path.suffix == f".{corruption}" or (corruption == "png" and path.suffix == ".png")
    )
    target.write_bytes(target.read_bytes()[:-1])

    assert not cast(GenIcons, module).outputs_current((), outputs)

def test_generate_rebuilds_truncated_icns(
    tmp_path: Path, monkeypatch: pytest.MonkeyPatch, envtools_stub: ModuleType
) -> None:

    module: ModuleType
    module, outputs = prepare_outputs(tmp_path, monkeypatch)
    icns: Path = next(path for path in outputs if path.suffix == ".icns")
    icns.write_bytes(icns.read_bytes()[:-1])
    calls: list[tuple[Path, Path, Path]] = []

    def fake_render(resvg: Path, source: Path, destination: Path, size: int) -> None:

        calls.append((resvg, source, destination))
        destination.parent.mkdir(parents=True, exist_ok=True)
        destination.write_bytes(make_png(size, size))

    monkeypatch.setattr(module, "render_png", fake_render)
    fake_resvg: Path = tmp_path / "fake-resvg"

    cast(GenIcons, module).generate(fake_resvg, False)

    assert len(calls) == 13
    assert icns.read_bytes()[:4] == b"icns"
    assert cast(GenIcons, module).outputs_current((), outputs)

def test_main_skips_offline_when_outputs_are_current(
    tmp_path: Path, monkeypatch: pytest.MonkeyPatch, envtools_stub: ModuleType
) -> None:

    module: ModuleType = load_module()

    def current(inputs: tuple[Path, ...], outputs: tuple[Path, ...]) -> bool:

        return True

    def unexpected(*args: object, **kwargs: object) -> None:

        raise AssertionError("最新产物不应消费 resvg")

    monkeypatch.setattr(module, "outputs_current", current)
    setattr(envtools_stub, "resvg_bin", unexpected)
    monkeypatch.setattr(sys, "argv", ["gen-icons.py"])

    cast(GenIcons, module).main()

def test_write_icns_replaces_atomically_from_same_directory(
    tmp_path: Path, monkeypatch: pytest.MonkeyPatch
) -> None:

    module: ModuleType = load_module()
    gen: GenIcons = cast(GenIcons, module)
    destination: Path = tmp_path / "icon.icns"
    destination.write_bytes(b"old")
    images: dict[int, bytes] = {size: make_png(size, size) for size in (16, 32, 128, 256)}
    replacements: list[tuple[Path, Path]] = []
    real_replace: Callable[[Path, Path], None] = os.replace

    def replace(source: Path, target: Path) -> None:

        assert destination.read_bytes() == b"old"
        assert source.parent == destination.parent
        replacements.append((source, target))
        real_replace(source, target)

    monkeypatch.setattr("os.replace", replace)

    gen.write_icns(images, destination)

    assert len(replacements) == 1
    assert destination.read_bytes()[:4] == b"icns"
    assert list(tmp_path.iterdir()) == [destination]
