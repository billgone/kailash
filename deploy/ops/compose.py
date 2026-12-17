#
# Copyright (c) 2026 Yiting Qiang
# SPDX-License-Identifier: BUSL-1.1
#

from __future__ import annotations

import json
import re
import socket
import subprocess
import time
from pathlib import Path
from typing import cast

from ops.config import ENV_FILE, ENV_LOCAL_FILE
from ops.process import run_command

COMPOSE_FILE_NAME: str = "docker-compose.yml"
AGENT_TEMPLATE_REL: Path = Path("configs") / "agent.yml"
AGENT_RUNTIME_REL: Path = Path("runtime") / "agent-runtime.yml"
PUBLIC_HOST_TOKEN: str = "${KAILASH_PUBLIC_HOST}"
_FIX_MOUNT_DST: str = "/wxfix"

def compose_command(
    stack_root: Path, args: list[str], *, profiles: tuple[str, ...] = ()
) -> list[str]:

    command: list[str] = ["docker", "compose", "-f", str(stack_root / COMPOSE_FILE_NAME)]
    env_file = stack_root / ENV_FILE
    if env_file.is_file():
        command.extend(["--env-file", str(env_file)])
    env_local = stack_root / ENV_LOCAL_FILE
    if env_local.is_file():
        command.extend(["--env-file", str(env_local)])
    for profile in profiles:
        command.extend(["--profile", profile])
    command.extend(args)
    return command

def run_compose(
    stack_root: Path,
    args: list[str],
    *,
    profiles: tuple[str, ...] = (),
    check: bool = True,
    capture_output: bool = False,
) -> subprocess.CompletedProcess[str]:

    return run_command(
        compose_command(stack_root, args, profiles=profiles),
        cwd=stack_root,
        check=check,
        capture_output=capture_output,
    )

def render_agent_config(stack_root: Path, public_host: str) -> Path:

    template = stack_root / AGENT_TEMPLATE_REL
    if not template.is_file():
        raise ValueError(f"agent 申报模板不存在: {template}")
    text = template.read_text(encoding="utf-8")
    occurrences = text.count(PUBLIC_HOST_TOKEN)
    if occurrences == 0:
        raise ValueError(
            f"{template} 不含 {PUBLIC_HOST_TOKEN} 占位符（实例 endpoint 应经部署机地址渲染）"
        )
    rendered = text.replace(PUBLIC_HOST_TOKEN, public_host)
    if re.search(r"(?i)\$\{kailash_public_host", rendered):
        raise ValueError("渲染后仍残留 KAILASH_PUBLIC_HOST 占位符（核对模板大小写/拼写）")
    runtime = stack_root / AGENT_RUNTIME_REL
    runtime.parent.mkdir(parents=True, exist_ok=True)
    runtime.write_text(rendered, encoding="utf-8")
    return runtime

def _service_container_id(stack_root: Path, service: str) -> str:
    proc = run_compose(
        stack_root, ["ps", "-qa", service], check=False, capture_output=True
    )
    output = (proc.stdout or "").strip()
    container_id = output.splitlines()[-1] if output else ""
    if proc.returncode != 0 or not container_id:
        raise RuntimeError(
            f"compose 服务 {service} 没有容器——docker compose ps -a 排查（compose up 是否成功）"
        )
    return container_id

DOCKER_WAIT_TIMEOUT_SECONDS: int = 600

def wait_service_exit_code(
    stack_root: Path, service: str = "kailash-init", *, timeout: int = DOCKER_WAIT_TIMEOUT_SECONDS
) -> int:

    container_id = _service_container_id(stack_root, service)
    wait = run_command(
        ["docker", "wait", container_id],
        cwd=stack_root,
        capture_output=True,
        timeout=timeout,
    )
    output = (wait.stdout or "").strip()
    exit_code = int(output.splitlines()[-1]) if output else -1
    if wait.returncode != 0 or exit_code != 0:
        raise RuntimeError(
            f"{service} 失败（退出码 {exit_code}）——docker logs {container_id[:12]} 排查"
        )
    return exit_code

def wait_tcp(host: str, port: int, *, timeout: float = 60.0) -> None:

    deadline = time.monotonic() + timeout
    while True:
        sock = socket.socket()
        sock.settimeout(2)
        try:
            sock.connect((host, port))
            sock.close()
            return
        except OSError:
            if time.monotonic() > deadline:
                raise RuntimeError(f"{host}:{port} {timeout:.0f}s 不可达")
            time.sleep(2)

