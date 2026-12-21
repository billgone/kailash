#
# Copyright (c) 2026 Yiting Qiang
# SPDX-License-Identifier: BUSL-1.1
#

from __future__ import annotations

import base64
import getpass
import json
import os
import re
import secrets
import shutil
import socket
import string
import subprocess
import sys
import tempfile
import time
import urllib.error
import urllib.parse
import urllib.request
from collections.abc import Callable
from pathlib import Path
from typing import cast
from urllib.error import URLError

from ops import api
from ops.backup import backup_cli, restore_cli
from ops.compose import (
    AGENT_TEMPLATE_REL,
    fix_data_ownership,
    load_chrome_proxy_allowlist,
    render_agent_config,
    run_compose,
    wait_service_exit_code,
    wait_tcp,
)
from ops.config import (
    ENV_FILE,
    ENV_LOCAL_FILE,
    load_env,
    load_stack,
    parse_env_text,
    require_env,
    stack_bool,
    stack_int_map,
    stack_object_list,
    stack_str,
    stack_str_list,
)
from ops.process import confirm_or_exit
from ops.registry import update_deps as run_update_deps

OPS_DIR_NAME: str = "ops"

COMMAND_HELP: dict[str, str] = {
    "init": "usage: python3 init.py [--yes] [--non-interactive]\n\n"
            "首次/补全部署环境：生成 .env（首次从 .env.example 复制）、生成缺失的\n"
            ".env.local 键（随机凭证/机器地址）、预建 data//logs/ 目录、初始化 users.json。\n"
            "已存在的键不覆盖。--non-interactive 表示缺键即报错退出（自动化场景）。",
    "up": "usage: python3 up.py [--yes]\n\n"
          "渲染 agent 清单 → 数据目录属主自愈 → docker compose up -d →\n"
          "等 kailash-init 退出码（非零即失败）。",
    "down": "usage: python3 down.py [--yes]\n\n"
            "docker compose down --remove-orphans；数据保留在 ./data。",
    "check": "usage: python3 check.py [--smoke-slot]\n\n"
             "栈未跑 = 配置/镜像/端口 preflight；栈在跑 = 健康/enabled/实例数冒烟。\n"
             "--smoke-slot 额外执行一次真实 slot acquire/use/release。",
    "user": "usage: python3 user.py {create|delete|passwd|list} [...] [--yes]\n\n"
            "kailash API 用户管理；full/standard 同步 chisel 用户并重启隧道，embedded 无隧道。",
    "backup": "usage: python3 backup.py {state|infra} [--yes]\n\n"
              "全停式备份：state = 配置/状态文件，infra = 资源数据目录 + agent 快照。",
    "restore": "usage: python3 restore.py {state|infra} <archive> [--yes]\n\n"
               "全停式恢复（清空现有目标后解包）；restore 完成后提示跑 check.py。",
    "update-deps": "usage: python3 update-deps.py [--apply NAME=TAG ...] [--choices] [--yes]\n\n"
                   "按每个镜像引用动态解析 registry（内部 self-hosted / GHCR / Docker Hub / Elastic），\n"
                   "tags 分页 + manifest HEAD + 404 死钉点区分；--apply 先校验后改写 .env。",
}

OPS_HELP: str = (
    "usage: python3 ops.py <command> [args...]\n\n"
    "命令：\n"
    "  init / up / down / check / user / backup / restore / update-deps\n"
    "每个命令的详细参数：python3 ops.py <command> --help"
)

_PASSWORD_ALPHABET: str = string.ascii_letters + string.digits
_META_KEY_LENGTH_BYTES: int = 32
_DOCKER_COMMAND_TIMEOUT_SECONDS: int = 60

def find_ops_dir(stack_root: Path) -> Path:

    local = stack_root / OPS_DIR_NAME
    if local.is_dir():
        return local
    shared = stack_root.parent / OPS_DIR_NAME
    if shared.is_dir():
        return shared
    raise RuntimeError(
        f"找不到 ops/ 目录（查 {local} 与 {shared}）——从源码仓运行时 ops 在 deploy/ 下；"
        f"手动拷贝部署仓时须把 deploy/ops 拷成部署仓根 ops/"
    )

def _gen_password() -> str:

    while True:
        password = "".join(secrets.choice(_PASSWORD_ALPHABET) for _ in range(24))
        if (
            any(c.isupper() for c in password)
            and any(c.islower() for c in password)
            and any(c.isdigit() for c in password)
        ):
            return password

