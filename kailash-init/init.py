#
# Copyright (c) 2026 Yiting Qiang
# SPDX-License-Identifier: BUSL-1.1
#

import base64
import hashlib
import http.cookiejar
import importlib
import json
import logging
import os
import re
import shlex
import subprocess
import sys
import time
import urllib.error
import urllib.parse
import urllib.request
from collections.abc import Mapping, Sequence
from pathlib import Path
from typing import Any, NamedTuple, NoReturn

LOG: logging.Logger = logging.getLogger("kailash-init")

_READY_DEADLINE_SECONDS: float = 180.0
_READY_POLL_INTERVAL_SECONDS: float = 3.0

_OPENER: urllib.request.OpenerDirector = urllib.request.build_opener(
    urllib.request.ProxyHandler({})
)

def _fail(message: str) -> NoReturn:
    LOG.error("%s", message)
    sys.exit(1)

OPS_SCRIPT_DIR: Path = Path("/ops-accounts")

_INSTANCE_NAME_RE: re.Pattern[str] = re.compile(r"^[a-z0-9][a-z0-9-]*$")

_PG_DB_RE: re.Pattern[str] = re.compile(r"^[A-Za-z0-9_]+$")

_PG_PASSWORD_RE: re.Pattern[str] = re.compile(r"^[A-Za-z0-9._-]+$")

def _prefix_of(service_name: str) -> str:

    return service_name.upper().replace("-", "_")

class OpsInstance(NamedTuple):

    name: str
    category: str
    endpoint: str | None

def parse_ops_instances(env: Mapping[str, str]) -> tuple[OpsInstance, ...]:

    raw = env.get("INSTANCES", "").strip()
    if not raw:
        return ()
    specs: list[OpsInstance] = []
    for name in raw.split():
        prefix = _prefix_of(name)
        category = env.get(f"{prefix}_CATEGORY", "").strip()
        if not category:
            _fail(f"env {prefix}_CATEGORY 未设置（实例 {name} 必填键——ops 建号段的实例类别）")
        specs.append(OpsInstance(
            name=name,
            category=category,
            endpoint=env.get(f"{prefix}_ENDPOINT", "").strip() or None,
        ))
    return tuple(specs)

class OpsTask(NamedTuple):

    label: str
    host: str
    argv: tuple[str, ...] | None
    sql_file: str | None
    extra_env: dict[str, str]
    redis_commands: tuple["RedisCommand", ...] | None = None

class RedisCommand(NamedTuple):

    argv: tuple[str, ...]
    stdin_text: str | None

def split_sql_statements(text: str) -> list[str]:

    lines = [ln for ln in text.splitlines() if ln.strip() and not ln.strip().startswith("--")]
    parts = [part.strip() for part in "\n".join(lines).split(";")]
    return [part for part in parts if part]

def _require_ops_env(env: Mapping[str, str], key: str, instance: str) -> str:

    value = env.get(key, "").strip()
    if not value:
        _fail(f"实例 {instance} 声明了 ops 建号但缺 env {key}（compose kailash-init 段注入清单核对）")
    return value

def _require_pg_password(env: Mapping[str, str], key: str, instance: str) -> str:

    value = env.get(key, "")
    if not _PG_PASSWORD_RE.fullmatch(value):
        _fail(
            f"实例 {instance} 的 env {key} 必须非空，且只能包含字母、数字、点、下划线和连字符"
        )
    return value

