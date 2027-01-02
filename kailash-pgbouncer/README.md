# Kailash PgBouncer 镜像

PgBouncer 1.26.2 运行时镜像。

公开镜像：`ghcr.io/billgone/pgbouncer:1.26.2`。

镜像由仓库的 Release images workflow 构建。构建阶段从上游 PgBouncer 1.26.2 源码编译，运行镜像只保留 PgBouncer、运行库、PostgreSQL 客户端和入口脚本；基础镜像使用官方 `debian:trixie-slim`，配置由环境变量生成，密码不进入镜像层和启动日志。镜像 `/licenses/` 同时带 Kailash 的 BUSL-1.1 全文与上游 PgBouncer 的 `COPYRIGHT`。

PgBouncer 源码 sha256 已核实为 `a5a8d1e5e1073807d60f0c1850c3c4469dbb43c2c76b76e1eb55cb9cb2c1200b`，GitHub archive 与 codeload 两入口下载字节一致，Dockerfile 已固定该校验值。

## 运行环境变量

| 变量 | 必填 | 缺省 | 说明 |
|---|---|---:|---|
| `DATABASES_HOST` | 是 | 无 | PostgreSQL 服务名，如 `pg-1` |
| `DATABASES_PORT` | 否 | `5432` | PostgreSQL 端口 |
| `DATABASES_DBNAME` | 否 | `kailash` | 后端数据库名 |
| `AUTH_USER` | 否 | `pgbouncer_auth` | 客户端认证查询使用的账号 |
| `PGBOUNCER_AUTH_PASSWORD` | 是 | 无 | `pgbouncer_auth` 密码，secret |
| `PGBOUNCER_ADMIN_PASSWORD` | 是 | 无 | `pgbouncer_admin` 密码，secret |
| `PGBOUNCER_POOL_IDLE_TIMEOUT` | 否 | `60` | 空池对象空闲回收秒数，最多 10 位非负整数 |
| `PGBOUNCER_SERVER_IDLE_TIMEOUT` | 否 | `600` | 服务端连接空闲回收秒数，最多 10 位非负整数 |
| `PGBOUNCER_CONFIG_DIR` | 否 | `/etc/pgbouncer` | 仅用于隔离验证的配置目录覆盖 |
| `PGBOUNCER_BIN` | 否 | `/opt/pgbouncer/pgbouncer` | 仅用于隔离验证的二进制覆盖 |

`PGBOUNCER_ADMIN_PASSWORD` 是观测账号 secret；当前实现要求显式提供，不用空密码启动。

入口脚本以 `postgres` 用户运行：

- `/etc/pgbouncer` 属主为 `postgres`，权限 `0750`。
- `pgbouncer.ini` 和 `userlist.txt` 以 `0600` 原子替换。
- 启动日志打印完整 ini，以及密码替换为 `REDACTED` 的 userlist。
- 两个密码统一限制为非空 `[A-Za-z0-9._-]+`；引号、反斜杠、空白与换行直接拒绝启动，不做转义或静默替换。
- `auth_dbname` 取 `DATABASES_DBNAME`，与 `[databases]` 的后端库名一致。
- 运行层安装 `postgresql-client`，供 compose 用 `psql` 以 `pgbouncer_admin` 执行 `SELECT 1` 做真实认证健康检查。
- `PGBOUNCER_CONFIG_DIR` 与 `PGBOUNCER_BIN` 只用于隔离验证：测试可指向临时目录和假二进制，避免写入 `/etc` 或启动真实 PgBouncer；生产保持默认值。

## PostgreSQL 初始化

`kailash` 数据库中需存在 `pgbouncer_auth` 和 `pgbouncer_admin` 两个 `LOGIN` role，密码分别与运行环境变量一致。认证函数使用 `SECURITY DEFINER`、固定 `search_path = pg_catalog`，并过滤 `rolcanlogin`：

```sql
CREATE OR REPLACE FUNCTION pgbouncer.user_lookup(_username text)
RETURNS TABLE(username name, password text)
LANGUAGE sql STABLE SECURITY DEFINER
SET search_path = pg_catalog
AS $$
  SELECT rolname, rolpassword FROM pg_authid WHERE rolname = _username AND rolcanlogin
$$;
REVOKE ALL ON FUNCTION pgbouncer.user_lookup(text) FROM PUBLIC;
GRANT USAGE ON SCHEMA pgbouncer TO pgbouncer_auth;
GRANT EXECUTE ON FUNCTION pgbouncer.user_lookup(text) TO pgbouncer_auth;
```

`pgbouncer_admin` 仅用于 `SHOW CONFIG` 等观测操作，不参与 release 流程。