def _gen_meta_key() -> str:
    return base64.b64encode(secrets.token_bytes(_META_KEY_LENGTH_BYTES)).decode("ascii")

def _detect_lan_ip() -> str:
    try:
        output = subprocess.run(
            ["ip", "route", "get", "1.1.1.1"],
            capture_output=True,
            text=True,
            timeout=5,
            check=True,
        ).stdout
    except (subprocess.SubprocessError, OSError):
        return ""
    match = re.search(r"\bsrc\s+(\S+)", output)
    return "" if match is None else match.group(1)

def _is_placeholder(value: str) -> bool:
    stripped = value.strip()
    return not stripped or (stripped.startswith("<") and stripped.endswith(">"))

def _looks_secret(key: str) -> bool:
    return key.endswith(("_PASSWORD", "_API_KEY", "_SECRET")) or "PASSWORD" in key

def _merge_env_local(existing: str, updates: dict[str, str]) -> str:
    lines = existing.splitlines()
    seen: set[str] = set()
    for index, line in enumerate(lines):
        stripped = line.strip()
        if not stripped or stripped.startswith("#") or "=" not in stripped:
            continue
        key = stripped.partition("=")[0].strip()
        if key in updates:
            lines[index] = f"{key}={updates[key]}"
            seen.add(key)
    for key, value in updates.items():
        if key not in seen:
            lines.append(f"{key}={value}")
    return "\n".join(lines) + "\n"

def _validate_meta_key(value: str) -> None:
    try:
        decoded = base64.b64decode(value, validate=True)
    except (ValueError, TypeError) as exc:
        raise ValueError(
            "KAILASH_META_ENCRYPTION_KEY 不是合法 Base64（必须是 32 字节的 Base64 编码；"
            "删除该键让 init.py 重新生成）"
        ) from exc
    if len(decoded) != _META_KEY_LENGTH_BYTES:
        raise ValueError(
            f"KAILASH_META_ENCRYPTION_KEY 解码后 {len(decoded)} 字节，必须恰为 "
            f"{_META_KEY_LENGTH_BYTES} 字节（删除该键让 init.py 重新生成）"
        )

def _prompt_value(key: str, default: str, *, secret: bool) -> str:
    while True:
        if secret:
            prompt = f"{key} [{'自动生成' if default else '必填'}]: "
            raw = getpass.getpass(prompt)
        else:
            prompt = f"{key} [{default if default else '必填'}]: "
            raw = input(prompt)
        value = raw.strip() or default
        if value:
            return value
        print(f"  {key} 无默认值，请显式输入")

def _ensure_env_file(stack_root: Path) -> None:
    env_path = stack_root / ENV_FILE
    if env_path.is_file():
        print("✓ .env 已存在，跳过")
        return
    example = stack_root / ".env.example"
    if not example.is_file():
        raise ValueError(f".env 不存在且缺少模板 {example}")
    shutil.copyfile(example, env_path)
    print("✓ .env 已从 .env.example 复制（镜像/端口按模板默认，可按需修改）")

def _write_secret_text(path: Path, text: str) -> None:

    path.parent.mkdir(parents=True, exist_ok=True)
    fd, temp_name = tempfile.mkstemp(prefix=f".{path.name}.", dir=path.parent)
    try:
        os.fchmod(fd, 0o600)
        with os.fdopen(fd, "w", encoding="utf-8") as handle:
            handle.write(text)
            handle.flush()
            os.fsync(handle.fileno())
        os.replace(temp_name, path)
    finally:
        if os.path.exists(temp_name):
            os.unlink(temp_name)