def _ops_plan_postgresql(
    env: Mapping[str, str], spec: OpsInstance, *, include_pgbouncer_auth: bool = True
) -> OpsTask:
    user = _require_ops_env(env, "OPS_PG_SUPERUSER_USER", spec.name)
    password = _require_ops_env(env, "OPS_PG_SUPERUSER_PASSWORD", spec.name)
    ops_password = _require_pg_password(env, "PG_OPS_PASSWORD", spec.name)
    auth_password = _require_pg_password(env, "PGBOUNCER_AUTH_PASSWORD", spec.name) if include_pgbouncer_auth else ""
    admin_password = _require_pg_password(env, "PGBOUNCER_ADMIN_PASSWORD", spec.name) if include_pgbouncer_auth else ""

    if not spec.endpoint:
        _fail(
            f"实例 {spec.name} 声明了 ops 建号但缺 env {_prefix_of(spec.name)}_ENDPOINT"
            "（postgresql 建号从 endpoint 提取库名）"
        )
    db = spec.endpoint.rsplit("/", 1)[-1].strip()
    if not _PG_DB_RE.fullmatch(db):
        _fail(f"实例 {spec.name} 的 PG endpoint 无法解析合法库名：{spec.endpoint}")
    auth_script = f" -f {OPS_SCRIPT_DIR}/pgbouncer.sql" if include_pgbouncer_auth else ""
    argv = (
        "sh", "-c",
        (
            f'psql -h {spec.name} -p 5432 -U "$PG_SUPER_USER" -d "{db}" '
            f"-v ON_ERROR_STOP=1 -f {OPS_SCRIPT_DIR}/pg.sql{auth_script}"
        ),
    )
    extra_env = {
        "PGPASSWORD": password,
        "PG_SUPER_USER": user,
        "PG_OPS_PASSWORD": ops_password,
    }
    if include_pgbouncer_auth:
        extra_env["PGBOUNCER_AUTH_PASSWORD"] = auth_password
        extra_env["PGBOUNCER_ADMIN_PASSWORD"] = admin_password
    return OpsTask(
        f"postgresql/{spec.name}", spec.name, argv, None, extra_env,
    )

def _ops_plan_mysql(env: Mapping[str, str], spec: OpsInstance) -> OpsTask:
    super_pw = _require_ops_env(env, "OPS_MYSQL_SUPERUSER_PASSWORD", spec.name)
    ops_pw = _require_ops_env(env, "MYSQL_OPS_PASSWORD", spec.name)
    if not re.fullmatch(r"[A-Za-z0-9]+", ops_pw):
        _fail(f"实例 {spec.name} 的 MYSQL_OPS_PASSWORD 含非字母数字字符——占位符拼接约定只允许生成器字形")
    return OpsTask(
        f"mysql/{spec.name}", spec.name, None, str(OPS_SCRIPT_DIR / "mysql.sql"),
        {"MYSQL_SUPERUSER_PASSWORD": super_pw, "MYSQL_OPS_PASSWORD": ops_pw},
    )

def _ops_plan_redis(env: Mapping[str, str], spec: OpsInstance) -> OpsTask:
    super_pw = _require_ops_env(env, "OPS_REDIS_SUPERUSER_PASSWORD", spec.name)

    ops_pw = env.get("REDIS_OPS_PASSWORD", "")
    if not ops_pw.strip():
        _fail(f"实例 {spec.name} 声明了 ops 建号但缺 env REDIS_OPS_PASSWORD（compose kailash-init 段注入清单核对）")

    text = (OPS_SCRIPT_DIR / "redis.txt").read_text(encoding="utf-8")
    lines = [
        line for line in text.splitlines()
        if line.strip() and not line.lstrip().startswith("#")
    ]
    base = ("redis-cli", "--json", "--no-auth-warning", "-h", spec.name, "-p", "6379")
    placeholder = "__REDIS_OPS_PASSWORD__"
    commands: list[RedisCommand] = []
    for line_number, line in enumerate(lines, start=1):
        try:
            args = shlex.split(line)
        except ValueError:
            _fail(f"实例 {spec.name} 的 redis.txt 第 {line_number} 条命令分词失败")
        if not args:
            continue
        placeholder_args = [arg for arg in args if placeholder in arg]
        if not placeholder_args:
            commands.append(RedisCommand(base + tuple(args), None))
            continue
        if len(placeholder_args) > 1:
            _fail(f"实例 {spec.name} 的 redis.txt 第 {line_number} 条命令含多个密码占位符")
        token = placeholder_args[0]

        if token == f">{placeholder}":
            stdin_text = f">{ops_pw}"
        elif token == placeholder:
            stdin_text = ops_pw
        else:
            _fail(
                f"实例 {spec.name} 的 redis.txt 第 {line_number} 条命令的密码占位符必须独占参数"
                f"（{placeholder} 或 >{placeholder}）"
            )
        commands.append(RedisCommand(base + ("-X", token, *args), stdin_text))

    return OpsTask(
        f"{spec.category}/{spec.name}", spec.name, None, None,
        {"REDISCLI_AUTH": super_pw}, tuple(commands),
    )

