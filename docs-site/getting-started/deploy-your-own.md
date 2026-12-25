# Deploy Your Own

To set up shared services for your team, start with the resource types you need.
There are three ready-made Compose stacks under `deploy/`, so you don't have to
assemble the configuration yourself:

| Stack | Services | Host ports | Use it when |
| --- | --- | --- | --- |
| `deploy/full/` | All 11 categories, the standalone CDP relay, the reverse tunnel server and a public data-plane agent | `4xxxx` | You want the complete reference deployment |
| `deploy/standard/` | PostgreSQL, Elasticsearch, redis-pinned, MinIO, MySQL 8, RabbitMQ, Chrome | `12xxx` | You need the common categories without Hatchet/plain Redis/redis-ns/MySQL 9/demo |
| `deploy/embedded/` | kailash with the embedded agent + PostgreSQL only | `14xxx` | You want the single-JVM demo/embedded form |

## The full reference stack

```bash
git clone https://github.com/billgone/kailash.git
cd kailash/deploy/full
cp .env.example .env
python3 init.py
docker compose --env-file .env --env-file .env.local pull
python3 check.py
python3 up.py
python3 check.py --smoke-slot
```

- `init.py` creates `.env.local` (random credentials + your machine address +
  `KAILASH_META_ENCRYPTION_KEY`), pre-creates `data/` and `logs/`, and seeds the
  tunnel-user file. Existing secret keys are never overwritten; missing keys are
  generated interactively (`--non-interactive` turns a missing manual value into
  an error instead of a prompt). `KAILASH_TUNNEL_UID` / `KAILASH_TUNNEL_GID` are
  auto-calibrated to the current host on every init.
- `check.py` runs the preflight (required keys, local images, free ports). With
  the stack running it verifies health, enabled categories and instance counts;
  `--smoke-slot` additionally acquires, uses and releases a real slot.
- `up.py` renders `configs/agent.yml` into the agent runtime file, fixes data
  directory ownership, starts compose, then waits for `kailash-init` to exit 0.
  `down.py` stops the stack and keeps `./data`.

`configs/agent.yml` declares the 12 instances (11 categories; MySQL has two
versions and Redis has one instance per Redis category). Ops-side credentials
are provisioned by the one-shot init container before the agent connects.

## Standard stack

`deploy/standard/` keeps PostgreSQL, Elasticsearch, redis-pinned, MinIO, MySQL 8,
RabbitMQ and Chrome — the agent declares 7 instances. It excludes Hatchet, plain Redis, redis-ns, MySQL 9 and Demo. Ports are in the `12xxx` segment and
the control-plane metadata database is the dedicated `mysql-meta` service (not a
slot resource). Standard keeps the independent agent, the standalone relay, both
one-shot init containers and `mysql-meta`; redis-pinned runs as `redis-b` +
`proxy-a`. The workflow is identical:

```bash
cd kailash/deploy/standard
cp .env.example .env
python3 init.py
docker compose --env-file .env --env-file .env.local pull
python3 check.py && python3 up.py
python3 check.py --smoke-slot
```

## Embedded demo stack

`deploy/embedded/` runs the agent inside the kailash JVM
(`KAILASH_AGENT_EMBEDDED=true`) with one PostgreSQL instance and SQLite as the
metadata store. It has no standalone agent, no CDP relay, no tunnel and no public agent
account. The
embedded agent belongs to the system PROVIDER pool with the fixed identity
`agent-embedded`; its `configs/agent.yml` must not declare `site`, and the
`default` tenant reaches its instances through provider fallback.

The combined image is built locally from the app image plus the PostgreSQL
driver extracted from the agent image (the app image already ships the PG SDK); `up.py` runs `docker compose build`
first. The init containers use the explicit `--no-relay` mode, and the init
image must be built locally until that mode ships in a published image:

```bash
cd kailash
mkdir -p kailash-init/target/docker && cp LICENSE kailash-init/target/docker/LICENSE
docker build -t kailash-init-local:dev kailash-init

cd deploy/embedded
cp .env.example .env
python3 init.py
python3 up.py              # 先本地构建 init/组合镜像并拉取基础镜像；不要先跑要求镜像齐全的 check
python3 check.py --smoke-slot   # PostgreSQL slot; instance agent must be agent-embedded
```

SQLite (`./data/kailash/kailash.db`) and agent snapshots
(`./data/agent-snapshots`) are bind-mounted and included in backups.

## Getting a slot

Every `/api/*` call is authenticated. Use the ROOT password you set in
`.env.local`, or create a normal user:

```bash
python3 user.py create alice '<password>'
```

The curl commands below require `curl` and `jq`. Replace `<password>` with the
password you just set, then log in as `alice` to obtain a Bearer token. The token
is valid for 12 hours; after it expires, log in again and use the new token.