def _ensure_env_local(stack_root: Path, *, non_interactive: bool) -> dict[str, str]:
    example = stack_root / ".env.local.example"
    stack = load_stack(stack_root)
    required = stack_str_list(stack, "required_local_keys")
    if example.is_file():
        keys = list(parse_env_text(example.read_text(encoding="utf-8"), source=str(example)))
    else:
        keys = required
    for key in required:
        if key not in keys:
            keys.append(key)
    if not keys:
        raise ValueError("没有可生成的 .env.local 键（缺 .env.local.example 与 required_local_keys）")

    path = stack_root / ENV_LOCAL_FILE
    existing_text = path.read_text(encoding="utf-8") if path.is_file() else ""
    existing = (
        parse_env_text(existing_text, source=str(path)) if existing_text.strip() else {}
    )
    updates: dict[str, str] = {}
    for key in keys:
        current = existing.get(key, "")
        if key in ("KAILASH_TUNNEL_UID", "KAILASH_TUNNEL_GID"):

            desired = str(os.getuid() if key == "KAILASH_TUNNEL_UID" else os.getgid())
            if current != desired:
                updates[key] = desired
            continue
        if current and not _is_placeholder(current):
            continue
        if key == "KAILASH_PUBLIC_HOST":
            default = _detect_lan_ip()
            secret = False
        elif key == "KAILASH_META_ENCRYPTION_KEY":
            default = _gen_meta_key()
            secret = True
        elif _looks_secret(key):
            default = _gen_password()
            secret = True
        else:
            default = ""
            secret = False
        if non_interactive:
            if not default:
                raise ValueError(
                    f"非交互模式缺少 {key} 的值（先手工写入 .env.local 或改用交互模式）"
                )
            updates[key] = default
        else:
            updates[key] = _prompt_value(key, default, secret=secret)
    if updates:
        _write_secret_text(path, _merge_env_local(existing_text, updates))
        print(f"✓ .env.local 已写入 {len(updates)} 个键")
    else:
        print("✓ .env.local 键已齐全，跳过询问")
    path.chmod(0o600)

    final = parse_env_text(path.read_text(encoding="utf-8"), source=str(path))
    meta_key = final.get("KAILASH_META_ENCRYPTION_KEY", "")
    if meta_key:
        _validate_meta_key(meta_key)
    missing = [
        key
        for key in required
        if key not in final or _is_placeholder(final.get(key, ""))
    ]
    if missing:
        raise ValueError(f".env.local 仍缺必填键: {', '.join(missing)}")
    return final

def _ensure_dirs(stack_root: Path, stack: dict[str, object]) -> None:
    for rel in stack_str_list(stack, "data_dirs"):
        (stack_root / rel).mkdir(parents=True, exist_ok=True)
    for rel in stack_str_list(stack, "log_dirs"):
        (stack_root / rel).mkdir(parents=True, exist_ok=True)
    print("✓ data//logs/ 目录树就绪")

def _ensure_users_json(stack_root: Path) -> None:
    path = stack_root / "configs" / "users.json"
    if path.is_file():
        path.chmod(0o600)
        print("✓ configs/users.json 已存在，跳过")
        return
    _write_secret_text(path, "{}\n")
    print("✓ configs/users.json 已生成（空用户；user.py create 会自动加用户）")

def init(stack_root: Path, argv: list[str]) -> int:
    allowed = {"--yes", "--non-interactive"}
    unknown = [arg for arg in argv if arg not in allowed]
    if unknown:
        raise ValueError(f"init 不支持的参数: {unknown}")
    assume_yes = "--yes" in argv
    non_interactive = "--non-interactive" in argv
    confirm_or_exit("初始化/补全部署环境（幂等，只补不覆盖）", assume_yes=assume_yes)
    stack = load_stack(stack_root)
    _ensure_env_file(stack_root)
    _ensure_env_local(stack_root, non_interactive=non_interactive)
    _ensure_dirs(stack_root, stack)
    if stack_bool(stack, "has_tunnel", False):
        _ensure_users_json(stack_root)
    print("\n下一步：python3 check.py（preflight）→ python3 up.py（起栈）")
    return 0

def _compose_profiles(stack: dict[str, object]) -> tuple[str, ...]:
    return tuple(stack_str_list(stack, "compose_profiles"))

def _public_host(env: dict[str, str]) -> str:
    host = env.get("KAILASH_PUBLIC_HOST", "").strip()
    if not host:
        raise ValueError("KAILASH_PUBLIC_HOST 未设置（.env.local 缺键——先跑 python3 init.py）")
    return host

