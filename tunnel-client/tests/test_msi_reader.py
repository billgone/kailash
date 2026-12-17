#
# Copyright (c) 2026 Yiting Qiang
# SPDX-License-Identifier: BUSL-1.1
#

from __future__ import annotations

import hashlib
import resource
import struct
import sys
import time
from pathlib import Path

import pytest

TESTS_DIR = Path(__file__).resolve().parent
TUNNEL_DIR = TESTS_DIR.parent
if str(TUNNEL_DIR) not in sys.path:
    sys.path.insert(0, str(TUNNEL_DIR))

import msi_reader  # noqa: E402  （msi_reader 在 tunnel-client/ 下；pytest 只把 tests/ 放上 sys.path）
from msi_reader import (  # noqa: E402
    MsiError,
    MsiSignatureError,
    MsiStructureError,
    MsiTruncatedError,
    MsiUnsupportedError,
    TableData,
    list_streams,
    list_tables,
    read_summary,
    read_table,
)

FIXTURES_DIR: Path = TESTS_DIR / "fixtures" / "msi"
SAMPLE_PATH: Path = FIXTURES_DIR / "sample-win-amd64.msi"

SAMPLE_SHA256: str = "6ff1737ac8a03617c3fb07a30b2d7e73e700c57ca33d96aaa6152c8d0f123375"
SAMPLE_SIZE: int = SAMPLE_PATH.stat().st_size

SAMPLE_POOL_CODEPAGE: int = 0
VARIANT_POOL_CODEPAGES: dict[str, int] = {
    "latin1-x64": 65001,
    "cjk-arm64": 65001,
    "bigstring-x64": 0,
}

BASELINE_TABLE_NAMES: list[str] = [
    line
    for line in (FIXTURES_DIR / "msiinfo" / "sample" / "tables.msiinfo")
    .read_text(encoding="utf-8")
    .split("\n")
    if line
]

SECTOR_SIZE: int = 512
MINI_SECTOR_SIZE: int = 64
MINI_CUTOFF: int = 4096
ENDOFCHAIN: int = 0xFFFFFFFE
FREESECT: int = 0xFFFFFFFF

SUMINFO_NAMES: tuple[tuple[int, str], ...] = (
    (2, "Title"),
    (3, "Subject"),
    (4, "Author"),
    (5, "Keywords"),
    (6, "Comments"),
    (7, "Template"),
    (8, "Last author"),
    (9, "Revision number (UUID)"),
    (10, "Edittime"),
    (11, "Last printed"),
    (12, "Created"),
    (13, "Last saved"),
    (14, "Version"),
    (15, "Source"),
    (16, "Restrict"),
    (17, "Thumbnail"),
    (18, "Application"),
    (19, "Security"),
)

FILETIME_PIDS: frozenset[int] = frozenset({10, 11, 12, 13})

BASELINE_TZ_OFFSET_SECONDS: int = 8 * 3600
CTIME_DAYS: tuple[str, ...] = ("Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun")
CTIME_MONTHS: tuple[str, ...] = (
    "Jan", "Feb", "Mar", "Apr", "May", "Jun",
    "Jul", "Aug", "Sep", "Oct", "Nov", "Dec",
)

def codec_name(codepage: int) -> str:

    if codepage == 0:
        return "ascii"
    if codepage == 65001:
        return "utf-8"
    return f"cp{codepage}"

def column_type_string(bits: int) -> str:

    if bits & ~0x1000 == 0x0900:
        letter = "v"
    elif bits & 0x0200:
        letter = "l"
    elif bits & 0x8000:
        letter = "f"
    elif bits & 0x0800:
        letter = "g" if bits & 0x4000 else "s"
    else:
        letter = "j" if bits & 0x4000 else "i"
    if bits & 0x1000:
        letter = letter.upper()
    return f"{letter}{bits & 0xff}"

def render_table_export(table: TableData) -> bytes:

    lines: list[bytes] = []

    def line(cells: list[str]) -> None:
        lines.append(("\t".join(cells) + "\r\n").encode("utf-8"))

    line(list(table.columns))
    line([column_type_string(bits) for bits in table.column_types])
    key_columns = [
        name for name, bits in zip(table.columns, table.column_types) if bits & 0x2000
    ]
    line([table.name, *key_columns])
    for row in table.rows:
        line(["" if cell is None else str(cell) for cell in row])
    return b"".join(lines)

def filetime_ctime_string(filetime: int) -> str:

    seconds = filetime // 10_000_000 - 134774 * 86400 + BASELINE_TZ_OFFSET_SECONDS
    parts = time.gmtime(seconds)
    return (
        f"{CTIME_DAYS[parts.tm_wday]} {CTIME_MONTHS[parts.tm_mon - 1]} {parts.tm_mday:2d}"
        f" {parts.tm_hour:02d}:{parts.tm_min:02d}:{parts.tm_sec:02d} {parts.tm_year}"
    )

def filetime_export_string(filetime: int) -> str:

    seconds = filetime // 10_000_000 - 134774 * 86400 + BASELINE_TZ_OFFSET_SECONDS
    parts = time.gmtime(seconds)
    return (
        f"{parts.tm_year}/{parts.tm_mon:02d}/{parts.tm_mday:02d}"
        f" {parts.tm_hour:02d}:{parts.tm_min:02d}:{parts.tm_sec:02d}"
    )

def summary_codepage(summary: dict[int, str | int]) -> int:

    codepage = summary.get(1, 0)
    if not isinstance(codepage, int):
        raise AssertionError(f"代码页属性应是整数，实际 {codepage!r}")
    return codepage

def render_suminfo(summary: dict[int, str | int]) -> bytes:

    codec = codec_name(summary_codepage(summary))
    lines: list[bytes] = []
    for pid, name in SUMINFO_NAMES:
        if pid not in summary:
            continue
        value = summary[pid]
        if pid in FILETIME_PIDS:
            if not isinstance(value, int):
                raise AssertionError(f"编号 {pid} 应是 FILETIME 整数，实际 {value!r}")
            lines.append(f"{name}: {filetime_ctime_string(value)}\n".encode(codec))
        elif isinstance(value, str):
            lines.append(f"{name}: {value}\n".encode(codec))
        else:
            lines.append(f"{name}: {value} ({value:x})\n".encode(codec))
    return b"".join(lines)

def render_summaryinfo_export(summary: dict[int, str | int]) -> bytes:

    codec = codec_name(summary_codepage(summary))
    out = bytearray(b"PropertyId\tValue\r\ni2\tl255\r\n_SummaryInformation\tPropertyId\r\n")
    for pid in sorted(summary):
        value = summary[pid]
        if pid in FILETIME_PIDS:
            if not isinstance(value, int):
                raise AssertionError(f"编号 {pid} 应是 FILETIME 整数，实际 {value!r}")
            cell: bytes = filetime_export_string(value).encode(codec)
        elif isinstance(value, str):
            cell = value.encode(codec)
        else:
            cell = str(value).encode(codec)
        out += f"{pid}\t".encode("ascii") + cell + b"\r\n"
    return bytes(out)

