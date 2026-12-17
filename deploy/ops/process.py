#
# Copyright (c) 2026 Yiting Qiang
# SPDX-License-Identifier: BUSL-1.1
#

from __future__ import annotations

import logging
import secrets
import subprocess
from pathlib import Path

log: logging.Logger = logging.getLogger("kailash.deploy")

def run_command(
    args: list[str],
    *,
    cwd: Path,
    timeout: int | None = None,
    check: bool = True,
    capture_output: bool = False,
    input_text: str | None = None,
) -> subprocess.CompletedProcess[str]:

    log.info("[deploy] 执行: %s", " ".join(args))
    try:
        return subprocess.run(
            args,
            cwd=cwd,
            timeout=timeout,
            check=check,
            capture_output=capture_output,
            text=True,
            input=input_text,
        )
    except subprocess.TimeoutExpired as exc:
        raise RuntimeError(f"命令超时（{timeout}s）: {' '.join(args)}") from exc

def confirm_or_exit(action: str, assume_yes: bool = False) -> None:

    if assume_yes:
        return
    code = f"{secrets.randbelow(10_000):04d}"
    print(f"⚠ {action}——输入确认码 {code} 继续（自动化场景用 --yes 跳过）")
    answer = input("确认码: ").strip()
    if answer != code:
        print("✗ 确认码不匹配，已取消")
        raise SystemExit(1)