def _ops_plan_elasticsearch(env: Mapping[str, str], spec: OpsInstance) -> OpsTask:
    super_pw = _require_ops_env(env, "OPS_ES_SUPERUSER_PASSWORD", spec.name)
    ops_pw = _require_ops_env(env, "ES_OPS_PASSWORD", spec.name)
    argv = ("bash", str(OPS_SCRIPT_DIR / "es.sh"))
    return OpsTask(
        f"elasticsearch/{spec.name}", spec.name, argv, None,
        {"ES_URL": f"http://{spec.name}:9200", "ELASTIC_PASSWORD": super_pw, "ES_OPS_PASSWORD": ops_pw},
    )

def _ops_plan_minio(env: Mapping[str, str], spec: OpsInstance) -> OpsTask:
    user = _require_ops_env(env, "OPS_MINIO_SUPERUSER_USER", spec.name)
    password = _require_ops_env(env, "OPS_MINIO_SUPERUSER_PASSWORD", spec.name)
    ops_pw = _require_ops_env(env, "MINIO_OPS_PASSWORD", spec.name)

    argv = ("bash", str(OPS_SCRIPT_DIR / "minio.sh"))
    return OpsTask(
        f"minio/{spec.name}", spec.name, argv, None,
        {
            "MINIO_URL": f"http://{spec.name}:9000",
            "MINIO_ROOT_USER": user,
            "MINIO_ROOT_PASSWORD": password,
            "MINIO_OPS_PASSWORD": ops_pw,
            "HOME": "/tmp",
        },
    )

_OPS_BUILDERS = {
    "postgresql": _ops_plan_postgresql,
    "elasticsearch": _ops_plan_elasticsearch,
    "redis": _ops_plan_redis,

    "redis-pinned": _ops_plan_redis,
    "redis-ns": _ops_plan_redis,
    "minio": _ops_plan_minio,
    "mysql": _ops_plan_mysql,
}

def ops_bootstrap_plan(
    env: Mapping[str, str], specs: Sequence[OpsInstance], *, include_pgbouncer_auth: bool = True
) -> list[OpsTask]:

    tasks: list[OpsTask] = []
    for spec in specs:
        if not _INSTANCE_NAME_RE.fullmatch(spec.name):
            _fail(f"实例名非法（栈内寻址/sh 嵌入安全约束）：{spec.name!r}")
        prefix = _prefix_of(spec.name)
        if not env.get(f"{prefix}_OPS_USERNAME", "").strip():
            if spec.category in _OPS_BUILDERS:
                LOG.info(
                    "实例 %s（%s）未声明 %s_OPS_*——按 admin 直连形态消费（凭证在 agent.yml），不建 ops 账号",
                    spec.name, spec.category, prefix,
                )
            continue
        if spec.category == "postgresql":
            tasks.append(
                _ops_plan_postgresql(env, spec, include_pgbouncer_auth=include_pgbouncer_auth)
            )
            continue
        builder = _OPS_BUILDERS.get(spec.category)
        if builder is None:
            _fail(f"实例 {spec.name} 声明了 OPS_* 但类别 {spec.category} 无 ops 建号适配器")
        tasks.append(builder(env, spec))
    return tasks

def _run_pgbouncer_auth_bootstrap(env: Mapping[str, str]) -> None:

    user = _require_ops_env(env, "OPS_PG_SUPERUSER_USER", "pgbouncer-auth")
    password = _require_ops_env(env, "OPS_PG_SUPERUSER_PASSWORD", "pgbouncer-auth")
    auth_password = _require_pg_password(env, "PGBOUNCER_AUTH_PASSWORD", "pgbouncer-auth")
    admin_password = _require_pg_password(env, "PGBOUNCER_ADMIN_PASSWORD", "pgbouncer-auth")
    host = env.get("PGBOUNCER_AUTH_PG_HOST", "pg-1").strip()
    db = env.get("PGBOUNCER_AUTH_DBNAME", "kailash").strip()
    if not _INSTANCE_NAME_RE.fullmatch(host):
        _fail(f"PgBouncer 认证的 PG host 非法：{host!r}")
    if not _PG_DB_RE.fullmatch(db):
        _fail(f"PgBouncer 认证的 PG 库名非法：{db!r}")
    if not OPS_SCRIPT_DIR.is_dir():
        _fail(f"ops 脚本目录未挂载：{OPS_SCRIPT_DIR}")
    argv = (
        "sh", "-c",
        (
            f'psql -h {host} -p 5432 -U "$PG_SUPER_USER" -d "{db}" '
            f"-v ON_ERROR_STOP=1 -f {OPS_SCRIPT_DIR}/pgbouncer-auth.sql"
        ),
    )
    result = subprocess.run(
        argv,
        env={
            **os.environ,
            "PGPASSWORD": password,
            "PG_SUPER_USER": user,
            "PGBOUNCER_AUTH_PASSWORD": auth_password,
            "PGBOUNCER_ADMIN_PASSWORD": admin_password,
        },
        check=False,
    )
    if result.returncode != 0:
        _fail(f"PgBouncer 认证建号失败（exit {result.returncode}）——输出见上方日志")