def render_force_codepage(pool_codepage: int) -> bytes:

    return f"\r\n\r\n{pool_codepage}\t_ForceCodepage\r\n\0".encode("utf-8")

def read_baseline(*parts: str) -> bytes:

    return (FIXTURES_DIR / "msiinfo").joinpath(*parts).read_bytes()

def variant_path(name: str) -> Path:
    return FIXTURES_DIR / "variants" / f"{name}.msi"

NAME_ALPHABET: str = "0123456789ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz._"

def encode_stream_name(name: str, *, table: bool) -> str:

    if name.startswith("\x05"):
        return name
    units: list[int] = [0x4840] if table else []
    position = 0
    while position < len(name):
        first = NAME_ALPHABET.index(name[position])
        if position + 1 < len(name) and name[position + 1] in NAME_ALPHABET:
            second = NAME_ALPHABET.index(name[position + 1])
            units.append(0x3800 + first + second * 64)
            position += 2
        else:
            units.append(0x4800 + first)
            position += 1
    return "".join(chr(unit) for unit in units)

class _DirEntry:

    def __init__(self, name: str, kind: int, start: int, size: int) -> None:
        self.name = name
        self.kind = kind
        self.start = start
        self.size = size
        self.left = FREESECT
        self.right = FREESECT
        self.child = FREESECT

    def encode(self) -> bytes:
        raw = bytearray(128)
        encoded_name = self.name.encode("utf-16-le")
        raw[: len(encoded_name)] = encoded_name
        struct.pack_into("<H", raw, 64, len(encoded_name) + 2)
        raw[66] = self.kind
        struct.pack_into("<III", raw, 68, self.left, self.right, self.child)
        struct.pack_into("<I", raw, 116, self.start)
        struct.pack_into("<Q", raw, 120, self.size)
        return bytes(raw)

def _link_bst(entries: list[_DirEntry], ids: list[int], lo: int, hi: int) -> int:

    if lo > hi:
        return FREESECT
    mid = (lo + hi) // 2
    entries[ids[mid]].left = _link_bst(entries, ids, lo, mid - 1)
    entries[ids[mid]].right = _link_bst(entries, ids, mid + 1, hi)
    return ids[mid]