def up(stack_root: Path, argv: list[str]) -> int:
    allowed = {"--yes"}
    unknown = [arg for arg in argv if arg not in allowed]
    if unknown:
        raise ValueError(f"up 不支持的参数: {unknown}")
    assume_yes = "--yes" in argv
    stack = load_stack(stack_root)
    confirm_or_exit(f"启动 {stack_str(stack, 'stack_type', stack_root.name)} 栈", assume_yes=assume_yes)
    env = load_env(stack_root)
    has_chrome = stack_bool(stack, "has_chrome", "chrome" in stack_int_map(stack, "expected_instances"))
    if has_chrome:
        try:
            allowlist = load_chrome_proxy_allowlist(stack_root / AGENT_TEMPLATE_REL)
        except ValueError as exc:
            raise ValueError(
                f"Chrome proxyPort 白名单未就绪: {exc}——请在 configs/agent.yml 的 chrome-1 "
                f"填写租户→SOCKS 端口映射；未知映射保持 fail-closed"
            ) from exc
        print(f"[up] Chrome proxyPort 白名单已配置（{len(allowlist)} 个租户）")
    if stack_bool(stack, "has_agent", False):
        runtime = render_agent_config(stack_root, _public_host(env))
        print(f"[up] agent 渲染件已生成: {runtime}")
    elif stack_bool(stack, "has_embedded_agent", False):
        template = stack_root / AGENT_TEMPLATE_REL
        if not template.is_file():
            raise ValueError(f"内嵌 agent 配置缺失: {template}")
        print(f"[up] 内嵌 agent 配置就绪: {template}（不渲染独立 agent runtime）")
    fix_data_ownership(stack_root, stack_object_list(stack, "ownership_fixes"), env)
    for service in stack_str_list(stack, "build_services"):
        print(f"[up] 构建本地镜像: {service}")
        run_compose(stack_root, ["build", service], profiles=_compose_profiles(stack))
    run_compose(stack_root, ["up", "-d"], profiles=_compose_profiles(stack))
    init_service = stack_str(stack, "init_service", "kailash-init")
    wait_service_exit_code(stack_root, init_service)
    if stack_bool(stack, "has_tunnel", False):
        tunnel_port = int(require_env(stack_root, "KAILASH_TUNNEL_PORT"))
        wait_tcp("127.0.0.1", tunnel_port)
        print(f"  ✓ kailash-tunnel 控制口 127.0.0.1:{tunnel_port} 可达")
    print("✓ 栈已起且实例注册就绪（python3 check.py --smoke-slot 验证）")
    return 0

def down(stack_root: Path, argv: list[str]) -> int:
    allowed = {"--yes"}
    unknown = [arg for arg in argv if arg not in allowed]
    if unknown:
        raise ValueError(f"down 不支持的参数: {unknown}")
    stack = load_stack(stack_root)
    confirm_or_exit(
        f"停止 {stack_str(stack, 'stack_type', stack_root.name)} 栈（服务中断）",
        assume_yes="--yes" in argv,
    )
    run_compose(stack_root, ["down", "--remove-orphans"], profiles=_compose_profiles(stack))
    print("✓ 栈已停（数据保留在 ./data）")
    return 0

def _image_keys(stack_root: Path, stack: dict[str, object]) -> list[tuple[str, bool]]:

    pins = stack_object_list(stack, "image_pins")
    if pins:
        return [
            (str(pin["env_key"]), bool(pin.get("local", False)))
            for pin in pins
            if "env_key" in pin
        ]
    compose_text = (stack_root / "docker-compose.yml").read_text(encoding="utf-8")
    return [(key, False) for key in sorted(set(re.findall(r"\$\{([A-Z0-9_]+_IMAGE)", compose_text)))]

def _port_keys(stack_root: Path, stack: dict[str, object]) -> list[str]:
    keys = stack_str_list(stack, "port_keys")
    if keys:
        return keys
    compose_text = (stack_root / "docker-compose.yml").read_text(encoding="utf-8")
    return sorted(set(re.findall(r"\$\{([A-Z0-9_]+_PORT)", compose_text)))

def _valid_port(raw: str) -> int | None:

    value = raw.strip()
    if not value.isdigit():
        return None
    port = int(value)
    return port if 1 <= port <= 65_535 else None

def _port_open(port: int) -> bool:
    with socket.socket() as sock:
        sock.settimeout(1)
        return sock.connect_ex(("127.0.0.1", port)) == 0