def _run_ops_bootstrap(
    env: Mapping[str, str], specs: Sequence[OpsInstance], *, include_pgbouncer_auth: bool = True
) -> None:

    if not specs:
        LOG.info("INSTANCES 未设置——跳过 ops 建号（本地 e2e 栈形态：无 ops 建号输入）")
        return
    tasks = ops_bootstrap_plan(env, specs, include_pgbouncer_auth=include_pgbouncer_auth)
    if not tasks:
        LOG.info("ops 建号：实例清单内无 <P>_OPS_USERNAME 声明，跳过（全部按 admin 直连形态）")
        return
    if not OPS_SCRIPT_DIR.is_dir():
        _fail(f"ops 脚本目录未挂载：{OPS_SCRIPT_DIR}（compose kailash-init 段 volumes 核对）")
    for task in tasks:
        LOG.info("ops 建号: %s", task.label)
        if task.redis_commands is not None:
            _run_redis_task(task)
        elif task.argv is not None:
            result = subprocess.run(task.argv, env={**os.environ, **task.extra_env}, check=False)
            if result.returncode != 0:
                _fail(f"ops 建号失败（{task.label}，exit {result.returncode}）——输出见上方日志")
        else:
            _run_mysql_task(task)
    LOG.info("ops 建号完成：%d 实例", len(tasks))

def _redact_redis_output(task: OpsTask, text: str) -> str:

    passwords: set[str] = {task.extra_env.get("REDISCLI_AUTH", "")}
    for command in task.redis_commands or ():
        if command.stdin_text:
            passwords.add(command.stdin_text)
            passwords.add(command.stdin_text.removeprefix(">"))
    variants: set[str] = set()
    for password in passwords:
        if password:
            variants.update((
                password,
                json.dumps(password, ensure_ascii=False)[1:-1],
                json.dumps(password, ensure_ascii=True)[1:-1],
            ))

    for variant in sorted(variants, key=len, reverse=True):
        text = text.replace(variant, "***")
    return text

def _run_redis_task(task: OpsTask) -> None:

    assert task.redis_commands is not None
    for command in task.redis_commands:
        stdin_kwargs: dict[str, Any] = {}
        if command.stdin_text is not None:
            stdin_kwargs = {"input": command.stdin_text}
        result = subprocess.run(
            command.argv, env={**os.environ, **task.extra_env}, check=False,
            capture_output=True, text=True, **stdin_kwargs,
        )
        safe_stdout = _redact_redis_output(task, result.stdout or "")
        safe_stderr = _redact_redis_output(task, result.stderr or "")
        if result.returncode != 0 or (result.stdout or "").startswith("error:"):
            detail = safe_stdout or safe_stderr
            _fail(f"ops 建号失败（{task.label}，exit {result.returncode}）：{detail}")
        if safe_stdout:
            LOG.info("redis-cli 输出（%s）: %s", task.label, safe_stdout.strip())
        if safe_stderr:
            LOG.info("redis-cli stderr（%s）: %s", task.label, safe_stderr.strip())

def _run_mysql_task(task: OpsTask) -> None:

    pymysql: Any = importlib.import_module("pymysql")
    assert task.sql_file is not None
    text = Path(task.sql_file).read_text(encoding="utf-8")
    text = text.replace("__MYSQL_OPS_PASSWORD__", task.extra_env["MYSQL_OPS_PASSWORD"])
    conn: Any = pymysql.connect(
        host=task.host, port=3306, user="root",
        password=task.extra_env["MYSQL_SUPERUSER_PASSWORD"],
    )
    try:
        with conn.cursor() as cur:
            for stmt in split_sql_statements(text):
                cur.execute(stmt)
        conn.commit()
    finally:
        conn.close()

