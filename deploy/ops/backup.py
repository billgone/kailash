#
# Copyright (c) 2026 Yiting Qiang
# SPDX-License-Identifier: BUSL-1.1
#

from __future__ import annotations

import logging
import os
import shutil
import tarfile
from datetime import datetime
from pathlib import Path
from zoneinfo import ZoneInfo

from ops.compose import fix_data_ownership, run_compose, wait_service_exit_code
from ops.config import (
    load_env,
    load_stack,
    require_env,
    stack_object_list,
    stack_str,
    stack_str_list,
)
from ops.process import confirm_or_exit, run_command

log: logging.Logger = logging.getLogger("kailash.deploy")
BACKUP_DIR: str = "backups"
LOCK_FILE_NAME: str = ".lock"
_TOOL_IMAGE_KEY_DEFAULT: str = "KAILASH_INIT_IMAGE"
_MOUNT_DATA: str = "/pkg/data"
_MOUNT_ROOT: str = "/dst"
_MOUNT_OUT: str = "/out"

def _shanghai_now() -> datetime:
    return datetime.now(ZoneInfo("Asia/Shanghai"))

def _artifact_path(stack_root: Path, kind: str, now: datetime) -> Path:
    directory = stack_root / BACKUP_DIR / kind / now.strftime("%Y-%m")
    directory.mkdir(parents=True, exist_ok=True, mode=0o700)

    (stack_root / BACKUP_DIR).chmod(0o700)
    (stack_root / BACKUP_DIR / kind).chmod(0o700)
    directory.chmod(0o700)
    return directory / f"{kind}-{now.strftime('%Y-%m%d-T%H%M%S-%f')}.tar.gz"

def _tool_image(stack_root: Path, stack: dict[str, object]) -> str:
    key = stack_str(stack, "tool_image_key", _TOOL_IMAGE_KEY_DEFAULT)
    return require_env(stack_root, key)

def _data_members(stack: dict[str, object]) -> list[str]:

    members: list[str] = []
    for rel in stack_str_list(stack, "data_dirs"):
        parts = Path(rel).parts
        if len(parts) != 2 or parts[0] != "data":
            raise ValueError(f"stack.json data_dirs 条目必须是 data/<name>: {rel}")
        members.append(parts[1])
    return members

def _state_paths(stack: dict[str, object]) -> list[str]:
    return stack_str_list(stack, "state_paths")

def _infra_services(stack: dict[str, object]) -> list[str]:
    return stack_str_list(stack, "infra_services")

def _compose(stack_root: Path, args: tuple[str, ...]) -> None:
    run_compose(stack_root, list(args))

def tar_infra_command(
    tool_image: str, stack_root: Path, out: Path, stage: Path, members: list[str]
) -> list[str]:

    uid, gid = os.getuid(), os.getgid()
    member_args = " ".join([*(f"data/{member}" for member in members), "infra-logs"])
    return [
        "docker",
        "run",
        "--rm",
        "--user",
        "0",
        "--entrypoint",
        "sh",
        "-v",
        f"{stack_root / 'data'}:{_MOUNT_DATA}:ro",
        "-v",
        f"{stage}:/pkg/infra-logs:ro",
        "-v",
        f"{out.parent}:{_MOUNT_OUT}",
        tool_image,
        "-c",
        (
            f'tar --exclude="*.sock" -czf "{_MOUNT_OUT}/{out.name}" -C /pkg {member_args}'
            f' && chmod 600 "{_MOUNT_OUT}/{out.name}"'
            f' && chown {uid}:{gid} "{_MOUNT_OUT}/{out.name}"'
        ),
    ]

def clear_infra_command(tool_image: str, stack_root: Path, members: list[str]) -> list[str]:
    targets = " ".join(f"{_MOUNT_ROOT}/data/{member}" for member in members)
    return [
        "docker",
        "run",
        "--rm",
        "--user",
        "0",
        "--entrypoint",
        "sh",
        "-v",
        f"{stack_root / 'data'}:{_MOUNT_ROOT}/data",
        tool_image,
        "-c",
        f"rm -rf {targets}",
    ]