def _exercise_slot(category: str, slot: dict[str, object]) -> None:

    if category in ("chrome", "demo"):
        print(f"  · {category} slot 无宿主可达端点，连接验证由 /health 探测覆盖")
        return
    endpoint: object = None
    instance = slot.get("instance")
    if isinstance(instance, dict):
        endpoint = instance.get("endpoint")
    connection = slot.get("connection")
    if not isinstance(endpoint, str) and isinstance(connection, dict):
        scheme = connection.get("scheme")
        host = connection.get("host")
        port = connection.get("port")
        if isinstance(host, str) and isinstance(port, int):
            scheme_text = f"{scheme}://" if isinstance(scheme, str) else ""
            endpoint = f"{scheme_text}{host}:{port}"
    if not isinstance(endpoint, str) or not endpoint:
        raise RuntimeError(f"{category} slot 无 endpoint/connection，无法连接验证")
    if endpoint.startswith(("http://", "https://")):
        try:
            with urllib.request.urlopen(endpoint, timeout=5) as response:
                print(f"  · {category} endpoint HTTP {response.status}: {endpoint}")
        except urllib.error.HTTPError as exc:

            print(f"  · {category} endpoint HTTP {exc.code}（可达）: {endpoint}")
        except (URLError, OSError, TimeoutError) as exc:

            raise RuntimeError(f"{category} endpoint 不可达: {endpoint} ({exc})") from exc
        return
    target = endpoint.removeprefix("jdbc:")
    parsed = urllib.parse.urlparse(target if "//" in target else f"//{target}")
    if not parsed.hostname or parsed.port is None:
        raise RuntimeError(f"{category} slot endpoint 无法解析 host:port: {endpoint}")
    wait_tcp(parsed.hostname, parsed.port, timeout=10)
    print(f"  · {category} endpoint TCP 可达: {parsed.hostname}:{parsed.port}")

def _smoke(stack_root: Path, stack: dict[str, object], env: dict[str, str]) -> None:
    category = stack_str(stack, "default_smoke_category", "redis")
    base = _base_url(env)
    token = api.login(base, "root", require_env(stack_root, "KAILASH_ROOT_PASSWORD"))
    authorization = f"Bearer {token}"
    caller_app = "kailash-deploy-check"
    caller_run = f"{os.getpid()}-{int(time.time())}"
    slot = api.acquire_slot(base, authorization, category, caller_app, caller_run)
    slot_id = str(slot["slotId"])
    print(f"  · {category} slot 已 acquire: {slot_id}")
    try:
        health = api.slot_health(base, authorization, slot_id)
        status = health.get("status")
        detail = health.get("healthDetail")
        print(f"  · slot 健康探测: status={status} detail={detail}")

        if status != "ALLOCATED":
            raise RuntimeError(f"无 seed 的 smoke slot 状态不是 ALLOCATED: {status}")
        healthy = detail in ("green", "yellow") or (
            isinstance(detail, str) and (detail == "UP" or detail.startswith("UP:"))
        )
        if not healthy:
            raise RuntimeError(f"slot 健康探测不通过: {detail}")
        expected_agent = stack_str(stack, "expected_agent_id")
        if expected_agent:
            instances = api.list_instances(base, authorization, category)
            agents = {str(item.get("agentId")) for item in instances}
            if agents != {expected_agent}:
                raise RuntimeError(
                    f"{category} 实例归属 agent {sorted(agents)} ≠ 预期 {expected_agent}"
                )
            print(f"  · {category} 实例归属 agent: {expected_agent}")
        _exercise_slot(category, slot)
    finally:
        api.release_slot(base, authorization, slot_id)
        print(f"  · {category} slot 已 release: {slot_id}")

def _base_url(env: dict[str, str]) -> str:
    port = _valid_port(env.get("KAILASH_API_PORT", ""))
    if port is None:
        raise ValueError(".env 缺有效 KAILASH_API_PORT（1-65535 数字）")
    return f"http://127.0.0.1:{port}"