_IDP_SPA_CLIENT_ID: str = "tangka-user"
_IDP_SPA_REDIRECT_URI: str = "http://127.0.0.1:5173/user/oidc/callback"

_TOKEN_RENEW_MARGIN_SECONDS: float = 10.0

class _NoRedirect(urllib.request.HTTPRedirectHandler):

    def redirect_request(
        self, req: urllib.request.Request, fp: Any, code: int, msg: str, headers: Any, newurl: str
    ) -> None:
        return None

def _location_param(location: str, name: str) -> str | None:

    query_start = location.find("?")
    if query_start < 0:
        return None
    for pair in location[query_start + 1 :].split("&"):
        eq = pair.find("=")
        if eq > 0 and name == pair[:eq]:
            return urllib.parse.unquote(pair[eq + 1 :])
    return None

def _bootstrap_iam_token(
    iam_url: str, issuer_host: str, tenant: str, email: str, password: str
) -> str:

    host_header = issuer_host.split("://", 1)[-1]
    headers = {"Host": host_header}
    cookie_jar = http.cookiejar.CookieJar()
    opener = urllib.request.build_opener(
        urllib.request.ProxyHandler({}),
        urllib.request.HTTPCookieProcessor(cookie_jar),
        _NoRedirect(),
    )

    def open(url: str, **kw: Any) -> tuple[int, str, Any]:
        req = urllib.request.Request(url, headers={**headers, **kw.pop("headers", {})}, **kw)
        try:
            with opener.open(req, timeout=30) as resp:
                return resp.status, resp.read().decode("utf-8", errors="replace"), resp.headers
        except urllib.error.HTTPError as e:
            return e.code, e.read().decode("utf-8", errors="replace"), e.headers

    status, body, _ = open(f"{iam_url}/idp/login")
    if status != 200:
        _fail(f"iam 登录页 HTTP {status}（核对 KAILASH_IAM_URL）：{body[:200]}")
    csrf = next(
        (c.value for c in cookie_jar if c.name == "XSRF-TOKEN"), None
    )
    if not csrf:
        _fail("iam 登录页未发 XSRF-TOKEN cookie——登录链前置缺失")
    status, body, _ = open(
        f"{iam_url}/idp/api/login",
        data=json.dumps(
            {"tenantCode": tenant, "identifier": email, "password": password}
        ).encode("utf-8"),
        headers={"Content-Type": "application/json", "X-XSRF-TOKEN": csrf},
        method="POST",
    )
    if status != 204:
        _fail(f"iam JSON 登录 HTTP {status}（核对 KAILASH_IAM_ROOT_EMAIL/PASSWORD）：{body[:200]}")

    verifier = base64.urlsafe_b64encode(os.urandom(48)).decode().rstrip("=")
    challenge = base64.urlsafe_b64encode(
        hashlib.sha256(verifier.encode()).digest()
    ).decode().rstrip("=")
    authorize_url = (
        f"{iam_url}/oauth2/authorize?response_type=code&client_id={_IDP_SPA_CLIENT_ID}"
        f"&redirect_uri={urllib.parse.quote(_IDP_SPA_REDIRECT_URI, safe='')}"
        f"&scope=openid%20profile&state=kailash-init-{os.urandom(8).hex()}"
        f"&code_challenge={challenge}&code_challenge_method=S256"
    )
    status, body, resp_headers = open(authorize_url)
    if status != 302:
        _fail(f"iam authorize HTTP {status}（预期 302）：{body[:200]}")
    code = _location_param(resp_headers.get("Location", ""), "code")
    if not code:
        _fail("iam authorize 302 Location 无授权码")

    status, body, _ = open(
        f"{iam_url}/oauth2/token",
        data=urllib.parse.urlencode(
            {
                "grant_type": "authorization_code",
                "code": code,
                "redirect_uri": _IDP_SPA_REDIRECT_URI,
                "client_id": _IDP_SPA_CLIENT_ID,
                "code_verifier": verifier,
            }
        ).encode("utf-8"),
        headers={"Content-Type": "application/x-www-form-urlencoded"},
        method="POST",
    )
    if status != 200:
        _fail(f"iam token 交换 HTTP {status}：{body[:200]}")
    access: Any = json.loads(body).get("access_token")
    if not isinstance(access, str) or not access:
        _fail("iam token 响应缺 access_token")
    return access