def clear_state_command(tool_image: str, stack_root: Path, paths: list[str]) -> list[str]:
    targets = " ".join(f"{_MOUNT_ROOT}/{path}" for path in paths)
    return [
        "docker",
        "run",
        "--rm",
        "--user",
        "0",
        "--entrypoint",
        "sh",
        "-v",
        f"{stack_root}:{_MOUNT_ROOT}",
        tool_image,
        "-c",
        f"rm -rf {targets}",
    ]

def extract_infra_command(
    tool_image: str, stack_root: Path, file: Path, members: list[str]
) -> list[str]:

    source = file.resolve()
    return [
        "docker",
        "run",
        "--rm",
        "--user",
        "0",
        "--entrypoint",
        "tar",
        "-v",
        f"{stack_root}:{_MOUNT_ROOT}",
        "-v",
        f"{source.parent}:/in:ro",
        tool_image,
        "-xzf",
        f"/in/{source.name}",
        "-C",
        _MOUNT_ROOT,
        *[f"data/{member}" for member in members],
    ]

def _export_infra_logs(stack_root: Path, stack: dict[str, object], stage: Path) -> None:
    stage.mkdir(parents=True, exist_ok=True)
    for service in _infra_services(stack):
        proc = run_compose(
            stack_root, ["logs", "--no-color", service], check=False, capture_output=True
        )
        (stage / f"{service}.log").write_text(proc.stdout or "", encoding="utf-8")

def _tar_state(out: Path, stack_root: Path, paths: list[str]) -> None:
    out.parent.mkdir(parents=True, exist_ok=True, mode=0o700)
    out.parent.chmod(0o700)
    if out.exists():
        raise FileExistsError(f"备份产物已存在，拒绝覆盖: {out}")
    with tarfile.open(out, "w:gz") as tar:
        for rel in paths:
            source = stack_root / rel
            if source.exists():
                tar.add(source, arcname=rel)
            else:
                print(f"  · 跳过不存在: {source}")
    out.chmod(0o600)

def _acquire_backup_lock(stack_root: Path) -> Path:

    lock_path = stack_root / BACKUP_DIR / LOCK_FILE_NAME
    lock_path.parent.mkdir(parents=True, exist_ok=True)
    try:
        fd = os.open(lock_path, os.O_CREAT | os.O_EXCL | os.O_WRONLY, 0o600)
    except FileExistsError as exc:
        raise RuntimeError(
            f"已有备份在跑（锁已存在: {lock_path}）——并发备份会互相打断全停窗口；"
            f"确认没有在跑的备份后手工删除该锁再试"
        ) from exc
    os.close(fd)
    return lock_path

def _release_backup_lock(lock_path: Path) -> None:
    try:
        lock_path.unlink()
    except OSError:
        log.warning("备份锁清理失败: %s", lock_path, exc_info=True)

def backup(stack_root: Path, mode: str) -> int:

    if mode not in ("state", "infra"):
        raise ValueError(f"备份类型必须是 state/infra: {mode}")
    stack = load_stack(stack_root)
    lock_path = _acquire_backup_lock(stack_root)
    try:
        if mode == "state":
            return _backup_state(stack_root, stack)
        return _backup_infra(stack_root, stack)
    finally:
        _release_backup_lock(lock_path)

def _backup_state(stack_root: Path, stack: dict[str, object]) -> int:
    out = _artifact_path(stack_root, "state", _shanghai_now())
    print("· 全栈 stop（备份一致性）……")
    _compose(stack_root, ("stop",))
    try:
        _tar_state(out, stack_root, _state_paths(stack))
    finally:
        _compose(stack_root, ("start",))
    print(f"✓ 备份完成: {out}")
    return 0

