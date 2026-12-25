# Quickstart

Start with one Redis slot: acquire it, connect, then release it. The steps
below use Docker Compose to start the full reference stack in `deploy/full/`.
You'll also need `curl` and `redis-cli` to try the resource yourself.

## Prerequisites

- Docker with Docker Compose v2
- `curl`, `jq`, and `redis-cli`
  (`apt install curl jq redis-tools` / `brew install curl jq redis`)

## 1. Get the stack

```bash
git clone https://github.com/billgone/kailash.git
cd kailash/deploy/full
```

`deploy/full/` ships the complete stack as one Compose project: the kailash
control plane, a public data-plane agent that owns the driver work for every
resource category (PostgreSQL, Elasticsearch, Redis, Redis Pinned, Redis
Namespace, MinIO, Hatchet, MySQL 8.4 + 9.x, RabbitMQ, headless Chrome, Demo),
the standalone CDP (Chrome DevTools Protocol) relay, the reverse tunnel server
for chrome slots, a one-shot `kailash-init-accounts` container that creates the
local accounts, and a one-shot `kailash-init` container that handles ops
bootstrap and gates readiness (the agent registers the instances).

## 2. Configure

```bash
cp .env.example .env
python3 init.py
docker compose --env-file .env --env-file .env.local pull
```

Follow the prompts in `init.py` to fill missing settings. It writes generated
credentials, your machine address, and the required `KAILASH_META_ENCRYPTION_KEY`
to `.env.local` without replacing existing secrets. Only `KAILASH_TUNNEL_UID/GID`
are updated to match the current host each time. If a port is already in use,
change `.env`; that file also holds image references and non-secret identifiers.

## 3. Start the stack

```bash
python3 check.py          # preflight: required keys, local images, free ports
python3 up.py             # render agent inventory, fix ownership, compose up, wait for init
python3 check.py --smoke-slot
```

`up.py` fails fast when `kailash-init` exits non-zero. `kailash-init-accounts`
creates the local accounts (relay AGENT and public agent AGENT; the ROOT
password comes from `.env.local`), and `kailash-init` runs the conditional ops
bootstrap and verifies readiness — every category's instance count reaching what
the agent declared, plus the standalone relay. `check.py --smoke-slot`
additionally acquires, uses and releases a real slot.

## 4. Acquire your first slot (Redis)

Every `/api/*` call is authenticated — anonymous requests get 401. Log in as
`root` with the password from `.env.local`, then use the returned Bearer token.
The token is valid for 12 hours; after it expires, log in again and use the new
token. Replace `<password>` before running the commands:

```bash
TOKEN=$(curl -sS -X POST http://<your-host>:48080/api/auth/login \
  -H 'Content-Type: application/json' \
  -d '{"username":"root","password":"<password>"}' | jq -r .token)

curl -sS -H "Authorization: Bearer $TOKEN" -X POST http://<your-host>:48080/api/slots \
  -H 'Content-Type: application/json' \
  -d '{"spec":{"category":"redis","callerApp":"quickstart","callerRun":"first-try","timeoutSeconds":300}}'
```

Response `200` (values abbreviated):

```json
{
  "slotId": "slot-V1StGXR8-Z5jdHi6B-myT",
  "category": "redis",
  "resourceName": "3",
  "connection": {
    "category": "redis", "scheme": "redis",
    "host": "<your-host>", "port": 46379, "db": 3
  },
  "urls": {
    "redis": "redis://<your-host>:46379/3",
    "redisAuth": "redis://slot-slot-V1StGXR8-Z5jdHi6B-myT:<password>@<your-host>:46379/3"
  },
  "credentials": { "username": "slot-slot-V1StGXR8-Z5jdHi6B-myT", "password": "..." },
  "status": "ALLOCATED",
  "expiresAt": "2027-01-01T12:05:00Z"
}
```

- `connection` carries the Redis host/port and the slot's database index;
  `urls.redis` is the ready-made connection string and `credentials` holds the
  per-slot ACL (Access Control List) user.
- `expiresAt` is the hard deadline: acquire time plus `timeoutSeconds`. When it
  passes, the slot is reclaimed automatically.
- `timeoutSeconds` is **required** — omitting it is a 400. The cap is the
  server-side `kailash.slot.max-timeout` (default 1h).

## 5. Use it

`redis-cli` takes the `urls.redisAuth` connection string (credentials included)
from the acquire response:

```bash
redis-cli -u redis://slot-slot-V1StGXR8-Z5jdHi6B-myT:<password>@<your-host>:46379/3 ping
# PONG
```

## 6. Release it

```bash
curl -sS -H "Authorization: Bearer $TOKEN" -X DELETE \
  'http://<your-host>:48080/api/slots/slot-V1StGXR8-Z5jdHi6B-myT'
```

Release cleans up the underlying resource and frees the slot. Put it in your
test's cleanup step so the resource needn't wait for expiry. If the process
crashes before cleanup, a background task reclaims it after it expires. TTL is
a duration, not the expiry timestamp.

## What's next

- [Deploy Your Own](deploy-your-own.md) — the deployment reference for the
  full, standard and embedded stacks: first deploy steps, port maps, operations.
- [Your First Slot](first-slot.md) — the complete slot lifecycle with
  PostgreSQL: seed data, snapshots, and acquiring a new slot from a snapshot.
- [Auth & Ownership](../concepts/auth-ownership.md) — how users, roles and
  slot ownership work.
