#
# Copyright (c) 2026 Yiting Qiang
# SPDX-License-Identifier: BUSL-1.1
#

from __future__ import annotations

import codecs
import struct
from dataclasses import dataclass
from pathlib import Path

Cell = str | int | None

class MsiError(RuntimeError):
        pass

class MsiTruncatedError(MsiError):
        pass

class MsiSignatureError(MsiError):
        pass

class MsiStructureError(MsiError):
        pass

class MsiUnsupportedError(MsiError):
        pass

@dataclass(frozen=True)
class TableData:

    name: str
    columns: tuple[str, ...]
    column_types: tuple[int, ...]
    rows: tuple[tuple[Cell, ...], ...]

    def cell(self, row: int, column: str) -> Cell:

        if column not in self.columns:
            raise ValueError(f"表 {self.name} 没有列 {column}（有：{', '.join(self.columns)}）")
        if not 0 <= row < len(self.rows):
            raise IndexError(f"表 {self.name} 的行号 {row} 越界（共 {len(self.rows)} 行）")
        return self.rows[row][self.columns.index(column)]

def read_table(path: Path, name: str) -> TableData:

    database = _MsiDatabase(path.read_bytes())
    return database.table(name)

def read_summary(path: Path) -> dict[int, str | int]:

    database = _MsiDatabase(path.read_bytes())
    return database.summary()

def list_tables(path: Path) -> list[str]:

    database = _MsiDatabase(path.read_bytes())
    return database.table_names_all()

def list_streams(path: Path) -> list[str]:

    database = _MsiDatabase(path.read_bytes())
    return database.stream_names()

CFB_SIGNATURE: bytes = b"\xd0\xcf\x11\xe0\xa1\xb1\x1a\xe1"
SECTOR_SIZE: int = 512
MINI_SECTOR_SIZE: int = 64
MINI_CUTOFF: int = 4096
DIRECTORY_ENTRY_SIZE: int = 128
ENDOFCHAIN: int = 0xFFFFFFFE
FREESECT: int = 0xFFFFFFFF
HEADER_DIFAT_ENTRIES: int = 109

class _Entry:

    def __init__(self, index: int, raw: bytes) -> None:
        self.index = index
        self.kind: int = raw[66]
        name_length: int = struct.unpack_from("<H", raw, 64)[0]
        if name_length < 2 or name_length > 64:
            raise MsiStructureError(
                f"目录项 {index} 的名字长度 {name_length} 越出 2..64（目录项坏了）"
            )
        try:
            self.name: str = raw[: name_length - 2].decode("utf-16-le")
        except UnicodeDecodeError as error:
            raise MsiStructureError(
                f"目录项 {index} 的名字不是合法的 UTF-16（{error}）"
            ) from None
        self.left: int
        self.right: int
        self.child: int
        self.left, self.right, self.child = struct.unpack_from("<III", raw, 68)
        self.start_sector: int = struct.unpack_from("<I", raw, 116)[0]
        self.size: int = struct.unpack_from("<Q", raw, 120)[0] & 0xFFFFFFFF