def check(stack_root: Path, smoke_slot: bool = False) -> int:
    stack = load_stack(stack_root)
    failures: list[str] = []

    def fail(message: str) -> None:
        failures.append(message)
        print(f"  ✗ {message}")

    def ok(message: str) -> None:
        print(f"  ✓ {message}")

    print("[1/5] 配置检查")
    try:
        env = load_env(stack_root)
    except ValueError as exc:
        print(f"✗ {exc}（首次部署先跑 python3 init.py）")
        return 1
    for key in stack_str_list(stack, "required_local_keys"):
        if not env.get(key, "").strip():
            fail(f".env.local 缺键或空值: {key}（跑 python3 init.py 生成）")
    if stack_bool(stack, "has_tunnel", False) and not (stack_root / "configs" / "users.json").is_file():
        fail("configs/users.json 不存在（跑 python3 init.py 生成）")
    if stack_bool(stack, "has_chrome", False):
        try:
            allowlist = load_chrome_proxy_allowlist(stack_root / AGENT_TEMPLATE_REL)
        except ValueError as exc:
            fail(f"Chrome proxyPort 白名单未就绪: {exc}")
        else:
            ok(f"Chrome proxyPort 白名单已配置（{len(allowlist)} 个租户）")
    if not failures:
        ok("配置键齐全")

    print("[2/5] docker/compose 可用性")
    docker_ok = True
    for command in (["docker", "version"], ["docker", "compose", "version"]):
        proc = subprocess.run(
            command,
            capture_output=True,
            text=True,
            check=False,
            timeout=_DOCKER_COMMAND_TIMEOUT_SECONDS,
        )
        if proc.returncode != 0:
            fail(f"{' '.join(command)} 失败: {proc.stderr.strip()[:200]}")
            docker_ok = False
            break
    if docker_ok:
        ok("docker + compose 可用")

    print("[3/5] 镜像本地存在")
    images_ok = docker_ok
    if docker_ok:
        missing: list[str] = []
        image_keys = _image_keys(stack_root, stack)
        for key, local_pin in image_keys:
            image = env.get(key, "")
            if not image:
                if local_pin:

                    print(f"  ⚠ {key} 未设置（local 钉点，跳过本地存在性检查）")
                else:
                    fail(f".env 缺镜像键: {key}（先跑 python3 init.py 或补 .env）")
                    missing.append(key)
                continue
            proc = subprocess.run(
                ["docker", "image", "inspect", image],
                capture_output=True,
                text=True,
                check=False,
                timeout=_DOCKER_COMMAND_TIMEOUT_SECONDS,
            )
            if proc.returncode != 0:
                missing.append(image)
                fail(f"镜像缺失: {image}")
        if not missing:
            ok(f"{len(image_keys)} 个镜像全部在本地")
        images_ok = not missing

    api_port = _valid_port(env.get("KAILASH_API_PORT", ""))
    stack_up = api_port is not None and _port_open(api_port)
    runtime_ok = True
    if stack_up:
        print("[4/5] 栈运行冒烟（健康/enabled/实例数）")
        base = _base_url(env)
        try:
            health_payload = api.request_json(base, "/actuator/health")
        except api.ApiError as exc:
            fail(f"kailash /actuator/health 未就绪: {exc}")
            health_payload = None
        if isinstance(health_payload, dict) and health_payload.get("status") == "UP":
            ok("kailash 健康")
            runtime_ports = {
                "has_tunnel": "KAILASH_TUNNEL_PORT",
                "has_relay": "KAILASH_CDP_RELAY_PORT",
                "has_agent": "KAILASH_AGENT_RELAY_PORT",
            }
            for flag, port_key in runtime_ports.items():
                if not stack_bool(stack, flag, False):
                    continue
                raw_port = env.get(port_key, "")
                port = _valid_port(raw_port)
                if port is None or not _port_open(port):
                    fail(f"{port_key} 未监听或端口值非法: {raw_port}（半栈不算通过）")
            try:
                token = api.login(
                    base, "root", require_env(stack_root, "KAILASH_ROOT_PASSWORD")
                )
            except api.ApiError as exc:
                fail(f"root 登录失败（核对 KAILASH_ROOT_PASSWORD）: {exc}")
            else:
                authorization = f"Bearer {token}"
                try:
                    categories = api.list_categories(base, authorization)
                except api.ApiError as exc:
                    fail(f"root 认证/类别查询失败（核对 KAILASH_ROOT_PASSWORD）: {exc}")
                    categories = {}
                expected = stack_int_map(stack, "expected_instances")
                for category, count in expected.items():
                    info = categories.get(category)
                    if info is None:
                        fail(f"category 缺失: {category}")
                        continue
                    if info.get("enabled") is not True:
                        fail(f"category 未 enable: {category}")
                    if info.get("instanceCount") != count:
                        fail(f"{category} 实例数 {info.get('instanceCount')} ≠ 预期 {count}")
                    elif info.get("healthyCount") != count:
                        fail(f"{category} 健康实例数 {info.get('healthyCount')} ≠ 预期 {count}")
                if not failures:
                    ok("类别 enabled + 实例数达预期")
                if smoke_slot and not failures:
                    print("[5/5] slot 冒烟（acquire/use/release）")
                    try:
                        _smoke(stack_root, stack, env)
                    except (RuntimeError, api.ApiError) as exc:
                        fail(f"slot 冒烟失败: {exc}")
                    else:
                        ok("slot acquire/use/release 端到端通过")
                elif smoke_slot:
                    fail("前置检查未通过，跳过 slot 冒烟")
        else:
            fail("kailash /actuator/health 状态不是 UP")
    else:
        print("[4/5] 端口空闲（栈未起时的 preflight）")
        ports_ok = True
        for key in _port_keys(stack_root, stack):
            raw = env.get(key, "")
            port = _valid_port(raw)
            if port is None:
                fail(f"端口键缺失或非法（须为 1-65535 数字）: {key}={raw!r}")
                ports_ok = False
            elif _port_open(port):
                fail(f"端口被占用: {key}={raw}")
                ports_ok = False
        if ports_ok:
            ok("端口全部空闲")
        runtime_ok = ports_ok
        print("· 栈未在跑，跳过健康/实例冒烟（up 后重跑 check.py）")

    if failures:
        print(f"\n✗ check 失败（{len(failures)} 项）")
        return 1
    print("\n✓ check 全部通过")
    return 0 if all([docker_ok, images_ok, runtime_ok]) else 1