def _backup_infra(stack_root: Path, stack: dict[str, object]) -> int:
    out = _artifact_path(stack_root, "infra", _shanghai_now())
    out.parent.mkdir(parents=True, exist_ok=True)
    if out.exists():
        raise FileExistsError(f"备份产物已存在，拒绝覆盖: {out}")
    stage = stack_root / BACKUP_DIR / ".log-staging"
    try:
        _export_infra_logs(stack_root, stack, stage)
        print("· 全栈 stop（备份一致性）……")
        _compose(stack_root, ("stop",))
        try:
            run_command(
                tar_infra_command(
                    _tool_image(stack_root, stack), stack_root, out, stage,
                    _data_members(stack),
                ),
                cwd=stack_root,
            )
        except BaseException:

            try:
                out.unlink()
            except OSError:
                log.warning("清理失败的不完整备份产物失败: %s", out, exc_info=True)
            raise
        finally:
            _compose(stack_root, ("start",))
    finally:
        try:
            shutil.rmtree(stage)
        except OSError:
            log.warning("清理日志快照 staging 失败: %s", stage, exc_info=True)
    print(f"✓ 备份完成: {out}")
    return 0

def _reject_prefix_conflicts(allowed_paths: list[str]) -> None:

    for index, first in enumerate(allowed_paths):
        first_path = Path(first)
        for second in allowed_paths[index + 1 :]:
            second_path = Path(second)
            if first_path in second_path.parents or second_path in first_path.parents:
                raise ValueError(
                    f"备份白名单前缀冲突（既是文件又是目录前缀，拒绝二义清库）: {first} 与 {second}"
                )

def _required_roots(mode: str, allowed_paths: list[str]) -> list[tuple[str, Path]]:

    required: list[tuple[str, Path]] = []
    for raw in allowed_paths:
        path = Path(raw)
        if mode == "infra":
            required.append((f"data/{raw}", Path("data") / path))
        elif path.parts[0] != "logs":
            required.append((raw, path))
    return required

def _require_roots_covered(
    mode: str, allowed_paths: list[str], member_paths: list[Path]
) -> None:

    missing = [
        tar_name
        for tar_name, root in _required_roots(mode, allowed_paths)
        if not any(member_path == root or root in member_path.parents for member_path in member_paths)
    ]
    if missing:
        raise ValueError(f"备份缺必需成员（拒绝半包恢复）: {', '.join(missing)}")

def _reject_file_dir_member_conflicts(members: list[tarfile.TarInfo]) -> None:

    regular_names = {Path(member.name) for member in members if member.isreg()}
    for member in members:
        member_path = Path(member.name)
        for file_path in regular_names:
            if file_path != member_path and file_path in member_path.parents:
                raise ValueError(
                    f"备份内路径既是文件又是目录前缀（拒绝解包）: {file_path}"
                )

def validate_archive(archive: Path, mode: str, allowed_paths: list[str]) -> None:

    if mode not in ("state", "infra"):
        raise ValueError(f"恢复类型必须是 state/infra: {mode}")
    prefixes: list[Path] = []
    for raw_prefix in allowed_paths:
        prefix = Path(raw_prefix)
        if prefix.is_absolute() or ".." in prefix.parts:
            raise ValueError(f"备份白名单路径非法: {raw_prefix}")
        if mode == "infra":
            prefix = Path("data") / prefix
        prefixes.append(prefix)
    _reject_prefix_conflicts(allowed_paths)
    with tarfile.open(archive, "r:gz") as tar:
        members = tar.getmembers()
        member_paths: list[Path] = []
        for member in members:
            member_path = Path(member.name)
            if member_path.is_absolute() or ".." in member_path.parts:
                raise ValueError(f"备份包含越界成员（拒绝解包）: {member.name}")
            if not (member.isreg() or member.isdir()):
                raise ValueError(f"备份包含非常规成员（拒绝链接/设备）: {member.name}")
            in_data = any(
                member_path == prefix or prefix in member_path.parents for prefix in prefixes
            )
            in_logs = mode == "infra" and (
                member_path == Path("infra-logs") or Path("infra-logs") in member_path.parents
            )
            if not (in_data or in_logs):
                raise ValueError(f"{mode} 备份包含未授权路径: {member.name}")
            member_paths.append(member_path)
        _reject_file_dir_member_conflicts(members)
        _require_roots_covered(mode, allowed_paths, member_paths)

