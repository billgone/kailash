---
tags: [administration]
---

# Compose Stack Reference

Once services are running, you'll usually need to check a port, upgrade an
image, back up data, or find out what a container does. This page covers those
operations for `deploy/full/`. For first startup, use
[Deploy Your Own](../getting-started/deploy-your-own.md). Standard and embedded
use the same operations scripts with fewer services.

## Service inventory

One Compose project named `kailash-full`, five groups of services:

| Service | Group | Role |
| --- | --- | --- |
| `kailash` | core | The kailash control plane — REST API + embedded web UI; driver-free (all driver IO is dispatched to agents) |
| `kailash-agent` | data plane | The stack's public data-plane agent — reads the rendered instance inventory (`runtime/agent-runtime.yml`), connects to the control plane over one reverse JSON-RPC WebSocket, registers the instances, executes every driver operation, and hosts an embedded CDP relay (host port 48082) |
| `kailash-cdp-relay` | data plane | Standalone CDP relay on port 48081; enabled by default and healthy-gated before the stack is declared ready — bridges survive control-plane restarts |
| `kailash-init-accounts` | core | One-shot container: seeds the accounts (relay AGENT, public agent AGENT) and exits — lands before relay/agent first login |
| `kailash-init` | core | One-shot container: conditional ops bootstrap, verifies readiness, exits |
| `pg-1` | slot resource | PostgreSQL |
| `es-1` | slot resource | Elasticsearch |
| `redis-1` | slot resource | Redis (category `redis`) |
| `redis-b` | slot resource | Backend Redis for `redis-pinned`; no host port — consumers reach it through `proxy-a` |
| `redis-c` | slot resource | Backend Redis for `redis-ns`; no host port — consumers reach it through `proxy-b` |
| `proxy-a` / `proxy-b` | slot resource | Redis data-plane proxies on host ports 46400 / 46401; their management API on container port 18081 is stack-internal only |
| `minio-1` | slot resource | MinIO |
| `hatchet-1` | slot resource | Hatchet workflow engine |
| `mysql-meta` | internal infra | kailash's own meta database (MySQL) — not a slot resource, no host port |
| `mysql-8` / `mysql-9` | slot resource | MySQL 8.4 / 9.x (multi-version routing) |
| `rabbitmq-1` | slot resource | RabbitMQ (AMQP + management UI) |
| `chrome-1` | slot resource | Headless Chrome — **no host port**, reached over the stack network |
| `demo-1` | (declared) | The demo category's placement anchor — declared in `agent.yml` (no container; demo resources are in-memory) |
| `hatchet-meta-pg` | internal infra | Hatchet's own meta database (the engine's, not kailash's) |
| `kailash-tunnel` | tunnel | chisel server for chrome-slot egress (control port only) |
| `hatchet-log-rotate` | ops | copytruncate sidecar for the Hatchet engine log file |

Conventions worth knowing:

- **Instance name = service name.** The agent's `agent.yml` declares each
  slot resource under its compose service name, so `pg-1` the container is
  `pg-1` the instance.
- **The agent's inventory is a template plus a render step.** `configs/agent.yml`
  is a static template checked into the stack directory; endpoints contain a
  `${KAILASH_PUBLIC_HOST}` placeholder that `up.py` replaces with the deployment
  host from `.env.local`, writing `runtime/agent-runtime.yml` — that rendered
  file is what the agent container mounts. Chrome is the exception: it keeps the
  in-stack service name (`http://chrome-1:9222`) and is not rendered.
- **State databases and slot resources use separate instances.**
  `hatchet-meta-pg` stores Hatchet runtime state and `mysql-meta` stores Kailash
  metadata, rather than slot test data. The agent's
  snapshot payloads live under `./data/agent-snapshots` — a bind mount the
  `kailash-agent` service mounts at the agent's in-container
  `agent.snapshot.dir` (`/data/agent-snapshots`), created and ownership-aligned
  by the launcher before `up`; back it up together with `./data` (losing it
  leaves snapshot metadata in the meta database without payloads — unrecoverable).
- **Use HTTP to check application readiness.** Kailash checks
  `GET /actuator/health`. TCP connectivity alone does not prove readiness;
  docker-proxy may listen before the application is ready.
- **One kailash replica, by design.** kailash is built for a single-instance
  deployment; do not scale the `kailash` service out. The same holds for the
  agent (its WebSocket identity and snapshot store are per-process).