def _load_chisel(path: Path) -> dict[str, list[str]]:
    if not path.is_file():
        raise ValueError(f"{path} 不存在（先跑 python3 init.py）")
    body: object = json.loads(path.read_text(encoding="utf-8"))
    if not isinstance(body, dict):
        raise TypeError(f"{path} 非 JSON 对象")
    users: dict[str, list[str]] = {}
    for key, value in body.items():
        if isinstance(key, str) and isinstance(value, list):
            users[key] = [str(item) for item in value]
        else:
            raise TypeError(f"{path} 含非法条目: {key!r}")
    return users

def _save_chisel(path: Path, users: dict[str, list[str]]) -> None:
    _write_secret_text(path, json.dumps(users, indent=2, sort_keys=True) + "\n")

def _sync_chisel_add(path: Path, username: str, password: str) -> None:
    users = _load_chisel(path)
    for key in [item for item in users if item.split(":", 1)[0] == username]:
        del users[key]
    users[f"{username}:{password}"] = [""]
    _save_chisel(path, users)

def _sync_chisel_remove(path: Path, username: str) -> None:
    users = _load_chisel(path)
    for key in [item for item in users if item.split(":", 1)[0] == username]:
        del users[key]
    _save_chisel(path, users)

def _find_user_id(base: str, token: str, username: str) -> str | None:
    for user in api.list_users(base, token):
        if user.get("username") == username:
            user_id = user.get("id")
            if isinstance(user_id, str):
                return user_id
    return None

def _restart_tunnel(stack_root: Path, stack: dict[str, object]) -> None:
    run_compose(stack_root, ["restart", "kailash-tunnel"], profiles=_compose_profiles(stack))
    print("  · kailash-tunnel 已 restart（在跑 chrome 会话被中断——已知会）")

def _read_password_stdin() -> str:

    password = sys.stdin.readline()
    if not password:
        raise ValueError("--password-stdin 未读到密码（stdin 为空）")
    return password.rstrip("\r\n")

