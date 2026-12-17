#
# Copyright (c) 2026 Yiting Qiang
# SPDX-License-Identifier: BUSL-1.1
#

from pathlib import Path
import re

import pytest

PINS_PATH: Path = Path(__file__).resolve().parents[1] / "pins.env"

VERSION_KEYS: frozenset[str] = frozenset(
    {
        "CHISEL_FORK_VERSION",
        "GO_VERSION",
        "NFPM_VERSION",
        "ZAPP_VERSION",
        "RESVG_VERSION",
        "RSRC_VERSION",
    }
)

EXPECTED_KEYS: frozenset[str] = VERSION_KEYS | frozenset(
    {
        "CHISEL_FORK_DARWIN_AMD64_SHA256",
        "CHISEL_FORK_DARWIN_ARM64_SHA256",
        "CHISEL_FORK_LINUX_AMD64_SHA256",
        "CHISEL_FORK_LINUX_ARM64_SHA256",
        "CHISEL_FORK_WINDOWS_AMD64_SHA256",
        "CHISEL_FORK_WINDOWS_ARM64_SHA256",
        "GO_LINUX_AMD64_SHA256",
        "GO_LINUX_ARM64_SHA256",
        "NFPM_LINUX_AMD64_SHA256",
        "NFPM_LINUX_ARM64_SHA256",
        "ZAPP_LINUX_AMD64_SHA256",
        "ZAPP_LINUX_ARM64_SHA256",
        "RESVG_LINUX_AMD64_SHA256",
        "RESVG_LINUX_ARM64_SHA256",
        "RSRC_LINUX_AMD64_SHA256",
        "RSRC_LINUX_ARM64_SHA256",
    }
)

EXPECTED_CHISEL_SHA256: dict[str, str] = {
    "CHISEL_FORK_DARWIN_AMD64_SHA256": "032313fa497ccd91b3b90292782e1835713be50099933c9a193092519e7d2df7",
    "CHISEL_FORK_DARWIN_ARM64_SHA256": "8c1df717ee81363d22ee24342b40db3dbff9e3d152341de20255d6be1a00ec53",
    "CHISEL_FORK_LINUX_AMD64_SHA256": "58236b516869dec75daff60cc3e9cd850d50b40817d51d6631044f96a56cfe9b",
    "CHISEL_FORK_LINUX_ARM64_SHA256": "0efb423774dd11c6e5d97969dee0549232ed3ebb5f9fd1b171ec8dd5f0e53960",
    "CHISEL_FORK_WINDOWS_AMD64_SHA256": "001e83cae777fee65fbf436cbc98d2b325345d9f6d5c060c1926fd5e3a4686b4",
    "CHISEL_FORK_WINDOWS_ARM64_SHA256": "b6f50eb556d33a65013a88d7d062bdaebd74392fc087118ed240ee1316e708f7",
}

SHA256_RE: re.Pattern[str] = re.compile(r"[0-9a-f]{64}")

@pytest.fixture
def pins() -> dict[str, str]:

    values: dict[str, str] = {}
    lines: list[str] = PINS_PATH.read_text(encoding="utf-8").splitlines()
    for line_number, raw_line in enumerate(lines, 1):
        line: str = raw_line.strip()
        if not line or line.startswith("#"):
            continue
        key, separator, value = line.partition("=")
        assert separator, f"第 {line_number} 行不是 KEY=VALUE：{raw_line!r}"
        key = key.strip()
        value = value.strip()
        assert key, f"第 {line_number} 行的键为空"
        assert key not in values, f"重复键：{key}"
        assert value, f"键 {key} 的值为空"
        values[key] = value
    return values

def test_contains_exactly_the_required_keys(pins: dict[str, str]) -> None:

    assert set(pins) == EXPECTED_KEYS

def test_values_are_present_and_not_abbreviated(pins: dict[str, str]) -> None:

    for key, value in pins.items():
        assert value, f"{key} 为空"
        assert "..." not in value and "…" not in value, f"{key} 含省略号：{value!r}"

@pytest.mark.parametrize("key", sorted(EXPECTED_CHISEL_SHA256))
def test_chisel_hashes_match_design(pins: dict[str, str], key: str) -> None:

    assert pins[key] == EXPECTED_CHISEL_SHA256[key]

@pytest.mark.parametrize("key", sorted(key for key in EXPECTED_KEYS if key.endswith("_SHA256")))
def test_all_sha256_values_are_complete_lowercase_hex(pins: dict[str, str], key: str) -> None:

    assert SHA256_RE.fullmatch(pins[key]), f"{key} 不是 64 位小写十六进制：{pins[key]!r}"

@pytest.mark.parametrize("key", sorted(VERSION_KEYS))
def test_versions_have_no_v_prefix(pins: dict[str, str], key: str) -> None:

    assert not pins[key].startswith("v"), f"{key} 不应以 v 开头：{pins[key]!r}"
