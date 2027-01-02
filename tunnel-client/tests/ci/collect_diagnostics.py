#
# Copyright (c) 2026 Yiting Qiang
# SPDX-License-Identifier: BUSL-1.1
#

from __future__ import annotations

import os
import shutil
import subprocess
import sys
from pathlib import Path

ENV_KIND = "KTC_KIND"
ENV_DIAG_DIR = "KTC_DIAG_DIR"

EXIT_OK, EXIT_ARGS = 0, 2

_RUN_TIMEOUT_S = 60.0

_JOURNALCTL_CMD = ["sudo", "journalctl", "-u", "kailash-tunnel-client", "--no-pager"]

DIAG_SOURCES: dict[str, list[tuple[Path, str]]] = {
    "msi": [
        (Path(r"%LOCALAPPDATA%\Kailash Tunnel Client") / "installer.log", "installer.log"),
        (Path(r"%LOCALAPPDATA%\Kailash Tunnel Client") / "client.log", "client.log"),
    ],
    "dmg": [
        (
            Path.home() / "Library" / "Logs" / "kailash-tunnel-client" / "client.log",
            "client.log",
        ),
    ],
    "deb": [
        (Path("/var/log/kailash-tunnel-client/client.log"), "client.log"),
    ],
}

def run(cmd: list[str], timeout_s: float) -> subprocess.CompletedProcess[str]:

    return subprocess.run(
        cmd,
        capture_output=True,
        text=True,
        encoding="utf-8",
        errors="replace",
        timeout=timeout_s,
        check=False,
    )

def _warn_skip(what: str, detail: str) -> None:

    print(f"[collect-diagnostics] 跳过（不阻断）：{what}：{detail}", file=sys.stderr)

def _expand_src(src: Path) -> Path:

    text = str(src)
    if "%" not in text:
        return src
    return Path(os.path.expandvars(text))

def _copy_if_exists(src: Path, dst: Path) -> bool:

    if not src.is_file():
        return False
    try:
        shutil.copyfile(src, dst)
    except OSError as exc:
        _warn_skip(f"拷贝 {src} → {dst}", repr(exc))
        return False
    return True

def _collect_via_sudo_cat(src: Path, dst: Path) -> bool:

    try:
        proc = run(["sudo", "cat", str(src)], _RUN_TIMEOUT_S)
    except (OSError, subprocess.TimeoutExpired) as exc:
        _warn_skip(f"`sudo cat {src}`", repr(exc))
        return False
    if proc.returncode != 0:
        _warn_skip(
            f"`sudo cat {src}` 非零（多半是日志不存在——装包前就失败）",
            f"退出码 {proc.returncode}，stderr 尾部：{proc.stderr[-200:]!r}",
        )
        return False
    try:
        dst.write_text(proc.stdout, encoding="utf-8")
    except OSError as exc:
        _warn_skip(f"写 {dst}", repr(exc))
        return False
    return True

def _capture_journalctl(dst: Path) -> bool:

    try:
        proc = run(_JOURNALCTL_CMD, _RUN_TIMEOUT_S)
    except (OSError, subprocess.TimeoutExpired) as exc:
        _warn_skip("`journalctl`", repr(exc))
        return False
    if proc.returncode != 0:
        _warn_skip(
            "`journalctl` 非零",
            f"退出码 {proc.returncode}，stderr 尾部：{proc.stderr[-200:]!r}",
        )
        return False
    try:
        dst.write_text(proc.stdout, encoding="utf-8")
    except OSError as exc:
        _warn_skip(f"写 {dst}", repr(exc))
        return False
    return True

def collect(kind: str, diag_dir: Path) -> list[str]:

    sources = DIAG_SOURCES.get(kind)
    if sources is None:
        raise ValueError(f"不认识的 kind：{kind!r}（支持 msi/dmg/deb）")
    try:
        diag_dir.mkdir(parents=True, exist_ok=True)
    except OSError as exc:
        _warn_skip(f"诊断目录创建（{diag_dir}）", repr(exc))
        return []
    collected: list[str] = []
    for raw_src, target_name in sources:
        src = _expand_src(raw_src)
        if kind == "deb":
            if _collect_via_sudo_cat(src, diag_dir / target_name):
                collected.append(target_name)
        elif _copy_if_exists(src, diag_dir / target_name):
            collected.append(target_name)
    if kind == "deb" and _capture_journalctl(diag_dir / "journalctl.log"):
        collected.append("journalctl.log")
    return collected

def main(argv: list[str] | None = None) -> int:

    kind = os.environ.get(ENV_KIND, "")
    if kind not in DIAG_SOURCES:
        print(f"{ENV_KIND} 必须是 msi/dmg/deb 之一，得到 {kind!r}", file=sys.stderr)
        return EXIT_ARGS
    diag_raw = os.environ.get(ENV_DIAG_DIR, "")
    if not diag_raw:
        print(f"缺环境变量 {ENV_DIAG_DIR}（诊断目录）", file=sys.stderr)
        return EXIT_ARGS
    copied = collect(kind, Path(diag_raw))
    if copied:
        print(f"[collect-diagnostics] 已收集 {len(copied)} 个诊断文件：{'、'.join(copied)}")
    else:
        print(
            "[collect-diagnostics] 没有收到任何平台日志（多半是装包前就失败，"
            "日志本来没有）；KTC_DIAG_DIR 里 msiexec/steps 等驱动自留的诊断仍在原处"
        )
    return EXIT_OK

if __name__ == "__main__":
    sys.exit(main())