Choose the row for your stack, then put its port and category in the request.
These are also the combinations used by `check.py --smoke-slot`, from
`default_smoke_category` in `stack.json` and `KAILASH_API_PORT` in `.env.example`:

| Stack | API base | Category to ask for |
| --- | --- | --- |
| `deploy/full/` | `http://<your-host>:48080` | `redis` |
| `deploy/standard/` | `http://<your-host>:12080` | `redis-pinned` |
| `deploy/embedded/` | `http://<your-host>:14080` | `postgresql` |

```bash
TOKEN=$(curl -sS -X POST http://<your-host>:<API_PORT>/api/auth/login \
  -H 'Content-Type: application/json' \
  -d '{"username":"alice","password":"<password>"}' | jq -r .token)

curl -sS -H "Authorization: Bearer $TOKEN" -X POST http://<your-host>:<API_PORT>/api/slots \
  -H 'Content-Type: application/json' \
  -d '{"spec":{"category":"<category-from-table>","callerApp":"quickstart","callerRun":"first-try","timeoutSeconds":300}}'
```

Use the returned URL and slot credentials to connect. Release when the test
finishes rather than waiting for TTL expiry; release cleans up the resource.
Try [Your First Slot](first-slot.md) next for seeds and snapshots. Each stack's
`.env.example` lists its default resource ports.

## Ports

Full uses the `4xxxx` segment (`48080` API, `48081` relay, `48082` agent
relay, `49100` tunnel, resource ports in `deploy/full/.env.example`). Standard
uses `12xxx` (`12080` API, `12100` tunnel, resources in
`deploy/standard/.env.example`). Embedded uses `14xxx` (`14080` API, `14432`
PostgreSQL). Each stack's `.env.example` is the single source of truth for its
full port map.

## Operations

Use the same commands on any of the three stacks to manage users, back up,
restore, or stop services:

```bash
python3 user.py create|delete|passwd|list ...
python3 backup.py state|infra
python3 restore.py state|infra <archive>
python3 update-deps.py                 # inspect image pins per registry
python3 down.py
```

`update-deps.py --apply` takes the pin keys you want to upgrade, and the set of
keys differs per stack (see each `stack.json` `image_pins`):

- **full / standard** — the seven kailash business images move in lockstep and
  must carry the same tag: `app=0.10.1 init=0.10.1 agent=0.10.1
  cdp-relay=0.10.1 chrome=0.10.1 chisel=0.10.1 camellia=0.10.1`. Applying only
  part of the group is rejected.
- **embedded** — only `app=… init=… agent=…` follow the lockstep group (the
  combined image is rebuilt from them by `up.py`). Note the init pin here is
  the locally built `kailash-init-local:dev`, so registry inspection skips it
  and `--apply init=…` has nothing to rewrite — rebuild the init image locally
  instead. The `postgres` pin is a third-party image whose candidate tags are
  filtered to the pinned build suffix and major version (18), upgraded
  independently of the kailash group.

`update-deps.py` reads image references from `.env`, resolves each registry host
independently (self-hosted registry, GHCR, Docker Hub, Elastic) and rewrites
only `.env`; it never commits or deploys. `backup.py`/`restore.py` are full-stop
operations: state covers configuration/SQLite, infra covers resource data and
agent snapshots.

## Deploying to a server

- Copy the stack contents to your deployment directory: `docker-compose.yml`,
  the entry scripts, `configs/`, `stack.json`, **plus `.env.example` and
  `.env.local.example`** — `init.py` creates `.env` by copying `.env.example`
  (it fails fast without the template) and seeds `.env.local` keys from
  `.env.local.example` when present. Then copy `deploy/ops/` to `ops/`
  beside them. Entry points prefer the local `ops/` directory, so no paths
  need editing.
- **Embedded stack only**: also copy the stack's `Dockerfile` (the combined
  engine image is built on the server by `up.py` via `docker compose build`),
  and build the init image in the source repository **before** transferring —
  the stack pins `KAILASH_INIT_IMAGE=kailash-init-local:dev` with
  `pull_policy: never`:
  `mkdir -p kailash-init/target/docker && cp LICENSE kailash-init/target/docker/LICENSE && docker build -t kailash-init-local:dev kailash-init`.
  full/standard pull every image from the registry and need neither.
- Provide strong credentials through `.env.local` (or your secret manager).
  Never reuse the example placeholder values.
- `KAILASH_META_ENCRYPTION_KEY` must be a Base64-encoded 32-byte key. Generate
  it once and keep it: existing rows encrypted with it cannot be decrypted with
  a new key.
- Chrome slot traffic egresses through per-context SOCKS ports; the allowlist in
  `configs/agent.yml` is fail-closed and `up.py` refuses to start when it is
  empty or invalid.
- The full stack's tunnel server is for consumers running a chisel client.
  All of it is documented in [Compose Stack Reference](../administration/compose-stack.md).
