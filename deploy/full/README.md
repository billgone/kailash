# kailash full reference stack

The full stack includes all 11 resource categories, the kailash control plane,
and a public data-plane agent. It publishes host ports in the `4xxxx` range and
uses the Compose project name `kailash-full`. It does not reuse `kailash-prod`,
so local validation cannot take over a production stack.

## Services

- Control plane: `kailash`, `kailash-cdp-relay`, `kailash-agent`,
  `kailash-init-accounts`, `kailash-init-pgbouncer`, `kailash-init-ops`, `kailash-init`
- Resources: `pg-1` + `pgbouncer-1` (consumer entry), `es-1`, `redis-1` (category `redis`), `redis-b` + `proxy-a`
  (redis-pinned), `redis-c` + `proxy-b` (redis-ns), `minio-1`,
  `hatchet-meta-pg`, `hatchet-1`, `mysql-meta` (control-plane metadata database),
  `mysql-8`, `mysql-9`, `rabbitmq-1`, `chrome-1`
- Operations: `kailash-tunnel` (chisel server), `hatchet-log-rotate`

`kailash-init-pgbouncer` runs `--pgbouncer-auth-only` after `pg-1` is healthy
and before `pgbouncer-1` starts its authenticated healthcheck.
`kailash-init-ops` runs `--ops-only --skip-pgbouncer-auth` and is a startup gate
for the agent; `kailash-init` runs `--skip-ops` and only checks readiness. The three PG
passwords (`PG_OPS_PASSWORD`, `PGBOUNCER_AUTH_PASSWORD`,
`PGBOUNCER_ADMIN_PASSWORD`) must match `[A-Za-z0-9._-]+`.

`HATCHET_META_PG_USER` / `HATCHET_META_PG_PASSWORD` are independent from
`PG_ADMIN_USER` / `PG_ADMIN_PASSWORD`. The password is generated into
`.env.local`; the resident agent only receives the Hatchet-specific pair.

The stack does not include team companion services (litellm, gotenberg, or
otel-lgtm) or Jenkins; they are not part of the kailash product.

## Agent instances

[`configs/agent.yml`](configs/agent.yml) declares 12 instances:

`pg-1`, `es-1`, `redis-1`, `redis-b`, `redis-c`, `minio-1`, `hatchet-1`,
`mysql-8`, `mysql-9`, `rabbitmq-1`, `demo-1` (demo instance mode; in-memory
driver state inside the agent container), and `chrome-1` (connected directly to
`chrome-1:9222` inside the stack).

`redis-b` and `redis-c` keep `acl_persist: "true"`, so the driver runs
`ACL SAVE` after every ACL change. Route data is stored in
`./data/camellia-pinned` and `./data/camellia-ns`; both directories survive
`down`/`up` and are included in backups.

## Published host ports (4xxxx)

| Key | Port | Service |
| --- | --- | --- |
| `KAILASH_API_PORT` | 48080 | kailash API |
| `KAILASH_CDP_RELAY_PORT` | 48081 | standalone cdp-relay |
| `KAILASH_AGENT_RELAY_PORT` | 48082 | agent-embedded cdp-relay |
| `PG_PORT` | 45432 | pg-1 (loopback only) |
| `PGBOUNCER_PORT` | 46432 | pgbouncer-1 (consumer entry) |
| `ES_PORT` | 49200 | es-1 |
| `REDIS_1_PORT` | 46379 | redis-1 |
| `REDIS_PINNED_PROXY_PORT` | 46400 | proxy-a (redis-pinned data plane) |
| `REDIS_NS_PROXY_PORT` | 46401 | proxy-b (redis-ns data plane) |
| `MINIO_API_PORT` / `MINIO_CONSOLE_PORT` | 49000 / 49001 | minio-1 |
| `HATCHET_META_PG_PORT` | 45433 | Hatchet metadata PostgreSQL |
| `HATCHET_GRPC_PORT` / `HATCHET_REST_PORT` | 47077 / 48888 | hatchet-1 |
| `MYSQL_8_PORT` / `MYSQL_9_PORT` | 43306 / 43307 | mysql-8 / mysql-9 |
| `RABBITMQ_AMQP_PORT` / `RABBITMQ_MANAGEMENT_PORT` | 45672 / 49672 | rabbitmq-1 |
| `KAILASH_TUNNEL_PORT` | 49100 | chisel server control port |

The `redis-b`/`redis-c` backends and `mysql-meta` do not publish host ports;
they are reachable only inside the stack.

## Quick start

```bash
cd deploy/full
cp .env.example .env
python3 init.py
docker compose --env-file .env --env-file .env.local pull
python3 check.py
python3 up.py
python3 check.py --smoke-slot
```

`init.py` creates `.env.local` with random credentials, `KAILASH_PUBLIC_HOST`,
and a Base64-encoded 32-byte `KAILASH_META_ENCRYPTION_KEY`. It also creates
`data/`, `logs/`, and `configs/users.json`.

Existing secret keys are not overwritten. `KAILASH_TUNNEL_UID` and
`KAILASH_TUNNEL_GID` are calibrated to the current host on every run.

`KAILASH_META_ENCRYPTION_KEY` must be generated once and kept permanently. If
it is changed or lost, existing encrypted data cannot be decrypted.

## Operations

```bash
python3 user.py create alice '<password>'   # sync configs/users.json and restart kailash-tunnel
python3 backup.py state                     # configuration/state files (stop-the-stack backup)
python3 backup.py infra                     # resource data + agent snapshots (stop-the-stack backup)
python3 restore.py infra <archive>          # run check.py afterward to verify the restored stack
python3 update-deps.py                      # inspect all image pins in .env
python3 down.py                             # stop services; keep data
```

Upgrade the seven kailash business-image pins together with the same tag. The
lockstep check rejects moving only one image to a new tag; selecting the
current tag for a member only refreshes its digest.

```bash
python3 update-deps.py --apply \
  app=0.10.1 init=0.10.1 agent=0.10.1 cdp-relay=0.10.1 \
  chrome=0.10.1 chisel=0.10.1 camellia=0.10.1 --yes
```

## Deploying to a server

Copy this stack's contents (`docker-compose.yml`, entry points, `configs/`,
`stack.json`, and the environment examples) into the deployment directory. Copy
`deploy/ops/` to `ops/` in that directory, then provide the server's own `.env`
and `.env.local` files.

Entry points prefer the adjacent `ops/` directory, so no path changes are
required. Keep the generated `.env.local` and `configs/users.json` out of
version control.
