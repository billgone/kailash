# kailash embedded demo stack

The embedded stack demonstrates **embedded agent mode** with the smallest
possible service set: the kailash engine and agent kernel run in the same JVM,
so instructions are direct method calls with no WebSocket connection. It
includes one PostgreSQL instance, uses the Compose project name
`kailash-embedded`, and publishes host ports in the `14xxx` range.

## Services

- `kailash`: engine + embedded agent (`KAILASH_AGENT_EMBEDDED=true`,
  `KAILASH_AGENT_EMBEDDED_CONFIG=/agent/agent.yml`). The metadata database uses
  the default SQLite store (`/data/kailash.db`, backed by
  `./data/kailash/kailash.db`).
- `pg-1`: the only resource instance. Its host port is bound to `127.0.0.1` for
  local troubleshooting; consumers connect through PgBouncer.
- `pgbouncer-1`: the only consumer entry point, published on `PGBOUNCER_PORT`.
- `kailash-init-pgbouncer`: one-shot `--pgbouncer-auth-only` container that creates
  the PgBouncer roles/function after `pg-1` is healthy and before PgBouncer's
  authenticated healthcheck.
- `kailash-init-ops`: one-shot `--ops-only --skip-pgbouncer-auth` container that
  creates `kailash_ops` before the app starts.
- `kailash-init-accounts` / `kailash-init`: account creation and readiness
  checks. Both use `--no-relay` because this stack has no standalone cdp-relay
  and must not fake a relay health gate. The readiness container also uses
  `--skip-ops` so it does not repeat `kailash-init-ops`.

`PG_OPS_PASSWORD`, `PGBOUNCER_AUTH_PASSWORD`, and `PGBOUNCER_ADMIN_PASSWORD`
must be non-empty and match `[A-Za-z0-9._-]+`.

There is **no** standalone `kailash-agent`, CDP relay, tunnel server/client, or
public agent account. The embedded agent belongs to the system `PROVIDER` pool
(`agent_id=agent-embedded`), and the `tenant-default` tenant reaches its
instances through provider fallback. `configs/agent.yml` **must not declare
`site`**; doing so causes startup to fail with HTTP 400.

## Combined image (app + PostgreSQL driver)

The engine image starts without drivers in the agent-only topology. The
embedded host needs the PostgreSQL driver bean to execute the instances declared
in `agent.yml`. The [`Dockerfile`](Dockerfile) extracts
`BOOT-INF/lib/kailash-plugin-pg-driver-*.jar` and `postgresql-*.jar` from
`${KAILASH_AGENT_IMAGE}` and copies them into `${KAILASH_APP_IMAGE}`'s
`/plugins/` directory. The app image already contains the PostgreSQL SDK, so the
SDK jar is not copied again.

Both base images must use the same revision. `up.py` runs
`docker compose build kailash` before starting the stack.

## Build the init image locally

`--no-relay` is an init mode introduced for this stack and is not yet included
in the published init image. Before the first deployment, run the following
from the repository root:

```bash
mkdir -p kailash-init/target/docker
cp LICENSE kailash-init/target/docker/LICENSE
docker build -t kailash-init-local:dev kailash-init
```

`KAILASH_INIT_IMAGE` in `.env.example` points to `kailash-init-local:dev`.

## Ports and persistence (14xxx)

| Key | Port | Service |
| --- | --- | --- |
| `KAILASH_API_PORT` | 14080 | kailash API |
| `PG_PORT` | 14432 | pg-1 (loopback only) |
| `PGBOUNCER_PORT` | 14532 | pgbouncer-1 (consumer entry) |

- SQLite: `./data/kailash` (mounted at `/data`).
- Agent snapshots: `agent.snapshot.dir=/data/agent-snapshots`, backed by
  `./data/agent-snapshots`.
- Both are included in backups: `backup.py state` covers SQLite, while
  `backup.py infra` covers PostgreSQL data and agent snapshots.

## Quick start

```bash
cd deploy/embedded
cp .env.example .env
python3 init.py
python3 up.py              # build the combined image and pull its base images
python3 check.py --smoke-slot   # acquires PostgreSQL by default; the instance must belong to agent-embedded
```

## Operations and limitations

```bash
python3 user.py create alice '<password>'   # kailash API user only; no tunnel sync
python3 backup.py state                     # configuration/state files (stop-the-stack backup; includes SQLite metadata)
python3 backup.py infra                     # resource data + agent snapshots (stop-the-stack backup)
python3 restore.py infra <archive>
python3 update-deps.py
python3 down.py
```

Limitations: PostgreSQL is the only resource category. This stack is intended
for single-machine demos, not multi-tenant production deployments. Use
[`deploy/full/`](../full/README.md) or [`deploy/standard/`](../standard/README.md)
when more categories or a standalone agent are required.