def _jwt_exp(token: str) -> float:

    payload_b64 = token.split(".")[1]
    payload = json.loads(
        base64.urlsafe_b64decode(payload_b64 + "=" * (-len(payload_b64) % 4)).decode("utf-8")
    )
    exp: Any = payload.get("exp")
    if not isinstance(exp, (int, float)):
        _fail("iam token payload 缺 exp——无法做重引导判断")
    return float(exp)

class _IamTokenSource:

    def __init__(self, iam_url: str, issuer_host: str, tenant: str, email: str, password: str) -> None:
        self._args = (iam_url, issuer_host, tenant, email, password)
        self._token: str = ""
        self._exp: float = 0.0

    def token(self) -> str:
        if self._token and time.time() < self._exp - _TOKEN_RENEW_MARGIN_SECONDS:
            return self._token
        self._token = _bootstrap_iam_token(*self._args)
        self._exp = _jwt_exp(self._token)
        LOG.info("iam root token 已引导（剩余 %.0fs）", max(self._exp - time.time(), 0.0))
        return self._token

def parse_expected_instances(env: Mapping[str, str]) -> dict[str, int]:

    raw = env.get("KAILASH_EXPECTED_INSTANCES", "").strip()
    if not raw:
        return {}
    expected: dict[str, int] = {}
    for token in raw.split():
        if "=" not in token:
            _fail(f"KAILASH_EXPECTED_INSTANCES 畸形 token（应为 category=count）：{token!r}")
        category, _, count_raw = token.partition("=")
        category = category.strip()
        if not category or not count_raw.isdigit() or int(count_raw) < 1:
            _fail(
                f"KAILASH_EXPECTED_INSTANCES 畸形 token（category 非空 + count 正整数）：{token!r}"
            )
        expected[category] = int(count_raw)
    return expected

def _request(

    method: str, url: str, *, body: Mapping[str, Any] | None = None,
    bearer: str | None = None,
) -> tuple[int, str]:

    headers = {"Content-Type": "application/json"}
    if bearer is not None:
        headers["Authorization"] = f"Bearer {bearer}"
    data = None if body is None else json.dumps(body).encode("utf-8")
    req = urllib.request.Request(url, data=data, headers=headers, method=method)
    try:
        with _OPENER.open(req, timeout=30) as resp:
            return resp.status, resp.read().decode("utf-8", errors="replace")
    except urllib.error.HTTPError as e:
        return e.code, e.read().decode("utf-8", errors="replace")

def _require_env(key: str) -> str:
    value = os.environ.get(key, "").strip()
    if not value:
        _fail(f"env {key} 未设置——kailash-init environment 契约缺失")
    return value

def _create_local_user(
    base_url: str,
    root_password: str,
    user: str,
    password: str,
    role: str,
    agent_pool: str | None = None,
    tenant_id: str | None = None,
) -> None:

    status, body = _request(
        "POST", f"{base_url}/api/auth/login",
        body={"username": "root", "password": root_password},
    )
    if status != 200:
        _fail(f"root 登录失败 HTTP {status}（核对 KAILASH_ROOT_PASSWORD）：{body[:200]}")
    token: Any = json.loads(body).get("token")
    if not isinstance(token, str) or not token:
        _fail("root 登录响应无 token")
    body_fields: dict[str, Any] = {
        "username": user,
        "nickName": user,
        "password": password,
        "role": role,
    }
    if agent_pool is not None:
        body_fields["agentPool"] = agent_pool
    if tenant_id is not None:
        body_fields["tenantId"] = tenant_id
    status, body = _request(
        "POST", f"{base_url}/api/users",
        body=body_fields,
        bearer=token,
    )
    if status == 409:
        LOG.info("%s 账号已存在: %s", role, user)
    elif status < 200 or status >= 300:
        _fail(f"创建 {role} 账号失败 HTTP {status}：{body[:200]}")
    else:
        LOG.info("%s 账号已创建: %s", role, user)