def _restore_state(stack_root: Path, stack: dict[str, object], archive: Path) -> None:
    validate_archive(archive, "state", _state_paths(stack))
    print("· 清 state 路径（容器内 root）……")
    run_command(
        clear_state_command(_tool_image(stack_root, stack), stack_root, _state_paths(stack)),
        cwd=stack_root,
    )
    with tarfile.open(archive, "r:gz") as tar:
        for member in tar.getmembers():

            if hasattr(tarfile, "data_filter"):
                tar.extract(member, stack_root, filter="data")
            else:
                tar.extract(member, stack_root)
    for rel in (".env.local", "configs/users.json"):
        secret = stack_root / rel
        if secret.exists():
            secret.chmod(0o600)
    print(f"✓ 已解包: {archive.name}")

    try:
        fix_data_ownership(
            stack_root, stack_object_list(stack, "ownership_fixes"), load_env(stack_root)
        )
    except ValueError as exc:
        log.warning("restore 后数据目录属主自愈跳过: %s", exc)
        print(f"⚠ 属主自愈跳过: {exc}")

def _restore_infra(stack_root: Path, stack: dict[str, object], archive: Path) -> None:
    validate_archive(archive, "infra", _data_members(stack))
    tool_image = _tool_image(stack_root, stack)
    print("· 清 infra 数据（容器内 root）……")
    run_command(
        clear_infra_command(tool_image, stack_root, _data_members(stack)), cwd=stack_root
    )
    print("· 解包 data（容器内 root，还原 ownership）……")
    run_command(
        extract_infra_command(tool_image, stack_root, archive, _data_members(stack)),
        cwd=stack_root,
    )
    print(f"✓ 已解包: {archive.name}")

def _restore_bring_up(stack_root: Path, stack: dict[str, object]) -> None:

    print("· compose up -d 并等 kailash-init 就绪……")
    _compose(stack_root, ("up", "-d"))
    init_service = stack_str(stack, "init_service", "kailash-init")
    try:
        wait_service_exit_code(stack_root, init_service)
    except RuntimeError as exc:
        raise RuntimeError(
            f"{exc}——restore 后 init 未就绪：docker compose -f "
            f"{stack_root / 'docker-compose.yml'} logs {init_service} 排查；"
            f"确认恢复包完整后重试 restore"
        ) from exc

def restore(stack_root: Path, mode: str, archive: Path) -> int:
    if mode not in ("state", "infra"):
        raise ValueError(f"恢复类型必须是 state/infra: {mode}")
    if not archive.is_file():
        raise ValueError(f"备份文件不存在: {archive}")
    stack = load_stack(stack_root)

    validate_archive(
        archive, mode, _state_paths(stack) if mode == "state" else _data_members(stack)
    )
    print("· 全栈 stop……")
    _compose(stack_root, ("stop",))
    restore_error: BaseException | None = None
    try:
        if mode == "state":
            _restore_state(stack_root, stack, archive)
        else:
            _restore_infra(stack_root, stack, archive)
    except BaseException as exc:  # noqa: BLE001 - 先记下，把栈拉回后重新上抛
        restore_error = exc

    _restore_bring_up(stack_root, stack)
    if restore_error is not None:
        raise restore_error
    print("✓ 恢复完成且栈已就绪——跑 python3 check.py --smoke-slot 验证")
    return 0

def backup_cli(stack_root: Path, argv: list[str]) -> int:
    assume_yes = "--yes" in argv
    args = [arg for arg in argv if arg != "--yes"]
    if len(args) != 1:
        raise ValueError("backup 需要且仅需要 <state|infra>")
    confirm_or_exit(f"全停式 {args[0]} 备份（服务中断）", assume_yes=assume_yes)
    return backup(stack_root, args[0])

def restore_cli(stack_root: Path, argv: list[str]) -> int:
    assume_yes = "--yes" in argv
    args = [arg for arg in argv if arg != "--yes"]
    if len(args) != 2:
        raise ValueError("restore 需要 <state|infra> <archive>")
    confirm_or_exit(
        f"全停式恢复 {args[0]}（清空现有数据后覆盖）", assume_yes=assume_yes
    )
    if not assume_yes and (
        input(f"⚠ 将清空 {args[0]} 现有数据并恢复 {args[1]}，继续？[y/N] ") != "y"
    ):
        print("已取消")
        return 1
    return restore(stack_root, args[0], Path(args[1]))
