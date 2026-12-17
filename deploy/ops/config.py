#
# Copyright (c) 2026 Yiting Qiang
# SPDX-License-Identifier: BUSL-1.1
#

from __future__ import annotations

import json
import os
import re
from pathlib import Path

ENV_FILE: str = ".env"
ENV_LOCAL_FILE: str = ".env.local"
STACK_FILE: str = "stack.json"

_KEY_RE: re.Pattern[str] = re.compile(r"[A-Za-z_][A-Za-z0-9_]*")
_INLINE_COMMENT_RE: re.Pattern[str] = re.compile(r"\s#")

def _parse_env_value(value: str, *, source: str, lineno: int) -> str:

    if value[:1] in ("'", '"'):
        quote = value[0]
        end = value.find(quote, 1)
        if end < 0:
            raise ValueError(f"{source}:{lineno} 引号值缺闭合引号（内容已隐藏）")
        rest = value[end + 1 :].strip()
        if rest and not rest.startswith("#"):
            raise ValueError(f"{source}:{lineno} 引号闭合后只允许注释（内容已隐藏）")
        return value[1:end]
    match = _INLINE_COMMENT_RE.search(value)
    if match is not None:
        value = value[: match.start()]
    return value.strip()

def parse_env_text(text: str, *, source: str) -> dict[str, str]:

    values: dict[str, str] = {}
    for lineno, raw in enumerate(text.splitlines(), 1):
        stripped = raw.strip()
        if not stripped or stripped.startswith("#"):
            continue
        if stripped.startswith("export "):
            stripped = stripped[len("export ") :].lstrip()
        key, separator, value = stripped.partition("=")
        if not separator:
            raise ValueError(f"{source}:{lineno} 不是 KEY=VALUE 形式（内容已隐藏）")
        key = key.strip()
        if _KEY_RE.fullmatch(key) is None:
            raise ValueError(f"{source}:{lineno} 键名非法（内容已隐藏）")
        values[key] = _parse_env_value(value.strip(), source=source, lineno=lineno)
    return values

def _parse_env_file(path: Path) -> dict[str, str]:
    try:
        text = path.read_text(encoding="utf-8")
    except OSError as exc:
        raise ValueError(f"环境文件不可读: {path}") from exc
    return parse_env_text(text, source=str(path))

def load_env(stack_root: Path) -> dict[str, str]:

    merged: dict[str, str] = {}
    for name in (ENV_FILE, ENV_LOCAL_FILE):
        path = stack_root / name
        if path.is_file():
            merged.update(_parse_env_file(path))
    for key in list(merged):
        if key in os.environ:
            merged[key] = os.environ[key]
    return merged

def env_value(stack_root: Path, key: str) -> str | None:

    shell = os.environ.get(key)
    if shell is not None and shell.strip():
        return shell.strip()
    path = stack_root / ENV_LOCAL_FILE
    if path.is_file():
        value = _parse_env_file(path).get(key, "")
        if value.strip():
            return value.strip()
    path = stack_root / ENV_FILE
    if path.is_file():
        value = _parse_env_file(path).get(key, "")
        if value.strip():
            return value.strip()
    return None

def require_env(stack_root: Path, key: str) -> str:

    value = env_value(stack_root, key)
    if value is None:
        raise ValueError(f"缺少环境键 {key}（检查 .env 与 .env.local，先跑 python3 init.py）")
    return value

def load_stack(stack_root: Path) -> dict[str, object]:

    path = stack_root / STACK_FILE
    if not path.is_file():
        raise ValueError(
            f"栈配置缺失: {path}（每个部署栈根必须有 stack.json——确认目录是否为栈根；"
            f"手动拷贝部署仓时务必带上目标栈的 stack.json）"
        )
    try:
        payload: object = json.loads(path.read_text(encoding="utf-8"))
    except OSError as exc:
        raise ValueError(f"栈配置不可读: {path}") from exc
    except json.JSONDecodeError as exc:
        raise ValueError(f"栈配置不是合法 JSON: {path}: {exc}") from exc
    if not isinstance(payload, dict):
        raise TypeError(f"栈配置必须是 JSON 对象: {path}")
    return payload

def stack_str(stack: dict[str, object], key: str, default: str = "") -> str:
    value = stack.get(key, default)
    if not isinstance(value, str):
        raise TypeError(f"stack.json 的 {key} 必须是字符串")
    return value

def stack_bool(stack: dict[str, object], key: str, default: bool = False) -> bool:
    value = stack.get(key, default)
    if not isinstance(value, bool):
        raise TypeError(f"stack.json 的 {key} 必须是布尔值")
    return value

def stack_str_list(stack: dict[str, object], key: str) -> list[str]:
    value = stack.get(key, [])
    if not isinstance(value, list) or not all(isinstance(item, str) for item in value):
        raise TypeError(f"stack.json 的 {key} 必须是字符串数组")
    return [item for item in value if isinstance(item, str)]

def stack_object_list(stack: dict[str, object], key: str) -> list[dict[str, object]]:
    value = stack.get(key, [])
    if not isinstance(value, list) or not all(isinstance(item, dict) for item in value):
        raise TypeError(f"stack.json 的 {key} 必须是对象数组")
    return [item for item in value if isinstance(item, dict)]

def stack_int_map(stack: dict[str, object], key: str) -> dict[str, int]:
    value = stack.get(key, {})
    if not isinstance(value, dict):
        raise TypeError(f"stack.json 的 {key} 必须是对象")
    result: dict[str, int] = {}
    for name, count in value.items():
        if not isinstance(name, str) or isinstance(count, bool) or not isinstance(count, int):
            raise TypeError(f"stack.json 的 {key} 必须是 category->int 映射")
        result[name] = count
    return result