def _category_readiness(items: object, expected: Mapping[str, int]) -> dict[str, str]:

    pending: dict[str, str] = {}
    if not isinstance(items, list):
        return {category: "?/0/0 → 响应非数组" for category in expected}
    counts: dict[str, tuple[int, int]] = {}
    for item in items:
        if isinstance(item, dict):
            total = item.get("instanceCount", 0)
            healthy = item.get("healthyCount", 0)
            counts[str(item.get("category"))] = (
                int(total) if isinstance(total, (int, float)) else 0,
                int(healthy) if isinstance(healthy, (int, float)) else 0,
            )
    for category, want in expected.items():
        have, healthy = counts.get(category, (0, 0))
        if have < want or healthy < want:
            pending[category] = f"{have}/{healthy}/{want}"
    return pending

def _wait_ready(
    base_url: str,
    expected: Mapping[str, int],
    login_credentials: tuple[str, str] | None = None,
    token_source: "_IamTokenSource | None" = None,
) -> None:

    if not expected:
        LOG.info("KAILASH_EXPECTED_INSTANCES 未设置——跳过实例就绪校验（无栈内 agent 的形态）")
        return
    if token_source is not None:
        token: str | None = None
    else:
        if login_credentials is None:
            _fail("local 就绪校验缺少登录凭证")
        username, password = login_credentials
        status, body = _request(
            "POST", f"{base_url}/api/auth/login",
            body={"username": username, "password": password},
        )
        if status != 200:
            _fail(f"{username} 登录失败 HTTP {status}（核对登录凭证）：{body[:200]}")
        payload: Any = json.loads(body)
        value = payload.get("token") if isinstance(payload, dict) else None
        if not isinstance(value, str) or not value:
            _fail("登录响应无 token")
        token = value
    deadline = time.monotonic() + _READY_DEADLINE_SECONDS
    while True:
        auth: dict[str, Any] = {}
        if token_source is not None:
            auth["bearer"] = token_source.token()
        else:
            auth["bearer"] = token
        status, body = _request("GET", f"{base_url}/api/categories", **auth)
        if status == 200:
            items: Any = json.loads(body)
            pending = _category_readiness(items, expected)
            if not pending:
                LOG.info("agent 注册实例到齐（含健康门）")
                return
            LOG.info("实例未到齐（注册/健康/预期）: %s", pending)
        if time.monotonic() >= deadline:
            _fail(
                f"就绪校验超时（{_READY_DEADLINE_SECONDS:.0f}s）——最近响应 HTTP {status}: {body[:200]}"
                f"（核对 kailash-agent 容器日志：WS 连接/注册失败会让实例计数永不达标）"
            )
        time.sleep(_READY_POLL_INTERVAL_SECONDS)

def _wait_relay_ready(relay_url: str) -> None:

    deadline = time.monotonic() + _READY_DEADLINE_SECONDS
    status = 0
    body = ""
    while True:
        try:
            status, body = _request("GET", f"{relay_url}/actuator/health")
        except urllib.error.URLError as e:

            status, body = 0, str(e)
        if status == 200:
            try:
                payload: Any = json.loads(body)
            except json.JSONDecodeError:
                payload = None
            if isinstance(payload, dict) and payload.get("status") == "UP":
                LOG.info("独立 cdp-relay 已就绪: %s", relay_url)
                return
        if time.monotonic() >= deadline:
            _fail(
                f"独立 cdp-relay 就绪校验超时（{_READY_DEADLINE_SECONDS:.0f}s）——"
                f"最近响应 HTTP {status}: {body[:200]}（核对 AGENT 账号密码与 relay 日志）"
            )
        time.sleep(_READY_POLL_INTERVAL_SECONDS)

def _e2e_credentials() -> tuple[str, str] | None:

    e2e_password = os.environ.get("KAILASH_CLIENT_PASSWORD", "").strip()
    if not e2e_password:
        return None
    e2e_user = os.environ.get("KAILASH_CLIENT_USER", "e2e-runner").strip()
    return (e2e_user, e2e_password)