- **The standalone relay is also single-replica and stateful.** Existing
  WebSocket bridges live in its memory. Chrome slot endpoints point at the
  **agent's embedded relay** by default (`KAILASH_AGENT_PUBLIC_BASE_URL`, host
  port 48082 in this stack); the standalone relay on 48081 is the
  bridge-survives-restart deployment option. To point chrome slots at the
  standalone relay instead, set the chrome instance's `public_base_url`
  attribute (per-instance override) or the agent-level base URL.

## Default port map

Defaults come from `.env.example`; edit the runtime `.env` if ports conflict.
All are host-published except where noted:

| Port | Serves |
| --- | --- |
| 48080 | kailash REST API + embedded web UI |
| 48081 | standalone CDP relay (Chrome WebSocket traffic) |
| 48082 | the stack agent's embedded CDP relay (default endpoint base for chrome slots) |
| 49100 | reverse tunnel (chisel) control port |
| 45432 | PostgreSQL |
| 45433 | Hatchet's own meta PostgreSQL |
| 46379 | Redis |
| 46400 / 46401 | redis-pinned / redis-ns data-plane proxies |
| 49200 | Elasticsearch |
| 49000 / 49001 | MinIO API / console |
| 47077 / 48888 | Hatchet gRPC / REST |
| 43306 / 43307 | MySQL 8.4 / 9.x |
| 45672 / 49672 | RabbitMQ AMQP / management UI |

`chrome-1`, `redis-b`, `redis-c` and `mysql-meta` publish **no** host port — they
are reachable only inside the stack network.

## Env key layering

Look in the right env file before changing a setting. Every compose call reads
`--env-file .env --env-file .env.local` in that order, so local secrets override
the shared configuration.

- **`.env`** — created from `.env.example`: all image references, the port map
  above, and non-secret values (database usernames, the Hatchet admin email).
  Changing a port or an image happens here. It is safe to keep in git.
- **`.env.local`** — machine-specific values and every secret, written by
  `python3 init.py` (permission 600, never committed). Existing secret keys are
  never overwritten; `KAILASH_TUNNEL_UID` / `KAILASH_TUNNEL_GID` are the only
  existing keys auto-calibrated to the current host on every init. Compose fails
  fast with `missing <KEY>` at `up` when one is absent:

| Key | Meaning |
| --- | --- |
| `KAILASH_PUBLIC_HOST` | The address consumers dial; rendered into the agent's instance endpoints. It must be reachable from your machine. |
| `KAILASH_ROOT_PASSWORD` | ROOT account seed password (kailash refuses to start when it is missing OR shorter than 12 characters) |
| `KAILASH_META_ENCRYPTION_KEY` | Required Base64-encoded 32-byte key for meta-database encryption. No default; the app and Flyway must receive the same value |
| `KAILASH_CDP_RELAY_AGENT_PASSWORD` | Password of the standalone relay's AGENT account (`kailash-init-accounts` seeds it and the relay logs in with the same credentials) |
| `KAILASH_PUBLIC_AGENT_USERNAME` / `KAILASH_PUBLIC_AGENT_PASSWORD` | The stack agent's AGENT account — `kailash-init-accounts` seeds it and the agent logs in with the same credentials (`agentId` = username) |
| infra admin passwords (`PG_ADMIN_PASSWORD`, `ES_ADMIN_PASSWORD`, `REDIS_ADMIN_PASSWORD`, `MINIO_ROOT_PASSWORD`, `MYSQL_ROOT_PASSWORD`, `RABBITMQ_DEFAULT_PASSWORD`, `HATCHET_ADMIN_PASSWORD`) | Same values the agent resolves into its runtime placeholders, so they must match the service configuration in `docker-compose.yml` |
| ops account passwords (`PG_OPS_PASSWORD`, `ES_OPS_PASSWORD`, `REDIS_OPS_PASSWORD`, `MINIO_OPS_PASSWORD`, `MYSQL_OPS_PASSWORD`) | Passwords of the least-privilege instance accounts the init container provisions |
| `CAMELLIA_ADMIN_API_KEY` / `CAMELLIA_HELPER_PASSWORD` | Camellia proxy management key and pinned-backend helper password |

## Meta encryption key and V027

Real deployments must generate and inject their own key:

```bash
openssl rand -base64 32
```

The decoded value must be exactly 32 bytes. Store it in your deployment secret
manager and inject the same `KAILASH_META_ENCRYPTION_KEY` into the kailash app
container. Kailash uses AES-256-GCM for slot credentials, slot specs, operation
payloads/results and credential-group passwords. Usernames remain readable.
There is no default and no plaintext read fallback: a missing/invalid key,
corrupt ciphertext or unknown version prevents startup or fails the operation.

For an existing deployment, upgrade in this order:

1. Stop all writers and back up the meta database (and agent snapshot payloads).
2. Inject the key into the new app image's environment before starting it.
3. Start the new image; Flyway runs **V027** before the app accepts traffic.
   V027 encrypts legacy plaintext in batches of 500 rows and fails if the key is
   missing, ciphertext cannot be authenticated, or plaintext remains.
4. Verify the app is healthy and exercise acquire/use/release before reopening
   writers.

Changing an environment variable doesn't rotate an existing key: `v1` rows
still need the old key to decrypt. Schedule a maintenance window, keep a
verified backup, decrypt with the old key, re-encrypt with the new one, and
verify recovery.

## Image upgrades

`python3 update-deps.py` inspects every `*_IMAGE` pin in `.env`, resolves each
image reference's registry independently, lists newer tags and verifies the
pinned digest. `--apply NAME=TAG` validates all targets, keeps the kailash
business images in lockstep, queries the target manifest and rewrites `.env`.
It never commits, pushes or deploys. The manual equivalent:

1. **Edit `.env`** — set the new tag on the relevant `*_IMAGE` key (pin a
   digest if you want reproducible pulls).
2. **Pull** — `docker pull <new image>`.
3. **Recreate** — `python3 up.py` (or `docker compose --env-file .env
   --env-file .env.local up -d`).
4. **Verify** — `python3 check.py --smoke-slot`.

Upgrade `KAILASH_INIT_IMAGE`, `KAILASH_APP_IMAGE` and `KAILASH_AGENT_IMAGE` as one
coordinated upgrade — the account seeding and readiness logic ships in the init
image, and the agent's register/instruction channel ships with the control
plane. The internal-test protocol has a hard cut: no old register-notify
compatibility is retained. Start the upgraded control plane before the upgraded
agent. A new agent talking to an old control plane waits until register timeout,
then reconnects and repeats indefinitely with its health endpoint reporting
`DOWN`; a new control plane rejects an agent newer than itself with
`409 AGENT-1006`.
`KAILASH_CDP_RELAY_IMAGE` and `KAILASH_CAMELLIA_IMAGE` share that release
and must be upgraded with them. An upgrade that changes the meta database
schema runs its Flyway migration at startup; read the Flyway caution in
[Meta & Snapshot Stores](meta-and-snapshot-stores.md) before switching images.

## The kailash-agent service (public data-plane agent) { #byoc-agent-profile-byoc }

The stack's `kailash-agent` service is the **default** data-plane executor:
every slot operation the control plane accepts is executed by this process
(or by an agent you run elsewhere). It

- holds the infrastructure admin credentials **locally** (resolved from env
  into the rendered agent config; never sent to the control plane);
- keeps a single **outbound** reverse JSON-RPC WebSocket to the control plane
  (the engine dispatches driver operations over that connection and the agent
  returns results on it — no queue, no polling);
- declares the instance inventory on connect with a full-replacement
  `agent.register` JSON-RPC request, waits for the engine's success response
  (`engineVersion` and `heartbeatIntervalSeconds`), and reports per-instance
  health in `agent.heartbeat` notifies at the engine-provided interval;
- stores snapshot payloads under its own `agent.snapshot.dir`.

In this stack the agent runs beside the resources it manages — that is also
exactly the shape of a LAN or BYOC deployment, except the agent process (and
the credentials, and the snapshots) live on **your** side while pointing at
the same public control plane. See [Instances & Enablement](instances-and-enablement.md)
for writing an `agent.yml` for external resources, and
[API Reference](../api-reference.md#data-plane-internal-endpoints) for the
channel's wire surface. For the embedded single-JVM form, see
[Deploy Your Own](../getting-started/deploy-your-own.md).

## What's next

How instances get declared (and how to add ones outside the stack), plus the
category on/off switch: [Instances & Enablement](instances-and-enablement.md).