def user(stack_root: Path, argv: list[str]) -> int:
    assume_yes = "--yes" in argv
    password_stdin = "--password-stdin" in argv
    args = [arg for arg in argv if arg not in ("--yes", "--password-stdin")]
    if not args:
        raise ValueError("user 需要子命令: create/delete/passwd/list")
    action = args[0]
    rest = args[1:]
    expected = {
        "create": 1 if password_stdin else 2,
        "delete": 1,
        "passwd": 1 if password_stdin else 2,
        "list": 0,
    }
    if action not in expected:
        raise ValueError(f"未知 user 子命令: {action}（可用: create/delete/passwd/list）")
    if password_stdin and action not in ("create", "passwd"):
        raise ValueError("--password-stdin 只支持 create/passwd 子命令")
    if len(rest) != expected[action]:
        raise ValueError(f"user {action} 需要 {expected[action]} 个参数，收到 {len(rest)}")
    stack = load_stack(stack_root)
    has_tunnel = stack_bool(stack, "has_tunnel", False)
    env = load_env(stack_root)
    base = _base_url(env)
    token = api.login(base, "root", require_env(stack_root, "KAILASH_ROOT_PASSWORD"))
    if action != "list":
        confirm_or_exit(f"用户管理 {action}（kailash API + 隧道用户）", assume_yes=assume_yes)
    if action == "list":
        for item in api.list_users(base, token):
            print(f"  {item.get('id')}  {item.get('username')}  {item.get('role')}")
        return 0
    if action == "create":
        username = rest[0]
        password = _read_password_stdin() if password_stdin else rest[1]
        try:
            created = api.create_user(base, token, username, password)
        except api.ApiError as exc:
            if exc.code == "AUTH-1010":

                raise ValueError(
                    f"创建失败（AUTH-1010 昵称被其他用户占用）: 昵称 {username!r} 已存在，"
                    f"无法以它作为新用户 {username} 的昵称——换用户名，或先处理占用该昵称的用户"
                ) from exc
            raise
        if created:
            print(f"  ✓ kailash 用户已创建: {username}")
        else:
            print(f"  · kailash 用户已存在（幂等跳过）: {username}")
            if has_tunnel:
                users_path = stack_root / "configs" / "users.json"
                known = {key.split(":", 1)[0] for key in _load_chisel(users_path)}
                if username not in known:
                    raise ValueError(
                        f"kailash 用户已存在，但 {users_path} 缺 {username} 的 chisel 条目"
                        f"（API 侧密码未知，无法补齐隧道凭证）——"
                        f"用 python3 user.py passwd {username} <newpassword> 重设密码并同步"
                    )
            print(f"  ⚠ kailash 侧密码未变更；如需改密请用: python3 user.py passwd {username} <newpassword>")
        if not created:

            return 0
        if has_tunnel:
            _sync_chisel_add(stack_root / "configs" / "users.json", username, password)
            print(f"  ✓ chisel 用户已同步: {username}")
        else:
            print("  · embedded 栈无隧道，跳过 chisel 同步")
    elif action == "delete":
        username = rest[0]
        user_id = _find_user_id(base, token, username)
        if user_id is None:
            print(f"  · kailash 用户不存在（幂等跳过）: {username}")
        else:
            api.delete_user(base, token, user_id)
            print(f"  ✓ kailash 用户已删除: {username}")
        if has_tunnel:
            _sync_chisel_remove(stack_root / "configs" / "users.json", username)
            print(f"  ✓ chisel 用户已移除: {username}")
        else:
            print("  · embedded 栈无隧道，跳过 chisel 同步")
    else:
        username = rest[0]
        new_password = _read_password_stdin() if password_stdin else rest[1]
        user_id = _find_user_id(base, token, username)
        if user_id is None:
            raise ValueError(f"kailash 用户不存在: {username}")
        api.change_password(base, token, user_id, new_password)
        print(f"  ✓ kailash 密码已更新: {username}")
        if has_tunnel:
            _sync_chisel_add(stack_root / "configs" / "users.json", username, new_password)
            print(f"  ✓ chisel 密码已同步: {username}")
        else:
            print("  · embedded 栈无隧道，跳过 chisel 同步")
    if has_tunnel:
        _restart_tunnel(stack_root, stack)
    return 0

def backup(stack_root: Path, argv: list[str]) -> int:
    return backup_cli(stack_root, argv)

def restore(stack_root: Path, argv: list[str]) -> int:
    return restore_cli(stack_root, argv)

def update_deps(stack_root: Path, argv: list[str]) -> int:
    return run_update_deps(stack_root, argv)

def _handler(command: str) -> Callable[[Path, list[str]], int]:
    handler = globals()[command if command != "update-deps" else "update_deps"]
    return cast(Callable[[Path, list[str]], int], handler)

def main(stack_root: Path, command: str, argv: list[str] | None = None) -> int:

    args: list[str] = list(argv if argv is not None else [])
    if command == "ops":
        if not args or args[0] in ("-h", "--help"):
            print(OPS_HELP)
            return 0
        command, args = args[0], args[1:]
    if command not in COMMAND_HELP:
        print(f"✗ 未知子命令: {command}（可用: {' / '.join(COMMAND_HELP)}）", file=sys.stderr)
        return 2
    if any(arg in ("-h", "--help") for arg in args):
        print(COMMAND_HELP[command])
        return 0
    try:
        find_ops_dir(stack_root)
        if command == "check":
            unknown = [arg for arg in args if arg != "--smoke-slot"]
            if unknown:
                print(f"✗ check 不支持的参数: {unknown}", file=sys.stderr)
                return 2
            return check(stack_root, smoke_slot="--smoke-slot" in args)
        return _handler(command)(stack_root, args)
    except (RuntimeError, ValueError, TypeError, OSError, subprocess.CalledProcessError) as exc:

        print(f"✗ {exc}", file=sys.stderr)
        return 1