def _create_local_accounts(
    base_url: str, root_password: str, *, no_relay: bool = False
) -> None:

    e2e_creds = _e2e_credentials()
    if e2e_creds is None:
        LOG.info("KAILASH_CLIENT_PASSWORD 未设置——跳过 e2e 用户创建（用户经运维工具管理）")
    else:
        e2e_user, e2e_password = e2e_creds
        _create_local_user(base_url, root_password, e2e_user, e2e_password, "USER")
    if no_relay:
        LOG.info("--no-relay：跳过 relay 与公共 agent 建号（embedded 内嵌 agent 无独立账号）")
        return
    relay_agent_password = _require_env("KAILASH_CDP_RELAY_AGENT_PASSWORD")
    relay_agent_user = os.environ.get(
        "KAILASH_CDP_RELAY_AGENT_USERNAME", "kailash-cdp-relay"
    ).strip()

    _create_local_user(
        base_url,
        root_password,
        relay_agent_user,
        relay_agent_password,
        "AGENT",
        agent_pool="PROVIDER",
    )

    public_agent_password = os.environ.get("KAILASH_PUBLIC_AGENT_PASSWORD", "").strip()
    public_agent_user = os.environ.get("KAILASH_PUBLIC_AGENT_USERNAME", "").strip()
    if public_agent_user and public_agent_password:
        _create_local_user(
            base_url,
            root_password,
            public_agent_user,
            public_agent_password,
            "AGENT",
            agent_pool="TENANT",
            tenant_id="tenant-default",
        )
    elif public_agent_user or public_agent_password:
        _fail(
            "KAILASH_PUBLIC_AGENT_USERNAME 与 KAILASH_PUBLIC_AGENT_PASSWORD 必须成对设置"
            "（只设其一 = 配置漂移，fail-fast 而非半建号）"
        )
    else:
        LOG.info("KAILASH_PUBLIC_AGENT_* 未设置——跳过公共 agent 建号（无栈内 agent 的形态）")

def main() -> None:
    logging.basicConfig(level=logging.INFO, format="%(asctime)s [kailash-init] %(message)s")

    if "--ops-only" in sys.argv[1:]:
        _run_ops_bootstrap(
            os.environ,
            parse_ops_instances(os.environ),
            include_pgbouncer_auth="--skip-pgbouncer-auth" not in sys.argv[1:],
        )
        return

    if "--pgbouncer-auth-only" in sys.argv[1:]:
        _run_pgbouncer_auth_bootstrap(os.environ)
        return
    base_url = os.environ.get("KAILASH_URL", "http://kailash:18080").strip()
    root_password = _require_env("KAILASH_ROOT_PASSWORD")
    expected = parse_expected_instances(os.environ)

    no_relay = "--no-relay" in sys.argv[1:]

    if "--accounts-only" in sys.argv[1:]:
        if os.environ.get("KAILASH_AUTH_MODE", "").strip() == "external":
            LOG.info("accounts-only 模式 + external：无本地建号，直接退出")
            return
        LOG.info("accounts-only 模式：只跑建号段（就绪校验归 kailash-init 全量容器）")
        _create_local_accounts(base_url, root_password, no_relay=no_relay)
        LOG.info("accounts-only 模式：建号段完成，退出")
        return

    token_source: _IamTokenSource | None = None
    ready_credentials: tuple[str, str] | None = None
    if os.environ.get("KAILASH_AUTH_MODE", "").strip() == "external":
        token_source = _IamTokenSource(
            _require_env("KAILASH_IAM_URL"),
            _require_env("KAILASH_IAM_ISSUER"),
            _require_env("KAILASH_IAM_TENANT_CODE"),
            _require_env("KAILASH_IAM_ROOT_EMAIL"),
            _require_env("KAILASH_IAM_ROOT_PASSWORD"),
        )
        LOG.info(
            "external 模式：跳过本地建号（用户面归 wxcount-iam；公共 agent external 认证未实现），就绪校验用 iam root Bearer"
        )
    else:

        e2e_creds = _e2e_credentials()
        if e2e_creds is not None:
            ready_credentials = e2e_creds
        else:
            LOG.info("KAILASH_CLIENT_PASSWORD 未设置——就绪校验用 root")
            ready_credentials = ("root", root_password)

    if "--skip-ops" not in sys.argv[1:]:
        _run_ops_bootstrap(
            os.environ,
            parse_ops_instances(os.environ),
            include_pgbouncer_auth="--skip-pgbouncer-auth" not in sys.argv[1:],
        )
    _wait_ready(base_url, expected, login_credentials=ready_credentials, token_source=token_source)
    if no_relay:
        LOG.info("--no-relay：跳过独立 cdp-relay 健康门（embedded 无 relay 服务）")
    else:
        _wait_relay_ready(
            os.environ.get("KAILASH_CDP_RELAY_URL", "http://kailash-cdp-relay:18081").strip()
        )
    LOG.info("kailash-init 完成")

if __name__ == "__main__":
    main()