def fix_data_ownership(
    stack_root: Path,
    fixes: list[dict[str, object]],
    env: dict[str, str],
) -> None:

    for raw in fixes:
        rel = str(raw["path"])
        uid = int(cast(int | str, raw["uid"]))
        gid = int(cast(int | str, raw["gid"]))
        image_key = str(raw["image_key"])
        image = env.get(image_key, "").strip()
        if not image:
            raise ValueError(f".env 缺 {image_key}（数据目录属主自愈要用）")
        target = stack_root / rel
        dirty = True
        if target.is_dir():
            stat = target.stat()
            if stat.st_uid != uid or stat.st_gid != gid:
                print(f"[up] {rel} 目录属主非 {uid}:{gid}（当前 {stat.st_uid}:{stat.st_gid}）")
            else:
                probe = run_command(
                    [
                        "docker",
                        "run",
                        "--rm",
                        "--user",
                        "0",
                        "--entrypoint",
                        "find",
                        "-v",
                        f"{target}:{_FIX_MOUNT_DST}",
                        image,
                        _FIX_MOUNT_DST,
                        "(",
                        "-not",
                        "-uid",
                        str(uid),
                        "-o",
                        "-not",
                        "-gid",
                        str(gid),
                        ")",
                        "-print",
                        "-quit",
                    ],
                    cwd=stack_root,
                    check=False,
                    capture_output=True,
                )
                if probe.returncode != 0:
                    raise RuntimeError(
                        f"find 属主探测失败（rc={probe.returncode}）: "
                        f"{(probe.stderr or '').strip()}"
                    )
                dirty = bool((probe.stdout or "").strip())
                if not dirty:
                    continue
                print(f"[up] {rel} 内容存在非 {uid}:{gid} 属主的文件")
        else:
            target.mkdir(parents=True, exist_ok=True)
            print(f"[up] {rel} 不存在——已预建（属主 {target.stat().st_uid}）")
        print(f"[up] {rel} → docker({image_key}) chown -R {uid}:{gid} 修正")
        proc = run_command(
            [
                "docker",
                "run",
                "--rm",
                "--user",
                "0",
                "--entrypoint",
                "chown",
                "-v",
                f"{target}:{_FIX_MOUNT_DST}",
                image,
                "-R",
                f"{uid}:{gid}",
                _FIX_MOUNT_DST,
            ],
            cwd=stack_root,
            check=False,
            capture_output=True,
        )
        if proc.returncode != 0:
            raise RuntimeError(
                f"docker chown 失败（rc={proc.returncode}）——手动执行: docker run --rm "
                f"--user 0 -v {target}:{_FIX_MOUNT_DST} {image} chown -R {uid}:{gid} "
                f"{_FIX_MOUNT_DST}"
            )
        print(f"[up] ✓ {rel} 属主 → {uid}:{gid}")

_CHROME_BLOCK = re.compile(
    r"^    - name: chrome-1[ \t]*\n(?P<body>.*?)(?=^    - name:|\Z)",
    re.MULTILINE | re.DOTALL,
)
_ALLOWLIST_VALUE = re.compile(
    r"^        proxy-port-allowlist:[ \t]*(?P<value>.+?)[ \t]*$",
    re.MULTILINE,
)

def _decode_yaml_scalar(raw: str) -> str:
    value = raw.strip()
    if len(value) >= 2 and value[0] == value[-1] == "'":
        return value[1:-1].replace("''", "'")
    if len(value) >= 2 and value[0] == value[-1] == '"':
        decoded: object = json.loads(value)
        if not isinstance(decoded, str):
            raise ValueError("proxy-port-allowlist 双引号值必须是字符串")
        return decoded
    return value

def load_chrome_proxy_allowlist(path: Path) -> dict[str, list[int]]:

    try:
        text = path.read_text(encoding="utf-8")
    except OSError as exc:
        raise ValueError(f"agent 申报模板不存在或不可读: {path}") from exc
    block = _CHROME_BLOCK.search(text)
    if block is None:
        raise ValueError("agent 申报模板缺少 chrome-1 实例")
    match = _ALLOWLIST_VALUE.search(block.group("body"))
    if match is None:
        raise ValueError("chrome-1 缺少 attributes.proxy-port-allowlist")
    try:
        raw_map: object = json.loads(_decode_yaml_scalar(match.group("value")))
    except json.JSONDecodeError as exc:
        raise ValueError("proxy-port-allowlist 不是合法 JSON") from exc
    if not isinstance(raw_map, dict) or not raw_map:
        raise ValueError("proxy-port-allowlist 必须是非空 JSON 对象")
    result: dict[str, list[int]] = {}
    for tenant, ports in raw_map.items():
        if not isinstance(tenant, str) or not tenant:
            raise ValueError("proxy-port-allowlist 租户名必须是非空字符串")
        if not isinstance(ports, list) or not ports:
            raise ValueError(f"租户 {tenant!r} 的 SOCKS 端口列表不能为空")
        parsed: list[int] = []
        for port in ports:
            if isinstance(port, bool) or not isinstance(port, int) or not 1 <= port <= 65_535:
                raise ValueError(f"租户 {tenant!r} 的 SOCKS 端口必须是 1–65535 整数")
            parsed.append(port)
        result[tenant] = parsed
    return result
