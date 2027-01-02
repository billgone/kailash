# kailash standard reference stack

The standard stack is for deployments that need only the common resource
categories: **PostgreSQL, Elasticsearch, redis-pinned, MinIO, MySQL 8, RabbitMQ,
and Chrome**. It uses the Compose project name `kailash-standard` and publishes
host ports in the `12xxx` range, separate from `full` (`4xxxx`) and the e2e test
stack (`2xxxx`).

## Services

- Control plane: `kailash`, `kailash-cdp-relay`, `kailash-agent`,
  `kailash-init-accounts`, `kailash-init-pgbouncer`, `kailash-init-ops`, `kailash-init`
- Resources: `pg-1` + `pgbouncer-1` (consumer entry), `es-1`, `redis-b` + `proxy-a` (redis-pinned), `minio-1`,
  `mysql-meta` (control-plane metadata database, not a slot resource),
  `mysql-8`, `rabbitmq-1`, `chrome-1`
- Operations: `kailash-tunnel` (chisel server)

`kailash-init-pgbouncer` runs `--pgbouncer-auth-only` after `pg-1` is healthy
and before `pgbouncer-1` starts its authenticated healthcheck.
`kailash-init-ops` runs `--ops-only --skip-pgbouncer-auth` and is a startup gate
for the agent; `kailash-init` runs `--skip-ops` and only checks readiness. The three PG
passwords (`PG_OPS_PASSWORD`, `PGBOUNCER_AUTH_PASSWORD`,
`PGBOUNCER_ADMIN_PASSWORD`) must match `[A-Za-z0-9._-]+`.

**Explicitly excluded:** Hatchet, direct Redis (category `redis`), redis-ns,
MySQL 9, Demo, and team companion services (litellm, gotenberg, and otel-lgtm).
Use [`deploy/full/`](../full/README.md) when those categories are required.

## Agent instances

[`configs/agent.yml`](configs/agent.yml) declares seven instances:

`pg-1`, `es-1`, `redis-b`, `minio-1`, `mysql-8` (version 8.4), `rabbitmq-1`,
and `chrome-1`.

`redis-b` keeps `acl_persist: "true"` and the `./data/camellia-pinned` route
directory, which is included in backups. `mysql-meta` is the control-plane
metadata database and is not registered in the instance pool.

## Published host ports (12xxx)

| Key | Port | Service |
| --- | --- | --- |
| `KAILASH_API_PORT` | 12080 | kailash API |
| `KAILASH_CDP_RELAY_PORT` | 12081 | standalone cdp-relay |
| `KAILASH_AGENT_RELAY_PORT` | 12082 | agent-embedded cdp-relay |
| `KAILASH_TUNNEL_PORT` | 12100 | chisel server control port |
| `PG_PORT` | 12432 | pg-1 (loopback only) |
| `PGBOUNCER_PORT` | 12532 | pgbouncer-1 (consumer entry) |
| `ES_PORT` | 12200 | es-1 |
| `REDIS_PINNED_PROXY_PORT` | 12379 | proxy-a (redis-pinned data plane) |
| `MINIO_API_PORT` / `MINIO_CONSOLE_PORT` | 12000 / 12001 | minio-1 |
| `MYSQL_8_PORT` | 12306 | mysql-8 |
| `RABBITMQ_AMQP_PORT` / `RABBITMQ_MANAGEMENT_PORT` | 12672 / 12673 | rabbitmq-1 |

The `redis-b` backend and `mysql-meta` do not publish host ports; they are
reachable only inside the stack.

## Quick start

```bash
cd deploy/standard
cp .env.example .env
python3 init.py
docker compose --env-file .env --env-file .env.local pull
python3 check.py
python3 up.py
python3 check.py --smoke-slot
```

## Operations

```bash
python3 user.py create alice '<password>'   # sync chisel users and restart kailash-tunnel
python3 backup.py state                     # configuration/state files (stop-the-stack backup)
python3 backup.py infra                     # resource data + agent snapshots (stop-the-stack backup)
python3 restore.py infra <archive>
python3 update-deps.py
python3 down.py
```

`check.py --smoke-slot` uses `redis-pinned` by default, as configured by
`default_smoke_category` in `stack.json`. Other categories, such as PostgreSQL
and Chrome, can be verified through the API.

The init ops-account scripts cover the five bootstrap categories:
`pg.sql`, `es.sh`, `redis.txt`, `minio.sh`, and `mysql.sql`.