def build_compound_file(
    streams: dict[str, bytes],
    storages: dict[str, dict[str, bytes]] | None = None,
) -> bytes:

    storage_map = storages or {}

    qualified_streams: dict[str, bytes] = {}
    for name, content in streams.items():
        qualified_streams[name] = content
    for storage_name, members in storage_map.items():
        for member_name, content in members.items():
            qualified_streams[f"{storage_name}/{member_name}"] = content

    mini_data = bytearray()
    minifat: list[int] = []
    mini_start: dict[str, int] = {}
    for name, content in qualified_streams.items():
        if len(content) >= MINI_CUTOFF:
            continue
        if not content:
            mini_start[name] = ENDOFCHAIN
            continue
        start = len(mini_data) // MINI_SECTOR_SIZE
        units = -(-len(content) // MINI_SECTOR_SIZE)
        mini_data += content
        mini_data += b"\x00" * (units * MINI_SECTOR_SIZE - len(content))
        for unit in range(start, start + units - 1):
            minifat.append(unit + 1)
        minifat.append(ENDOFCHAIN)
        mini_start[name] = start

    entries: list[_DirEntry] = [_DirEntry("Root Entry", 5, ENDOFCHAIN, len(mini_data))]
    stream_entry: dict[str, _DirEntry] = {}
    for name in streams:
        entry = _DirEntry(encode_stream_name(name, table=True), 2, ENDOFCHAIN, len(streams[name]))
        stream_entry[name] = entry
        entries.append(entry)
    storage_entry: dict[str, _DirEntry] = {}
    member_ids: dict[str, list[int]] = {}
    for storage_name, members in storage_map.items():
        entry = _DirEntry(storage_name, 1, ENDOFCHAIN, 0)
        storage_entry[storage_name] = entry
        entries.append(entry)
        ids: list[int] = []
        for member_name, content in members.items():
            member = _DirEntry(
                encode_stream_name(member_name, table=True), 2, ENDOFCHAIN, len(content)
            )
            stream_entry[f"{storage_name}/{member_name}"] = member
            entries.append(member)
            ids.append(len(entries) - 1)
        member_ids[storage_name] = ids
    for name, unit in mini_start.items():
        stream_entry[name].start = unit

    sectors: list[bytes] = []
    entries_per_sector = SECTOR_SIZE // 128
    padded_count = -(-len(entries) // entries_per_sector) * entries_per_sector
    while len(entries) < padded_count:
        entries.append(_DirEntry("", 0, ENDOFCHAIN, 0))
    raw_dir = b"".join(entry.encode() for entry in entries)
    dir_sector_count = len(raw_dir) // SECTOR_SIZE
    first_dir_sector = len(sectors)
    sectors.extend(
        raw_dir[at : at + SECTOR_SIZE] for at in range(0, len(raw_dir), SECTOR_SIZE)
    )

    minifat_bytes = b"".join(struct.pack("<I", value) for value in minifat)
    minifat_sector_count = -(-len(minifat_bytes) // SECTOR_SIZE)
    first_minifat_sector = ENDOFCHAIN
    if minifat_bytes:
        first_minifat_sector = len(sectors)
        padded_minifat = minifat_bytes + b"\x00" * (
            minifat_sector_count * SECTOR_SIZE - len(minifat_bytes)
        )
        sectors.extend(
            padded_minifat[at : at + SECTOR_SIZE]
            for at in range(0, len(padded_minifat), SECTOR_SIZE)
        )

    chains: dict[str, list[int]] = {}
    for name, content in qualified_streams.items():
        if len(content) < MINI_CUTOFF:
            continue
        first = len(sectors)
        count = -(-len(content) // SECTOR_SIZE)
        padded_content = content + b"\x00" * (count * SECTOR_SIZE - len(content))
        sectors.extend(
            padded_content[at : at + SECTOR_SIZE]
            for at in range(0, len(padded_content), SECTOR_SIZE)
        )
        chains[name] = list(range(first, first + count))
        stream_entry[name].start = first

    if mini_data:
        first = len(sectors)
        count = -(-len(mini_data) // SECTOR_SIZE)
        padded_mini = bytes(mini_data) + b"\x00" * (count * SECTOR_SIZE - len(mini_data))
        sectors.extend(
            padded_mini[at : at + SECTOR_SIZE] for at in range(0, len(padded_mini), SECTOR_SIZE)
        )
        chains["<mini-container>"] = list(range(first, first + count))
        entries[0].start = first

    root_ids: list[int] = []
    ordered_names = sorted(streams, key=lambda item: tuple(encode_stream_name(item, table=True)))
    ordered_names += sorted(storage_map, key=lambda item: tuple(encode_stream_name(item, table=False)))
    id_by_identity: dict[int, int] = {}
    for index, entry in enumerate(entries):
        id_by_identity[id(entry)] = index
    for name in ordered_names:
        entry = storage_entry[name] if name in storage_entry else stream_entry[name]
        root_ids.append(id_by_identity[id(entry)])
    entries[0].child = _link_bst(entries, root_ids, 0, len(root_ids) - 1)
    for storage_name, ids in member_ids.items():
        storage_entry[storage_name].child = _link_bst(entries, ids, 0, len(ids) - 1)
    raw_dir = b"".join(entry.encode() for entry in entries)
    for index in range(dir_sector_count):
        sectors[first_dir_sector + index] = raw_dir[
            index * SECTOR_SIZE : (index + 1) * SECTOR_SIZE
        ]

    num_fat_sectors = 1
    while 1 + len(sectors) + num_fat_sectors > num_fat_sectors * (SECTOR_SIZE // 4):
        num_fat_sectors += 1
    fat: list[int] = [FREESECT] * (num_fat_sectors * (SECTOR_SIZE // 4))
    for chain in chains.values():
        for index, sector in enumerate(chain):
            fat[sector] = chain[index + 1] if index + 1 < len(chain) else ENDOFCHAIN
    for offset in range(dir_sector_count):
        sector = first_dir_sector + offset
        fat[sector] = sector + 1 if offset + 1 < dir_sector_count else ENDOFCHAIN
    for offset in range(minifat_sector_count):
        sector = first_minifat_sector + offset
        fat[sector] = sector + 1 if offset + 1 < minifat_sector_count else ENDOFCHAIN

    first_fat_sector = len(sectors)
    fat_sectors = list(range(first_fat_sector, first_fat_sector + num_fat_sectors))
    fat_bytes = b"".join(struct.pack("<I", value) for value in fat)
    sectors.extend(
        fat_bytes[at : at + SECTOR_SIZE] for at in range(0, len(fat_bytes), SECTOR_SIZE)
    )

    header_difat: list[int] = [FREESECT] * 109
    extra = fat_sectors[109:]
    num_difat_sectors = 0
    first_difat_sector = ENDOFCHAIN
    if extra:
        per_sector = SECTOR_SIZE // 4 - 1
        num_difat_sectors = -(-len(extra) // per_sector)
        cont_numbers: list[int] = []
        for _ in range(num_difat_sectors):
            cont_numbers.append(len(sectors))
            sectors.append(b"\x00" * SECTOR_SIZE)
        first_difat_sector = cont_numbers[0]
        for index, number in enumerate(cont_numbers):
            chunk = extra[index * per_sector : (index + 1) * per_sector]
            payload = list(chunk) + [FREESECT] * (per_sector - len(chunk))
            nxt = cont_numbers[index + 1] if index + 1 < len(cont_numbers) else ENDOFCHAIN
            cont_content = bytearray(SECTOR_SIZE)
            struct.pack_into(f"<{per_sector}I", cont_content, 0, *payload)
            struct.pack_into("<I", cont_content, SECTOR_SIZE - 4, nxt)
            sectors[number] = bytes(cont_content)
    for index, number in enumerate(fat_sectors[:109]):
        header_difat[index] = number
    assert 1 + len(sectors) <= num_fat_sectors * (SECTOR_SIZE // 4), "拼装错误：FAT 罩不住全部扇区"

    header = bytearray(SECTOR_SIZE)
    header[0:8] = b"\xd0\xcf\x11\xe0\xa1\xb1\x1a\xe1"
    struct.pack_into("<H", header, 24, 0x003E)
    struct.pack_into("<H", header, 26, 3)
    struct.pack_into("<H", header, 28, 0xFFFE)
    struct.pack_into("<H", header, 30, 9)
    struct.pack_into("<H", header, 32, 6)
    struct.pack_into("<I", header, 44, num_fat_sectors)
    struct.pack_into("<I", header, 48, first_dir_sector)
    struct.pack_into("<I", header, 56, MINI_CUTOFF)
    struct.pack_into("<I", header, 60, first_minifat_sector)
    struct.pack_into("<I", header, 64, minifat_sector_count)
    struct.pack_into("<I", header, 68, first_difat_sector)
    struct.pack_into("<I", header, 72, num_difat_sectors)
    for index, value in enumerate(header_difat):
        struct.pack_into("<I", header, 76 + index * 4, value)
    return bytes(header) + b"".join(sectors)

def copy_directory_name(data: bytearray, source_index: int, target_index: int) -> None:

    first_dir_sector: int = struct.unpack_from("<I", bytes(data), 48)[0]
    dir_base = (first_dir_sector + 1) * SECTOR_SIZE
    source = dir_base + source_index * 128
    target = dir_base + target_index * 128
    data[target : target + 66] = data[source : source + 66]

def make_string_pool(
    entries: list[bytes | None], *, codepage: int = 0, long_refs: bool = False
) -> tuple[bytes, bytes]:

    header = codepage | (0x80000000 if long_refs else 0)
    pool = bytearray(struct.pack("<I", header))
    data = bytearray()
    for entry in entries[1:]:
        if entry is None:
            pool += struct.pack("<HH", 0, 0)
        else:
            pool += struct.pack("<HH", len(entry), 1)
            data += entry
    return bytes(pool), bytes(data)

def string_ref(ref: int, *, long_refs: bool) -> bytes:
    return ref.to_bytes(3 if long_refs else 2, "little")

def int16_cell(value: int) -> bytes:

    return struct.pack("<H", value ^ 0x8000 if value else 0)

def make_tables_stream(count: int, *, long_refs: bool) -> bytes:

    return b"".join(string_ref(index + 1, long_refs=long_refs) for index in range(count))

def make_columns_stream(
    rows: list[tuple[int, int, int, int]], *, long_refs: bool
) -> bytes:

    by_column: list[bytes] = [b"", b"", b"", b""]
    for table_ref, number, name_ref, col_type in rows:
        by_column[0] += string_ref(table_ref, long_refs=long_refs)
        by_column[1] += int16_cell(number)
        by_column[2] += string_ref(name_ref, long_refs=long_refs)
        by_column[3] += int16_cell(col_type)
    return b"".join(by_column)

def make_mini_msi(
    *,
    pool_entries: list[bytes | None],
    table_names: list[str],
    columns_rows: list[tuple[int, int, int, int]],
    table_streams: dict[str, bytes],
    codepage: int = 0,
    long_refs: bool = False,
) -> dict[str, bytes]:

    pool, data = make_string_pool(pool_entries, codepage=codepage, long_refs=long_refs)
    streams: dict[str, bytes] = {
        "_StringPool": pool,
        "_StringData": data,
        "_Tables": make_tables_stream(len(table_names), long_refs=long_refs),
        "_Columns": make_columns_stream(columns_rows, long_refs=long_refs),
    }
    streams.update(table_streams)
    return streams

def make_rows_msi(row_count: int) -> dict[str, bytes]:

    col1 = string_ref(1, long_refs=False) * row_count
    col2 = int16_cell(7) * row_count
    streams = make_mini_msi(
        pool_entries=[None, b"x", b"stream_table", b"col_a", b"col_b"],
        table_names=["stream_table"],

        columns_rows=[(2, 1, 3, 0x2D48), (2, 2, 4, 0x0502)],
        table_streams={"stream_table": col1 + col2},
    )
    return streams

def write_streams_msi(tmp_path: Path, filename: str, streams: dict[str, bytes]) -> Path:

    path = tmp_path / filename
    path.write_bytes(build_compound_file(streams))
    return path

VT_I2: int = 2
VT_I4: int = 3
VT_LPSTR: int = 30
VT_FILETIME: int = 64

SUMMARY_FMTID_HEX: str = "e0859ff2f94f6810ab9108002b27b3d9"

def make_summary_stream(entries: list[tuple[int, int, int | bytes]]) -> bytes:

    props: list[tuple[int, int, int, bytes]] = []
    value_offset = 8 + 8 * len(entries)
    for pid, vt, value in entries:
        if vt == VT_I2 and isinstance(value, int):
            raw = struct.pack("<H", value)
        elif vt in (VT_I4, VT_FILETIME) and isinstance(value, int):
            raw = struct.pack("<Q" if vt == VT_FILETIME else "<i", value)
        elif vt == VT_LPSTR and isinstance(value, bytes):
            body = value + b"\x00"
            raw = struct.pack("<I", len(body)) + body
        elif isinstance(value, bytes):
            raw = value
        else:
            raise ValueError(f"属性 {pid}（类型 {vt}）的值形态不对：{value!r}")
        props.append((pid, vt, value_offset, raw))
        value_offset += 4 + len(raw)
    section = struct.pack("<II", value_offset, len(entries))
    for pid, _vt, offset, _raw in props:
        section += struct.pack("<II", pid, offset)
    for _pid, vt, _offset, raw in props:
        section += struct.pack("<I", vt) + raw
    header = bytearray(48)
    struct.pack_into("<H", header, 0, 0xFFFE)
    header[28:44] = bytes.fromhex(SUMMARY_FMTID_HEX)
    struct.pack_into("<I", header, 44, 48)
    return bytes(header) + section

def test_sample_sha256_is_pinned() -> None:

    with SAMPLE_PATH.open("rb") as handle:
        digest: str = hashlib.file_digest(handle, "sha256").hexdigest()
    assert digest == SAMPLE_SHA256

BINARY_COLUMN_TABLES: frozenset[str] = frozenset({"Icon"})

@pytest.mark.parametrize("table_name", BASELINE_TABLE_NAMES)
def test_sample_table_export_matches_baseline(table_name: str) -> None:

    if table_name == "_SummaryInformation":
        rendered = render_summaryinfo_export(read_summary(SAMPLE_PATH))
    elif table_name == "_ForceCodepage":
        rendered = render_force_codepage(SAMPLE_POOL_CODEPAGE)
    elif table_name in BINARY_COLUMN_TABLES:
        with pytest.raises(MsiUnsupportedError, match=f"表 {table_name} 的列 Data 是二进制列"):
            read_table(SAMPLE_PATH, table_name)
        return
    else:
        rendered = render_table_export(read_table(SAMPLE_PATH, table_name))
    assert rendered == read_baseline("sample", f"export-{table_name}.msiinfo")

def cfb_name_order(names: list[str]) -> list[str]:

    return sorted(names, key=lambda name: (len(name), name.upper()))

def test_sample_listings_match_baseline() -> None:

    summary = read_summary(SAMPLE_PATH)
    assert render_suminfo(summary) == read_baseline("sample", "suminfo.msiinfo")
    tables_text = ("\n".join(list_tables(SAMPLE_PATH)) + "\n").encode("utf-8")
    assert tables_text == read_baseline("sample", "tables.msiinfo")
    streams_text = ("\n".join(cfb_name_order(list_streams(SAMPLE_PATH))) + "\n").encode("utf-8")
    assert streams_text == read_baseline("sample", "streams.msiinfo")

@pytest.mark.parametrize("name", ["latin1-x64", "cjk-arm64", "bigstring-x64"])
def test_variant_matches_baseline(name: str) -> None:

    path = variant_path(name)
    tables = [
        line
        for line in read_baseline("variants", name, "tables.msiinfo")
        .decode("utf-8")
        .split("\n")
        if line
    ]
    for table_name in tables:
        if table_name == "_SummaryInformation":
            rendered = render_summaryinfo_export(read_summary(path))
        elif table_name == "_ForceCodepage":
            rendered = render_force_codepage(VARIANT_POOL_CODEPAGES[name])
        else:
            rendered = render_table_export(read_table(path, table_name))
        assert rendered == read_baseline("variants", name, f"export-{table_name}.msiinfo"), table_name
    summary = read_summary(path)
    assert render_suminfo(summary) == read_baseline("variants", name, "suminfo.msiinfo")
    assert ("\n".join(list_tables(path)) + "\n").encode("utf-8") == read_baseline(
        "variants", name, "tables.msiinfo"
    )
    assert ("\n".join(list_streams(path)) + "\n").encode("utf-8") == read_baseline(
        "variants", name, "streams.msiinfo"
    )

def test_stream_in_mini_stream(tmp_path: Path) -> None:

    streams = make_rows_msi(1023)
    assert len(streams["stream_table"]) == 4092
    path = tmp_path / "mini.msi"
    path.write_bytes(build_compound_file(streams))

    table = read_table(path, "stream_table")
    assert table.columns == ("col_a", "col_b")
    assert table.rows == (("x", 7),) * 1023
    assert table.cell(5, "col_b") == 7

def test_stream_in_regular_sector(tmp_path: Path) -> None:

    streams = make_rows_msi(1024)
    assert len(streams["stream_table"]) == 4096
    path = tmp_path / "regular.msi"
    path.write_bytes(build_compound_file(streams))

    table = read_table(path, "stream_table")
    assert table.rows == (("x", 7),) * 1024

def test_difat_continuation_beyond_109_fat_sectors(tmp_path: Path) -> None:

    streams = make_rows_msi(1_792_000)
    assert len(streams["stream_table"]) == 7_168_000
    path = tmp_path / "big.msi"
    path.write_bytes(build_compound_file(streams))
    assert path.stat().st_size > 109 * 128 * SECTOR_SIZE

    header = path.read_bytes()[:SECTOR_SIZE]
    num_fat_sectors: int = struct.unpack_from("<I", header, 44)[0]
    assert num_fat_sectors > 109
    num_difat_sectors: int = struct.unpack_from("<I", header, 72)[0]
    assert num_difat_sectors >= 1

    table = read_table(path, "stream_table")
    assert table.rows == (("x", 7),) * 1_792_000

def test_difat_continuation_sector_out_of_range_raises_structure(tmp_path: Path) -> None:

    streams = make_rows_msi(1_792_000)
    data = bytearray(build_compound_file(streams))
    header_difat_sectors: int = struct.unpack_from("<I", bytes(data), 72)[0]
    assert header_difat_sectors >= 1
    bogus = 0x00ABCDE0
    struct.pack_into("<I", data, 68, bogus)
    path = tmp_path / "bad-difat.msi"
    path.write_bytes(bytes(data))
    with pytest.raises(MsiStructureError, match=str(bogus)):
        read_table(path, "stream_table")

def test_difat_slot_endofchain_raises_structure(tmp_path: Path) -> None:

    path = patched_sample(tmp_path, 76, struct.pack("<I", ENDOFCHAIN))
    with pytest.raises(MsiStructureError, match=str(ENDOFCHAIN)):
        read_table(path, "Property")

def test_empty_directory_chain_raises_structure(tmp_path: Path) -> None:

    path = patched_sample(tmp_path, 48, struct.pack("<I", ENDOFCHAIN))
    with pytest.raises(MsiStructureError, match="目录链为空"):
        read_table(path, "Property")

def test_sub_storage_streams_are_not_visible(tmp_path: Path) -> None:

    root_streams = make_mini_msi(
        pool_entries=[None, b"Property", b"Value", b"root value"],
        table_names=["Property"],
        columns_rows=[(1, 1, 1, 0x2D48), (1, 2, 2, 0x0F00)],
        table_streams={

            "Property": string_ref(1, long_refs=False) + string_ref(3, long_refs=False)
        },
    )
    storage_streams = make_mini_msi(
        pool_entries=[None, b"Property", b"Value", b"storage value"],
        table_names=["Property"],
        columns_rows=[(1, 1, 1, 0x2D48), (1, 2, 2, 0x0F00)],
        table_streams={
            "Property": string_ref(1, long_refs=False) + string_ref(3, long_refs=False)
        },
    )
    assert root_streams["_StringData"] == b"PropertyValueroot value"
    assert storage_streams["_StringData"] == b"PropertyValuestorage value"
    path = tmp_path / "nested.msi"
    path.write_bytes(build_compound_file(root_streams, storages={"1031": storage_streams}))

    assert list_tables(path) == ["_SummaryInformation", "_ForceCodepage", "Property"]
    table = read_table(path, "Property")
    assert table.rows == (("Property", "root value"),)
    assert list_streams(path) == []

def patched_sample(tmp_path: Path, offset: int, replacement: bytes) -> Path:

    data = bytearray(SAMPLE_PATH.read_bytes())
    data[offset : offset + len(replacement)] = replacement
    path = tmp_path / "patched.msi"
    path.write_bytes(bytes(data))
    return path

@pytest.mark.parametrize("offset", [1, 4, 511, 513, 1000, 8193, 20001, SAMPLE_SIZE - 1])
def test_truncated_sample_raises_msi_truncated(tmp_path: Path, offset: int) -> None:

    path = tmp_path / "truncated.msi"
    path.write_bytes(SAMPLE_PATH.read_bytes()[:offset])
    with pytest.raises(MsiTruncatedError):
        read_table(path, "Property")

@pytest.mark.parametrize("offset", [SAMPLE_SIZE - 512, SAMPLE_SIZE - 2048])
def test_sector_aligned_truncation_still_fails_loud(tmp_path: Path, offset: int) -> None:

    path = tmp_path / "truncated-aligned.msi"
    path.write_bytes(SAMPLE_PATH.read_bytes()[:offset])
    with pytest.raises(MsiError):
        read_table(path, "Property")

def test_fat_entry_to_sector_beyond_file_raises_truncated(tmp_path: Path) -> None:

    data = SAMPLE_PATH.read_bytes()
    fat_sector: int = struct.unpack_from("<I", data, 76)[0]
    num_fat_sectors: int = struct.unpack_from("<I", data, 44)[0]

    assert num_fat_sectors == 29
    assert len(data) // SECTOR_SIZE == 3705
    assert num_fat_sectors * (SECTOR_SIZE // 4) > 3705
    first_dir_sector: int = struct.unpack_from("<I", data, 48)[0]
    fat_base = (fat_sector + 1) * SECTOR_SIZE
    link_offset = fat_base + first_dir_sector * 4
    assert struct.unpack_from("<I", data, link_offset)[0] == first_dir_sector + 1
    beyond_offset = fat_base + 3705 * 4
    assert struct.unpack_from("<I", data, beyond_offset)[0] == FREESECT
    mutated = bytearray(data)
    struct.pack_into("<I", mutated, link_offset, 3705)
    struct.pack_into("<I", mutated, beyond_offset, ENDOFCHAIN)
    path = tmp_path / "beyond-file.msi"
    path.write_bytes(bytes(mutated))
    with pytest.raises(MsiTruncatedError, match="扇区 3705"):
        read_table(path, "Property")

def test_bad_signature_raises_msi_signature(tmp_path: Path) -> None:

    path = patched_sample(tmp_path, 0, b"\xff")
    with pytest.raises(MsiSignatureError):
        read_table(path, "Property")

def test_fat_entry_out_of_range_raises_structure(tmp_path: Path) -> None:

    data = SAMPLE_PATH.read_bytes()
    fat_sector: int = struct.unpack_from("<I", data, 76)[0]
    first_dir_sector: int = struct.unpack_from("<I", data, 48)[0]
    fat_offset = (fat_sector + 1) * SECTOR_SIZE + first_dir_sector * 4
    stored: int = struct.unpack_from("<I", data, fat_offset)[0]
    assert stored == first_dir_sector + 1
    bogus = 0x00ABCDEF
    path = patched_sample(tmp_path, fat_offset, struct.pack("<I", bogus))
    with pytest.raises(MsiStructureError, match=str(bogus)):
        read_table(path, "Property")

def test_fat_chain_self_loop_raises_structure(tmp_path: Path) -> None:

    data = SAMPLE_PATH.read_bytes()
    fat_sector: int = struct.unpack_from("<I", data, 76)[0]
    first_dir_sector: int = struct.unpack_from("<I", data, 48)[0]
    fat_offset = (fat_sector + 1) * SECTOR_SIZE + first_dir_sector * 4
    assert struct.unpack_from("<I", data, fat_offset)[0] == first_dir_sector + 1
    path = patched_sample(tmp_path, fat_offset, struct.pack("<I", first_dir_sector))
    with pytest.raises(MsiStructureError, match=f"扇区 {first_dir_sector}"):
        read_table(path, "Property")

def test_directory_pointer_cycle_raises_structure(tmp_path: Path) -> None:

    data = SAMPLE_PATH.read_bytes()
    first_dir_sector: int = struct.unpack_from("<I", data, 48)[0]
    dir_base = (first_dir_sector + 1) * SECTOR_SIZE

    entry9, entry11 = dir_base + 9 * 128, dir_base + 11 * 128
    for offset in (entry9 + 68, entry9 + 72, entry11 + 68, entry11 + 72):
        assert struct.unpack_from("<I", data, offset)[0] == FREESECT
    mutated = bytearray(data)
    struct.pack_into("<I", mutated, entry9 + 72, 11)
    struct.pack_into("<I", mutated, entry11 + 68, 9)
    path = tmp_path / "cycle.msi"
    path.write_bytes(bytes(mutated))
    with pytest.raises(MsiStructureError, match="11"):
        read_table(path, "Property")

def test_table_stream_length_not_multiple_of_row_width(tmp_path: Path) -> None:

    data = SAMPLE_PATH.read_bytes()
    first_dir_sector: int = struct.unpack_from("<I", data, 48)[0]

    entry_offset = (first_dir_sector + 1) * SECTOR_SIZE + 14 * 128 + 120
    assert struct.unpack_from("<Q", data, entry_offset)[0] == 40
    path = patched_sample(tmp_path, entry_offset, struct.pack("<Q", 41))
    with pytest.raises(MsiStructureError, match="41"):
        read_table(path, "Property")

def test_string_reference_beyond_pool_raises_structure(tmp_path: Path) -> None:

    streams = make_mini_msi(
        pool_entries=[None, b"thing", b"col_a", b"col_b", b"payload"],
        table_names=["thing"],
        columns_rows=[(1, 1, 2, 0x2D48), (1, 2, 3, 0x0F00)],
        table_streams={

            "thing": string_ref(999, long_refs=False) + string_ref(4, long_refs=False)
        },
    )
    path = tmp_path / "badref.msi"
    path.write_bytes(build_compound_file(streams))
    with pytest.raises(MsiStructureError, match="999"):
        read_table(path, "thing")

def test_string_reference_to_pool_hole_raises_structure(tmp_path: Path) -> None:

    streams = make_mini_msi(

        pool_entries=[None, b"thing", b"col_a", b"col_b", None, b"right"],
        table_names=["thing"],
        columns_rows=[(1, 1, 2, 0x2D48), (1, 2, 3, 0x0F00)],
        table_streams={

            "thing": string_ref(5, long_refs=False) + string_ref(4, long_refs=False)
        },
    )
    path = tmp_path / "hole.msi"
    path.write_bytes(build_compound_file(streams))
    with pytest.raises(MsiStructureError, match="4"):
        read_table(path, "thing")

def test_binary_column_raises_unsupported(tmp_path: Path) -> None:

    streams = make_mini_msi(
        pool_entries=[None, b"Icon", b"col_a", b"Data"],
        table_names=["Icon"],

        columns_rows=[(1, 1, 2, 0x2D48), (1, 2, 3, 0x0900)],
        table_streams={"Icon": string_ref(2, long_refs=False) + string_ref(3, long_refs=False)},
    )
    path = tmp_path / "binary.msi"
    path.write_bytes(build_compound_file(streams))
    with pytest.raises(MsiUnsupportedError, match="Data"):
        read_table(path, "Icon")

def test_version4_header_raises_unsupported(tmp_path: Path) -> None:

    major_offset = 26
    assert SAMPLE_PATH.read_bytes()[major_offset : major_offset + 2] == struct.pack("<H", 3)
    path = patched_sample(tmp_path, major_offset, struct.pack("<H", 4))
    with pytest.raises(MsiUnsupportedError, match="4"):
        read_table(path, "Property")

def test_unknown_codepage_raises_unsupported(tmp_path: Path) -> None:

    streams = make_mini_msi(
        pool_entries=[None, b"thing", b"col_a"],
        table_names=["thing"],
        columns_rows=[(1, 1, 2, 0x2D48)],
        table_streams={"thing": string_ref(3, long_refs=False)},
        codepage=4711,
    )
    path = tmp_path / "cp.msi"
    path.write_bytes(build_compound_file(streams))
    with pytest.raises(MsiUnsupportedError, match="4711"):
        read_table(path, "thing")

def test_undecodable_codepage_bytes_raises_unsupported(tmp_path: Path) -> None:

    streams = make_mini_msi(
        pool_entries=[None, b"thing", b"col_a", b"na\xffme"],
        table_names=["thing"],
        columns_rows=[(1, 1, 2, 0x2D48)],
        table_streams={"thing": string_ref(4, long_refs=False)},
        codepage=0,
    )
    path = tmp_path / "badbytes.msi"
    path.write_bytes(build_compound_file(streams))
    with pytest.raises(MsiUnsupportedError):
        read_table(path, "thing")

def test_missing_table_raises_base_error_listing_existing() -> None:

    with pytest.raises(MsiError) as error:
        read_table(SAMPLE_PATH, "NoSuchTable")
    assert type(error.value) is MsiError
    message = str(error.value)
    assert "NoSuchTable" in message
    assert "Property" in message

def test_duplicate_table_stream_names_raise_structure(tmp_path: Path) -> None:

    streams = make_mini_msi(
        pool_entries=[None, b"thing", b"col_a", b"col_b", b"left"],
        table_names=["thing"],
        columns_rows=[(1, 1, 2, 0x2D48), (1, 2, 3, 0x0F00)],
        table_streams={"thing": string_ref(4, long_refs=False) + string_ref(3, long_refs=False)},
    )

    streams["extra"] = string_ref(3, long_refs=False) + string_ref(4, long_refs=False)
    data = bytearray(build_compound_file(streams))
    copy_directory_name(data, source_index=5, target_index=6)
    path = tmp_path / "dup-table.msi"
    path.write_bytes(bytes(data))
    with pytest.raises(MsiStructureError, match="thing"):
        read_table(path, "thing")

def test_duplicate_control_stream_names_raise_structure(tmp_path: Path) -> None:

    streams = make_mini_msi(
        pool_entries=[None, b"thing", b"col_a", b"left"],
        table_names=["thing"],
        columns_rows=[(1, 1, 2, 0x2D48)],
        table_streams={"thing": string_ref(3, long_refs=False)},
    )

    streams["\x05SummaryInformation"] = b"summary-bytes"
    streams["\x05OtherDump"] = b"other-bytes"
    data = bytearray(build_compound_file(streams))
    copy_directory_name(data, source_index=6, target_index=7)
    path = tmp_path / "dup-control.msi"
    path.write_bytes(bytes(data))
    with pytest.raises(MsiStructureError, match="SummaryInformation"):
        read_table(path, "thing")

def test_long_string_refs_use_three_byte_cells(tmp_path: Path) -> None:

    streams = make_mini_msi(
        pool_entries=[None, b"thing", b"col_a", b"col_b", b"left", b"right"],
        table_names=["thing"],
        columns_rows=[(1, 1, 2, 0x2D48), (1, 2, 3, 0x0F00)],
        table_streams={

            "thing": (
                string_ref(4, long_refs=True)
                + string_ref(3, long_refs=True)
                + string_ref(5, long_refs=True)
                + string_ref(4, long_refs=True)
            )
        },
        long_refs=True,
    )
    path = tmp_path / "longrefs.msi"
    path.write_bytes(build_compound_file(streams))

    table = read_table(path, "thing")
    assert table.columns == ("col_a", "col_b")
    assert table.rows == (("left", "right"), ("col_b", "left"))
    assert table.cell(1, "col_b") == "left"

def test_row_width_follows_pool_header_bit(tmp_path: Path) -> None:

    streams = make_mini_msi(
        pool_entries=[None, b"thing", b"col_a", b"col_b", b"left", b"right"],
        table_names=["thing"],

        columns_rows=[(1, 1, 2, 0x2D48), (1, 2, 3, 0x0502)],
        table_streams={

            "thing": (
                string_ref(5, long_refs=False)
                + string_ref(4, long_refs=False)
                + string_ref(5, long_refs=False)
                + int16_cell(7) * 3
            )
        },
        long_refs=False,
    )
    path = tmp_path / "shortrefs.msi"
    path.write_bytes(build_compound_file(streams))

    table = read_table(path, "thing")
    assert table.rows == (("right", 7), ("left", 7), ("right", 7))

def minimal_summary_streams() -> dict[str, bytes]:

    streams = make_mini_msi(
        pool_entries=[None, b"thing", b"col_a"],
        table_names=["thing"],
        columns_rows=[(1, 1, 2, 0x2D48)],
        table_streams={"thing": string_ref(3, long_refs=False)},
    )
    streams["\x05SummaryInformation"] = make_summary_stream(
        [(1, VT_I2, 1252), (2, VT_LPSTR, b"hello")]
    )
    return streams

def test_summary_declared_size_beyond_stream_raises_structure(tmp_path: Path) -> None:

    streams = minimal_summary_streams()
    raw = bytearray(streams["\x05SummaryInformation"])
    real_size: int = struct.unpack_from("<I", raw, 48)[0]
    struct.pack_into("<I", raw, 48, real_size + 100)
    streams["\x05SummaryInformation"] = bytes(raw)
    path = write_streams_msi(tmp_path, "sum-size.msi", streams)
    with pytest.raises(MsiStructureError, match="流里只剩"):
        read_summary(path)

def test_summary_wrong_fmtid_raises_structure(tmp_path: Path) -> None:

    streams = minimal_summary_streams()
    raw = bytearray(streams["\x05SummaryInformation"])
    raw[28] ^= 0xFF
    streams["\x05SummaryInformation"] = bytes(raw)
    path = write_streams_msi(tmp_path, "sum-fmtid.msi", streams)
    with pytest.raises(MsiStructureError, match="格式 ID"):
        read_summary(path)

def test_summary_property_offset_beyond_section_raises_structure(tmp_path: Path) -> None:

    streams = minimal_summary_streams()
    raw = bytearray(streams["\x05SummaryInformation"])
    struct.pack_into("<I", raw, 68, 65535)
    streams["\x05SummaryInformation"] = bytes(raw)
    path = write_streams_msi(tmp_path, "sum-offset.msi", streams)
    with pytest.raises(MsiStructureError, match="摘要属性 2 的偏移 65535"):
        read_summary(path)

def test_summary_unknown_property_type_raises_unsupported(tmp_path: Path) -> None:

    streams = minimal_summary_streams()
    streams["\x05SummaryInformation"] = make_summary_stream(
        [
            (1, VT_I2, 1252),

            (5, 99, struct.pack("<I", 4) + b"ab\x00\x00"),
        ]
    )
    path = write_streams_msi(tmp_path, "sum-vt.msi", streams)
    with pytest.raises(MsiUnsupportedError, match="类型标记 99"):
        read_summary(path)

def test_summary_without_codepage_property_raises_unsupported(tmp_path: Path) -> None:

    streams = minimal_summary_streams()
    streams["\x05SummaryInformation"] = make_summary_stream([(2, VT_LPSTR, b"hello")])
    path = write_streams_msi(tmp_path, "sum-no-cp.msi", streams)
    with pytest.raises(MsiUnsupportedError, match="没有代码页属性"):
        read_summary(path)

def test_undecodable_summary_string_is_named_as_summary_property(tmp_path: Path) -> None:

    data = bytearray(SAMPLE_PATH.read_bytes())
    at = data.find(b"kailash-tunnel-client")
    data[at] = 0x81
    path = tmp_path / "sum-label.msi"
    path.write_bytes(bytes(data))
    with pytest.raises(MsiUnsupportedError, match="摘要属性编号 3"):
        read_summary(path)

def test_cfb_wrong_byte_order_raises_unsupported(tmp_path: Path) -> None:

    assert SAMPLE_PATH.read_bytes()[28:30] == struct.pack("<H", 0xFFFE)
    path = patched_sample(tmp_path, 28, struct.pack("<H", 0x1234))
    with pytest.raises(MsiUnsupportedError, match="字节序"):
        read_table(path, "Property")

def test_cfb_wrong_sector_shift_raises_unsupported(tmp_path: Path) -> None:

    assert SAMPLE_PATH.read_bytes()[30:32] == struct.pack("<H", 9)
    path = patched_sample(tmp_path, 30, struct.pack("<H", 10))
    with pytest.raises(MsiUnsupportedError, match="扇区位移"):
        read_table(path, "Property")

@pytest.mark.parametrize(
    "offset, fmt, value, phrase",
    [
        (32, "<H", 7, "迷你扇区位移"),
        (56, "<I", 2048, "迷你流分界"),
    ],
)
def test_cfb_wrong_mini_geometry_raises_unsupported(
    tmp_path: Path, offset: int, fmt: str, value: int, phrase: str
) -> None:

    assert SAMPLE_PATH.read_bytes()[offset : offset + (2 if fmt == "<H" else 4)] == (
        struct.pack(fmt, 6 if offset == 32 else MINI_CUTOFF)
    )
    path = patched_sample(tmp_path, offset, struct.pack(fmt, value))
    with pytest.raises(MsiUnsupportedError, match=phrase):
        read_table(path, "Property")

def patch_stream_declared_size(data: bytearray, size: int) -> bytearray:

    first_dir_sector: int = struct.unpack_from("<I", bytes(data), 48)[0]
    size_offset = (first_dir_sector + 1) * SECTOR_SIZE + 5 * 128 + 120
    struct.pack_into("<Q", data, size_offset, size)
    return data

def test_mini_chain_shorter_than_declared_size_raises_structure(tmp_path: Path) -> None:

    streams = make_rows_msi(16)
    assert len(streams["stream_table"]) == 64
    data = patch_stream_declared_size(bytearray(build_compound_file(streams)), 128)
    path = tmp_path / "mini-short.msi"
    path.write_bytes(bytes(data))
    with pytest.raises(MsiStructureError, match="迷你扇区链只给出 64 字节"):
        read_table(path, "stream_table")

def test_regular_chain_shorter_than_declared_size_raises_structure(tmp_path: Path) -> None:

    streams = make_rows_msi(1024)
    assert len(streams["stream_table"]) == 4096
    data = patch_stream_declared_size(bytearray(build_compound_file(streams)), 4608)
    path = tmp_path / "regular-short.msi"
    path.write_bytes(bytes(data))
    with pytest.raises(MsiStructureError, match="流扇区链只给出 4096 字节"):
        read_table(path, "stream_table")

def test_difat_fat_sector_count_mismatch_raises_structure(tmp_path: Path) -> None:

    num_fat_offset = 44
    assert struct.unpack_from("<I", SAMPLE_PATH.read_bytes(), num_fat_offset)[0] == 29
    path = patched_sample(tmp_path, num_fat_offset, struct.pack("<I", 30))
    with pytest.raises(MsiStructureError, match="头部声明 30 个"):
        read_table(path, "Property")

def test_difat_walked_sector_count_mismatch_raises_structure(tmp_path: Path) -> None:

    streams = make_rows_msi(1_792_000)
    data = bytearray(build_compound_file(streams))
    declared: int = struct.unpack_from("<I", bytes(data), 72)[0]
    assert declared >= 1
    struct.pack_into("<I", data, 72, declared + 1)
    path = tmp_path / "difat-walked.msi"
    path.write_bytes(bytes(data))
    with pytest.raises(MsiStructureError, match="续表实际走了"):
        read_table(path, "stream_table")

def test_difat_chain_loop_without_honest_header_raises_structure(tmp_path: Path) -> None:

    header = bytearray(SECTOR_SIZE)
    header[0:8] = b"\xd0\xcf\x11\xe0\xa1\xb1\x1a\xe1"
    struct.pack_into("<H", header, 24, 0x003E)
    struct.pack_into("<H", header, 26, 3)
    struct.pack_into("<H", header, 28, 0xFFFE)
    struct.pack_into("<H", header, 30, 9)
    struct.pack_into("<H", header, 32, 6)
    struct.pack_into("<I", header, 56, MINI_CUTOFF)
    struct.pack_into("<I", header, 68, 0)
    struct.pack_into("<I", header, 72, FREESECT)
    continuation = bytearray(SECTOR_SIZE)
    for slot in range(SECTOR_SIZE // 4 - 1):
        struct.pack_into("<I", continuation, slot * 4, FREESECT)
    struct.pack_into("<I", continuation, SECTOR_SIZE - 4, 0)
    path = tmp_path / "difat-loop.msi"
    path.write_bytes(bytes(header) + bytes(continuation))

    one_gb = 1 << 30
    old_soft, hard = resource.getrlimit(resource.RLIMIT_AS)
    capped = one_gb if hard in (resource.RLIM_INFINITY, ) or hard > one_gb else hard
    resource.setrlimit(resource.RLIMIT_AS, (capped, hard))
    try:
        with pytest.raises(MsiStructureError, match="不可能比文件还长"):
            read_table(path, "Property")
    finally:
        resource.setrlimit(resource.RLIMIT_AS, (old_soft, hard))

def test_minifat_chain_length_mismatch_raises_structure(tmp_path: Path) -> None:

    streams = make_rows_msi(16)
    data = bytearray(build_compound_file(streams))
    assert struct.unpack_from("<I", bytes(data), 64)[0] == 1
    struct.pack_into("<I", data, 64, 2)
    path = tmp_path / "minifat-len.msi"
    path.write_bytes(bytes(data))
    with pytest.raises(MsiStructureError, match="头部声明 2 个"):
        read_table(path, "stream_table")

def test_mini_chain_longer_than_declared_size_raises_structure(tmp_path: Path) -> None:

    streams = make_rows_msi(16)
    data = bytearray(build_compound_file(streams))
    minifat_sector: int = struct.unpack_from("<I", bytes(data), 60)[0]
    minifat_base = (minifat_sector + 1) * SECTOR_SIZE
    struct.pack_into("<I", data, minifat_base + 4 * 4, 5)
    struct.pack_into("<I", data, minifat_base + 5 * 4, ENDOFCHAIN)
    path = tmp_path / "mini-long.msi"
    path.write_bytes(bytes(data))
    with pytest.raises(MsiStructureError, match="声明 64 字节只需要 1 个"):
        read_table(path, "stream_table")

def test_mini_chain_unit_beyond_mini_stream_raises_structure(tmp_path: Path) -> None:

    streams = make_rows_msi(16)
    data = patch_stream_declared_size(bytearray(build_compound_file(streams)), 128)
    minifat_sector: int = struct.unpack_from("<I", bytes(data), 60)[0]
    minifat_base = (minifat_sector + 1) * SECTOR_SIZE
    struct.pack_into("<I", data, minifat_base + 4 * 4, 9)
    struct.pack_into("<I", data, minifat_base + 9 * 4, ENDOFCHAIN)
    path = tmp_path / "mini-beyond.msi"
    path.write_bytes(bytes(data))
    with pytest.raises(MsiStructureError, match="指向单元 9"):
        read_table(path, "stream_table")

@pytest.mark.parametrize(
    "required", ["_StringPool", "_StringData", "_Tables", "_Columns"]
)
def test_missing_required_stream_raises_structure(tmp_path: Path, required: str) -> None:

    streams = make_rows_msi(16)
    del streams[required]
    path = write_streams_msi(tmp_path, f"no-{required.strip('_').lower()}.msi", streams)
    with pytest.raises(MsiStructureError, match=f"没有 {required} 表流"):
        read_table(path, "stream_table")

def test_column_numbers_not_continuous_raises_structure(tmp_path: Path) -> None:

    streams = make_mini_msi(
        pool_entries=[None, b"x", b"stream_table", b"col_a", b"col_b"],
        table_names=["stream_table"],
        columns_rows=[(2, 1, 3, 0x2D48), (2, 3, 4, 0x0502)],
        table_streams={"stream_table": string_ref(1, long_refs=False) + int16_cell(7)},
    )
    path = write_streams_msi(tmp_path, "col-gap.msi", streams)
    with pytest.raises(MsiStructureError, match="列号不是从 1 连续编号"):
        read_table(path, "stream_table")

def test_string_data_trailing_bytes_raise_structure(tmp_path: Path) -> None:

    streams = make_rows_msi(16)
    streams["_StringData"] += b"trailing"
    path = write_streams_msi(tmp_path, "pool-trailing.msi", streams)
    with pytest.raises(MsiStructureError, match="多出 8 字节"):
        read_table(path, "stream_table")

def test_directory_entry_name_length_out_of_range_raises_structure(tmp_path: Path) -> None:

    streams = make_rows_msi(16)
    data = bytearray(build_compound_file(streams))
    first_dir_sector: int = struct.unpack_from("<I", bytes(data), 48)[0]
    length_offset = (first_dir_sector + 1) * SECTOR_SIZE + 5 * 128 + 64
    assert struct.unpack_from("<H", bytes(data), length_offset)[0] == 16
    struct.pack_into("<H", data, length_offset, 100)
    path = tmp_path / "name-len.msi"
    path.write_bytes(bytes(data))
    with pytest.raises(MsiStructureError, match="名字长度 100"):
        read_table(path, "stream_table")

def test_integer_column_width_not_2_or_4_raises_unsupported(tmp_path: Path) -> None:

    streams = make_mini_msi(
        pool_entries=[None, b"x", b"stream_table", b"col_a", b"col_b"],
        table_names=["stream_table"],
        columns_rows=[(2, 1, 3, 0x2D48), (2, 2, 4, 0x0503)],
        table_streams={"stream_table": string_ref(1, long_refs=False) + int16_cell(7)},
    )
    path = write_streams_msi(tmp_path, "col-width.msi", streams)
    with pytest.raises(MsiUnsupportedError, match="整数列宽度 3 不支持"):
        read_table(path, "stream_table")

def test_table_with_columns_but_no_stream_reads_empty(tmp_path: Path) -> None:

    streams = make_mini_msi(
        pool_entries=[None, b"x", b"ghost", b"col_a"],
        table_names=["ghost"],
        columns_rows=[(2, 1, 3, 0x2D48)],
        table_streams={},
    )
    path = write_streams_msi(tmp_path, "no-stream-table.msi", streams)
    table = read_table(path, "ghost")
    assert table.name == "ghost"
    assert table.columns == ("col_a",)
    assert table.column_types == (0x2D48,)
    assert table.rows == ()