class _CompoundFile:

    def __init__(self, data: bytes) -> None:
        self.data: bytes = data
        if len(data) < SECTOR_SIZE:
            raise MsiTruncatedError(
                f"文件只有 {len(data)} 字节，连 {SECTOR_SIZE} 字节的复合文件头都读不全"
            )
        if data[:8] != CFB_SIGNATURE:
            raise MsiSignatureError(
                "文件头前 8 字节不是复合文件的签名 d0 cf 11 e0 a1 b1 1a e1"
                "（不是复合文件，更不是 MSI）"
            )
        (
            _minor_version,
            major_version,
            byte_order,
            sector_shift,
            mini_shift,
            _num_dir_sectors,
            self.num_fat_sectors,
            self.first_dir_sector,
            _transaction_signature,
            mini_cutoff,
            self.first_minifat_sector,
            self.num_minifat_sectors,
            self.first_difat_sector,
            self.num_difat_sectors,
        ) = struct.unpack_from("<HHHHH6xIIIIIIIII", data, 24)
        if byte_order != 0xFFFE:
            raise MsiUnsupportedError(f"字节序标记 0x{byte_order:04x}，应为 0xfffe")
        if major_version != 3:
            raise MsiUnsupportedError(
                f"复合文件主版本 {major_version}，只支持版本 3（512 字节扇区）"
            )
        if sector_shift != 9:
            raise MsiUnsupportedError(f"扇区位移 {sector_shift}，版本 3 应为 9（512 字节扇区）")
        if mini_shift != 6 or mini_cutoff != MINI_CUTOFF:
            raise MsiUnsupportedError(
                f"迷你扇区位移 {mini_shift} / 迷你流分界 {mini_cutoff}，应为 6 / {MINI_CUTOFF}"
            )
        if len(data) % SECTOR_SIZE != 0:
            raise MsiTruncatedError(
                f"文件长度 {len(data)} 不是扇区大小 {SECTOR_SIZE} 的整数倍（文件被截断？）"
            )
        self.fat: list[int] = self._read_difat_and_fat()
        self.entries: list[_Entry | None] = self._read_directory_entries()
        root = self.entries[0]
        if root is None or root.kind != 5:
            raise MsiStructureError("目录项 0 不是根存储（复合文件坏了）")
        self.root: _Entry = root
        self.mini_stream: bytes = self.read_regular(root.start_sector, root.size)
        self.minifat: list[int] = self._read_minifat()

    def _read_sector(self, number: int) -> bytes:

        start = (number + 1) * SECTOR_SIZE
        chunk = self.data[start : start + SECTOR_SIZE]
        if len(chunk) != SECTOR_SIZE:
            raise MsiTruncatedError(
                f"读扇区 {number} 需要字节 {start}..{start + SECTOR_SIZE}，"
                f"文件只有 {len(self.data)} 字节"
            )
        return chunk

    def _require_sector_in_file(self, number: int, what: str) -> None:

        if (number + 1) * SECTOR_SIZE >= len(self.data):
            raise MsiStructureError(
                f"{what}指向扇区 {number}，文件只有 {len(self.data)} 字节，没有这个扇区（表项坏了）"
            )

    def _read_chain(self, table: list[int], first: int, chain_name: str) -> list[int]:

        chain: list[int] = []
        sector: int = first
        limit = len(table)
        while sector != ENDOFCHAIN:
            if sector >= limit:
                raise MsiStructureError(
                    f"{chain_name}指向扇区 {sector}，超出表长 {limit}（表项越界或文件坏了）"
                )
            if len(chain) > limit:
                raise MsiStructureError(
                    f"{chain_name}走了 {limit} 步还没到链尾，当前在扇区 {sector}（指针成环）"
                )
            chain.append(sector)
            sector = table[sector]
        return chain

    def _read_difat_and_fat(self) -> list[int]:

        per_sector = SECTOR_SIZE // 4
        difat: list[int] = list(struct.unpack_from("<109I", self.data, 76))
        next_difat: int = self.first_difat_sector
        walked = 0
        total_sectors = len(self.data) // SECTOR_SIZE
        while next_difat not in (ENDOFCHAIN, FREESECT):
            if walked >= self.num_difat_sectors:
                raise MsiStructureError(
                    f"DIFAT 续表链超过头部声明的 {self.num_difat_sectors} 个扇区（成环或声明不符）"
                )
            if walked >= total_sectors:
                raise MsiStructureError(
                    f"DIFAT 续表链走了 {walked} 个扇区还没到链尾，文件总共只有 {total_sectors} 个扇区"
                    "（续表链不可能比文件还长：链成环或头部声明失真）"
                )
            self._require_sector_in_file(next_difat, "DIFAT 续表链")
            values: tuple[int, ...] = struct.unpack(
                f"<{per_sector}I", self._read_sector(next_difat)
            )
            difat.extend(values[:-1])
            next_difat = values[-1]
            walked += 1
        if walked != self.num_difat_sectors:
            raise MsiStructureError(
                f"DIFAT 续表实际走了 {walked} 个扇区，头部声明 {self.num_difat_sectors} 个"
            )
        fat_sector_numbers = [number for number in difat if number != FREESECT]
        if len(fat_sector_numbers) != self.num_fat_sectors:
            raise MsiStructureError(
                f"DIFAT 里有效的 FAT 扇区有 {len(fat_sector_numbers)} 个，"
                f"头部声明 {self.num_fat_sectors} 个"
            )
        fat: list[int] = []
        for number in fat_sector_numbers:
            self._require_sector_in_file(number, "DIFAT 表项")
            fat.extend(struct.unpack(f"<{per_sector}I", self._read_sector(number)))
        return fat

    def _read_directory_entries(self) -> list[_Entry | None]:

        chain = self._read_chain(self.fat, self.first_dir_sector, "目录扇区链")
        if not chain:
            raise MsiStructureError("目录链为空（复合文件坏了：头部声明没有目录区）")
        raw = b"".join(self._read_sector(sector) for sector in chain)
        if len(raw) % DIRECTORY_ENTRY_SIZE != 0:
            raise MsiStructureError(
                f"目录区长度 {len(raw)} 不是 {DIRECTORY_ENTRY_SIZE} 的整数倍"
            )
        entries: list[_Entry | None] = []
        for index in range(len(raw) // DIRECTORY_ENTRY_SIZE):
            chunk = raw[index * DIRECTORY_ENTRY_SIZE : (index + 1) * DIRECTORY_ENTRY_SIZE]
            name_length: int = struct.unpack_from("<H", chunk, 64)[0]
            kind: int = chunk[66]
            if kind == 0 or name_length < 2:
                entries.append(None)
            else:
                entries.append(_Entry(index, chunk))
        return entries

    def _read_minifat(self) -> list[int]:

        if self.first_minifat_sector in (ENDOFCHAIN, FREESECT) or self.num_minifat_sectors == 0:
            return []
        chain = self._read_chain(self.fat, self.first_minifat_sector, "迷你 FAT 扇区链")
        if len(chain) != self.num_minifat_sectors:
            raise MsiStructureError(
                f"迷你 FAT 扇区链实际走了 {len(chain)} 个扇区，头部声明 {self.num_minifat_sectors} 个"
            )
        raw = b"".join(self._read_sector(sector) for sector in chain)
        values: tuple[int, ...] = struct.unpack(f"<{len(raw) // 4}I", raw)
        return list(values)

    def root_children(self) -> list[_Entry]:

        order: list[_Entry] = []
        seen: set[int] = set()
        pending: list[int] = (
            [self.root.child] if self.root.child not in (ENDOFCHAIN, FREESECT) else []
        )
        while pending:
            index = pending.pop()
            if index in seen:
                raise MsiStructureError(f"目录树有环：目录项 {index} 被访问两次")
            if index >= len(self.entries):
                raise MsiStructureError(
                    f"目录树指向目录项 {index}，超出目录项总数 {len(self.entries)}"
                )
            entry = self.entries[index]
            if entry is None:
                raise MsiStructureError(f"目录树指向未使用的目录项 {index}")
            seen.add(index)
            order.append(entry)
            for sibling in (entry.left, entry.right):
                if sibling not in (ENDOFCHAIN, FREESECT):
                    pending.append(sibling)
        return order

    def read_regular(self, first_sector: int, size: int) -> bytes:

        if size == 0:
            return b""
        chain = self._read_chain(self.fat, first_sector, "流扇区链")
        chunk = b"".join(self._read_sector(sector) for sector in chain)
        if len(chunk) < size:
            raise MsiStructureError(
                f"流扇区链只给出 {len(chunk)} 字节，目录项声明 {size} 字节"
            )
        return chunk[:size]

    def read_mini(self, first_unit: int, size: int) -> bytes:

        if size == 0:
            return b""
        chain = self._read_chain(self.minifat, first_unit, "迷你扇区链")
        needed_units = -(-size // MINI_SECTOR_SIZE)
        if len(chain) > needed_units:
            raise MsiStructureError(
                f"迷你扇区链走了 {len(chain)} 个单元，目录项声明 {size} 字节只需要"
                f" {needed_units} 个（链和声明对不上）"
            )
        chunks: list[bytes] = []
        for unit in chain:
            end = (unit + 1) * MINI_SECTOR_SIZE
            if end > len(self.mini_stream):
                raise MsiStructureError(
                    f"迷你扇区链指向单元 {unit}，迷你流只有 {len(self.mini_stream)} 字节"
                    f"（{len(self.mini_stream) // MINI_SECTOR_SIZE} 个单元），没有这个单元"
                )
            chunks.append(self.mini_stream[unit * MINI_SECTOR_SIZE : end])
        chunk = b"".join(chunks)
        if len(chunk) < size:
            raise MsiStructureError(
                f"迷你扇区链只给出 {len(chunk)} 字节，目录项声明 {size} 字节"
            )
        return chunk[:size]

    def read_stream(self, entry: _Entry) -> bytes:

        if entry.size < MINI_CUTOFF:
            return self.read_mini(entry.start_sector, entry.size)
        return self.read_regular(entry.start_sector, entry.size)

NAME_ALPHABET: str = "0123456789ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz._"
TABLE_NAME_PREFIX: int = 0x4840

def _decode_stream_name(encoded: str) -> tuple[str, bool]:

    units = [ord(char) for char in encoded]
    is_table = units[:1] == [TABLE_NAME_PREFIX]
    out: list[str] = []
    for unit in units[1:] if is_table else units:
        if 0x3800 <= unit < 0x4800:
            value = unit - 0x3800
            out.append(NAME_ALPHABET[value & 0x3F])
            out.append(NAME_ALPHABET[(value >> 6) & 0x3F])
        elif 0x4800 <= unit < TABLE_NAME_PREFIX:
            out.append(NAME_ALPHABET[unit - 0x4800])
        else:
            out.append(chr(unit))
    return "".join(out), is_table

LONG_REFS_BIT: int = 0x80000000

def _codec_name(codepage: int) -> str:

    if codepage == 0:
        return "ascii"
    if codepage == 65001:
        return "utf-8"
    name = f"cp{codepage}"
    try:
        codecs.lookup(name)
    except LookupError:
        raise MsiUnsupportedError(
            f"代码页 {codepage} 在标准库里没有对应的解码器（{name}），不支持"
        ) from None
    return name

def _decode_pool_bytes(chunk: bytes, codepage: int, entry_id: int, id_label: str) -> str:

    codec = _codec_name(codepage)
    try:
        return chunk.decode(codec)
    except UnicodeDecodeError:
        raise MsiUnsupportedError(
            f"{id_label} {entry_id} 的 {len(chunk)} 字节按代码页 {codepage}"
            f"（{codec}）严格解码失败"
        ) from None

class _StringPool:

    def __init__(self, pool: bytes, data: bytes) -> None:
        if len(pool) < 4:
            raise MsiStructureError(f"_StringPool 只有 {len(pool)} 字节，连 4 字节头都不够")
        header: int = struct.unpack_from("<I", pool, 0)[0]
        self.codepage: int = header & 0x7FFFFFFF
        self.long_refs: bool = bool(header & LONG_REFS_BIT)
        self.ref_width: int = 3 if self.long_refs else 2
        self.strings: list[str | None] = [None]
        rest = pool[4:]
        if len(rest) % 4 != 0:
            raise MsiStructureError(
                f"_StringPool 的条目区 {len(rest)} 字节不是每条 4 字节的整数倍"
            )
        position = 0
        data_offset = 0
        while position < len(rest):
            length: int
            refs: int
            length, refs = struct.unpack_from("<HH", rest, position)
            position += 4
            if length == 0 and refs == 0:
                self.strings.append(None)
                continue
            if length == 0:

                if position + 4 > len(rest):
                    raise MsiStructureError("_StringPool 在大字符串条目中间结束")
                length = struct.unpack_from("<I", rest, position)[0]
                position += 4
            entry_id = len(self.strings)
            chunk = data[data_offset : data_offset + length]
            if len(chunk) != length:
                raise MsiStructureError(
                    f"_StringData 不够长：编号 {entry_id} 要 {length} 字节，"
                    f"只剩 {len(chunk)} 字节"
                )
            data_offset += length
            self.strings.append(
                _decode_pool_bytes(chunk, self.codepage, entry_id, "字符串池编号")
            )
        if data_offset != len(data):
            raise MsiStructureError(
                f"_StringData 多出 {len(data) - data_offset} 字节没有被 _StringPool 覆盖"
            )

    def get(self, ref: int) -> str:

        if 0 < ref < len(self.strings) and self.strings[ref] is None:
            raise MsiStructureError(f"字符串编号 {ref} 指向字符串池里的空洞")
        if ref <= 0 or ref >= len(self.strings):
            raise MsiStructureError(
                f"字符串编号 {ref} 超出字符串池的范围（池有 {len(self.strings) - 1} 条）"
            )
        value = self.strings[ref]
        if not isinstance(value, str):
            raise MsiStructureError(f"字符串编号 {ref} 指向字符串池里的空洞")
        return value

TYPE_STRING: int = 0x0800
TYPE_NONBINARY: int = 0x0400
TYPE_NULLABLE: int = 0x1000
TYPE_KEY: int = 0x2000

@dataclass(frozen=True)
class _Column:

    name: str
    bits: int
    kind: str

    @property
    def is_key(self) -> bool:
        return bool(self.bits & TYPE_KEY)

    def cell_size(self, ref_width: int) -> int:

        if self.kind == "string":
            return ref_width
        if self.kind == "int32":
            return 4
        return 2

    @staticmethod
    def classify(name: str, bits: int) -> "_Column":

        if bits & TYPE_STRING and not bits & TYPE_NONBINARY:
            kind = "binary"
        elif bits & TYPE_STRING:
            kind = "string"
        elif bits & 0xFF == 2:
            kind = "int16"
        elif bits & 0xFF == 4:
            kind = "int32"
        else:
            raise MsiUnsupportedError(
                f"列 {name} 的类型位 0x{bits:04x}：整数列宽度 {bits & 0xFF} 不支持（应 2 或 4）"
            )
        return _Column(name=name, bits=bits, kind=kind)

SYSTEM_TABLE_SCHEMAS: dict[str, tuple[tuple[str, int], ...]] = {
    "_Tables": (("Name", 0x2D48),),
    "_Columns": (("Table", 0x2D48), ("Number", 0x2502), ("Name", 0x0D48), ("Type", 0x0502)),
}

class _MsiDatabase:

    def __init__(self, data: bytes) -> None:
        self.cfb = _CompoundFile(data)
        self.table_streams: dict[str, bytes] = {}
        self.data_stream_names: list[str] = []
        self.control_stream_names: list[str] = []
        self.control_entries: dict[str, _Entry] = {}
        for entry in self.cfb.root_children():
            if entry.kind == 1:

                continue
            name, is_table = _decode_stream_name(entry.name)
            if is_table:
                if name in self.table_streams:
                    raise MsiStructureError(
                        f"根下有两条名为 {name} 的表流，解码后同名的流会互相覆盖（目录坏了）"
                    )
                self.table_streams[name] = self.cfb.read_stream(entry)
            elif name.startswith("\x05"):
                if name in self.control_entries:
                    raise MsiStructureError(
                        f"根下有两条名为 {name} 的控制流，解码后同名的流会互相覆盖（目录坏了）"
                    )
                self.control_stream_names.append(name)
                self.control_entries[name] = entry
            else:
                self.data_stream_names.append(name)
        for required in ("_StringPool", "_StringData", "_Tables", "_Columns"):
            if required not in self.table_streams:
                raise MsiStructureError(
                    f"MSI 里没有 {required} 表流"
                    f"（根下的表流有：{', '.join(sorted(self.table_streams)) or '无'}）"
                )
        self.pool = _StringPool(self.table_streams["_StringPool"], self.table_streams["_StringData"])
        self.schemas: dict[str, list[_Column]] = self._read_schemas()
        self.table_names: list[str] = self._read_table_names()

    def _decode_rows(self, table_name: str, columns: list[_Column], stream: bytes) -> list[list[Cell]]:

        if not stream:
            return []
        sizes = [column.cell_size(self.pool.ref_width) for column in columns]
        row_size = sum(sizes)
        if len(stream) % row_size != 0:
            raise MsiStructureError(
                f"表 {table_name} 的流长 {len(stream)} 字节，不是每行 {row_size} 字节的整数倍"
            )
        row_count = len(stream) // row_size
        rows: list[list[Cell]] = [[None] * len(columns) for _ in range(row_count)]
        offset = 0
        for column_index, column in enumerate(columns):
            size = sizes[column_index]
            for row in rows:
                cell = stream[offset : offset + size]
                offset += size
                row[column_index] = self._decode_cell(table_name, cell, column)
        return rows

    def _decode_cell(self, table_name: str, cell: bytes, column: _Column) -> Cell:

        if column.kind == "string":
            ref: int = int.from_bytes(cell, "little")
            return None if ref == 0 else self.pool.get(ref)
        raw: int = int.from_bytes(cell, "little")
        if raw == 0:
            return None
        half = 0x8000 if column.kind == "int16" else 0x80000000
        value = raw ^ half
        if value >= half:
            value -= 2 * half
        return value

    def _system_columns(self, spec: tuple[tuple[str, int], ...]) -> list[_Column]:
        return [_Column.classify(name, bits) for name, bits in spec]

    def _read_schemas(self) -> dict[str, list[_Column]]:

        columns = self._system_columns(SYSTEM_TABLE_SCHEMAS["_Columns"])
        by_table: dict[str, list[tuple[int, _Column]]] = {}
        for table_ref, number, name_ref, bits in self._decode_rows(
            "_Columns", columns, self.table_streams["_Columns"]
        ):
            if not isinstance(table_ref, str) or not isinstance(name_ref, str):
                raise MsiStructureError(
                    f"_Columns 的 Table/Name 单元格应是文本，实际 {table_ref!r}/{name_ref!r}"
                )
            if not isinstance(number, int) or not isinstance(bits, int):
                raise MsiStructureError(
                    f"_Columns 的 Number/Type 单元格应是整数，实际 {number!r}/{bits!r}"
                )
            by_table.setdefault(table_ref, []).append((number, _Column.classify(name_ref, bits)))
        schemas: dict[str, list[_Column]] = {}
        for table, numbered in by_table.items():
            numbered.sort(key=lambda item: item[0])
            if [number for number, _column in numbered] != list(range(1, len(numbered) + 1)):
                raise MsiStructureError(f"表 {table} 的列号不是从 1 连续编号")
            schemas[table] = [column for _number, column in numbered]
        for table, spec in SYSTEM_TABLE_SCHEMAS.items():
            schemas[table] = self._system_columns(spec)
        return schemas

    def _read_table_names(self) -> list[str]:

        columns = self._system_columns(SYSTEM_TABLE_SCHEMAS["_Tables"])
        names: list[str] = []
        for row in self._decode_rows("_Tables", columns, self.table_streams["_Tables"]):
            value = row[0]
            if not isinstance(value, str):
                raise MsiStructureError(f"_Tables 的名字单元格应是文本，实际 {value!r}")
            names.append(value)
        return names

    def schema(self, table: str) -> list[_Column]:

        columns = self.schemas.get(table)
        if columns is None:
            raise MsiError(
                f"MSI 里没有表 {table}（已有的表：{', '.join(sorted(self.schemas))}）"
            )
        return columns

    def table(self, table: str) -> TableData:

        columns = self.schema(table)
        for column in columns:
            if column.kind == "binary":
                raise MsiUnsupportedError(
                    f"表 {table} 的列 {column.name} 是二进制列，本模块不读二进制单元格"
                )

        stream = self.table_streams.get(table, b"")
        rows = self._decode_rows(table, columns, stream)
        return TableData(
            name=table,
            columns=tuple(column.name for column in columns),
            column_types=tuple(column.bits for column in columns),
            rows=tuple(tuple(row) for row in rows),
        )

    def table_names_all(self) -> list[str]:

        return ["_SummaryInformation", "_ForceCodepage"] + self.table_names

    def stream_names(self) -> list[str]:

        return self.data_stream_names + self.control_stream_names

    def summary(self) -> dict[int, str | int]:

        entry = self.control_entries.get("\x05SummaryInformation")
        if entry is None:
            raise MsiError(
                "MSI 里没有 \x05SummaryInformation 控制流"
                f"（根下的控制流有：{', '.join(self.control_stream_names) or '无'}）"
            )
        return _parse_summary(self.cfb.read_stream(entry))

SUMMARY_FMTID: bytes = bytes.fromhex("e0859ff2f94f6810ab9108002b27b3d9")
VT_I2: int = 2
VT_I4: int = 3
VT_LPSTR: int = 30
VT_FILETIME: int = 64

def _parse_summary(raw: bytes) -> dict[int, str | int]:

    if len(raw) < 56:
        raise MsiStructureError(
            f"摘要信息流只有 {len(raw)} 字节，连 56 字节的属性集头都不够"
        )
    byte_order: int = struct.unpack_from("<H", raw, 0)[0]
    if byte_order != 0xFFFE:
        raise MsiStructureError(f"摘要信息流的字节序标记 0x{byte_order:04x}，应为 0xfffe")
    if raw[28:44] != SUMMARY_FMTID:
        raise MsiStructureError("摘要信息流的格式 ID 不是 FMTID_SummaryInformation")
    section_offset: int = struct.unpack_from("<I", raw, 44)[0]
    if section_offset + 8 > len(raw):
        raise MsiStructureError(
            f"摘要信息段的偏移 {section_offset} 超出流长 {len(raw)}"
        )
    section = raw[section_offset:]
    declared_size: int = struct.unpack_from("<I", section, 0)[0]
    property_count: int = struct.unpack_from("<I", section, 4)[0]
    if declared_size > len(section):
        raise MsiStructureError(
            f"摘要信息段声明 {declared_size} 字节，流里只剩 {len(section)} 字节"
        )
    if 8 + 8 * property_count > declared_size:
        raise MsiStructureError(
            f"摘要信息段声明 {property_count} 个属性，属性表超出段长 {declared_size}"
        )

    stored: list[tuple[int, int, int | bytes]] = []
    for index in range(property_count):
        pid: int
        value_offset: int
        pid, value_offset = struct.unpack_from("<II", section, 8 + 8 * index)
        if value_offset + 4 > declared_size:
            raise MsiStructureError(
                f"摘要属性 {pid} 的偏移 {value_offset} 超出段范围 {declared_size}"
            )
        vt: int = struct.unpack_from("<I", section, value_offset)[0]
        body = value_offset + 4
        if vt == VT_I2:
            needed = 2
        elif vt in (VT_I4, VT_LPSTR):
            needed = 4
        elif vt == VT_FILETIME:
            needed = 8
        else:
            raise MsiUnsupportedError(f"摘要属性 {pid} 的类型标记 {vt} 不支持")
        if body + needed > declared_size:
            raise MsiStructureError(
                f"摘要属性 {pid}（类型 {vt}）的值需要 {needed} 字节，超出段范围 {declared_size}"
            )
        if vt == VT_I2:
            stored.append((pid, vt, struct.unpack_from("<H", section, body)[0]))
        elif vt == VT_I4:
            stored.append((pid, vt, struct.unpack_from("<i", section, body)[0]))
        elif vt == VT_FILETIME:
            stored.append((pid, vt, struct.unpack_from("<Q", section, body)[0]))
        else:
            length: int = struct.unpack_from("<I", section, body)[0]
            if body + 4 + length > declared_size:
                raise MsiStructureError(
                    f"摘要属性 {pid} 的字符串声明 {length} 字节，超出段范围 {declared_size}"
                )
            stored.append((pid, vt, section[body + 4 : body + 4 + length].split(b"\x00", 1)[0]))

    codepage: int | None = None
    saw_codepage_property = False
    for pid, _vt, value in stored:
        if pid == 1:
            saw_codepage_property = True
            if isinstance(value, int):
                codepage = value
    if not saw_codepage_property:
        raise MsiUnsupportedError(
            "摘要信息没有代码页属性（编号 1），不知道字符串按哪个代码页解码"
        )
    if codepage is None:
        raise MsiStructureError("摘要信息的代码页属性（编号 1）不是整数类型")
    decoded: dict[int, str | int] = {}
    for pid, _vt, value in stored:
        if isinstance(value, bytes):
            decoded[pid] = _decode_pool_bytes(value, codepage, pid, "摘要属性编号")
        else:
            decoded[pid] = value
    return decoded
