# deploy/ — kailash deployment stacks

This directory is the deployment entry point for kailash. It is deliberately
separate from `e2e/stack/`, which is only an automated-test stack.

| Directory | Purpose | Scope |
| --- | --- | --- |
| `full/` | Complete reference stack (11 resource categories) | kailash control plane + public agent + relay + tunnel + 11 infrastructure categories (one instance for each Redis category) |
| `standard/` | Smaller reference stack | PostgreSQL, Elasticsearch, redis-pinned, MinIO, MySQL 8, RabbitMQ, Chrome |
| `embedded/` | Embedded-mode demo stack | kailash (embedded agent) + PostgreSQL + init; no standalone agent, relay, or tunnel |
| `ops/` | Shared operations implementation | Pure Python standard library; does not import wxinfra or require the repository virtualenv |

`e2e/stack/` is only for automated tests. It is not a reference stack and must
not be used to deploy a real environment.

## Layout and entry points

Each stack contains only its Compose file, environment examples, agent
inventory, `stack.json`, and thin entry points:

```text
deploy/
├── ops/            # shared implementation: config/compose/process/api/registry/backup/cli
├── full/           # docker-compose.yml + .env.example + .env.local.example + stack.json
│   ├── ops.py      # python3 ops.py <command> [args...]
│   ├── up.py / down.py / init.py / check.py / user.py
│   ├── backup.py / restore.py / update-deps.py
│   └── configs/    # agent.yml, redis-init.sh, ops-accounts/*, users.json.example, ...
├── standard/
└── embedded/
```

Entry points look for the shared implementation in this order:

1. `ops/` inside the current stack directory (after copying a stack into a
   deployment repository).
2. `ops/` in the parent directory (the source-repository layout).

Both running directly from this repository and copying `deploy/full/*` plus
`deploy/ops/` into a deployment repository root therefore work without path
changes.

## Common workflow

```bash
cd deploy/<stack>
cp .env.example .env      # first run only; default images and ports
python3 init.py           # generate .env.local (random credentials + host address); create data/ and logs/
docker compose --env-file .env --env-file .env.local pull   # pull images before preflight
python3 check.py          # preflight: configuration, images, ports
python3 up.py             # compose up -d + wait for kailash-init to exit
python3 check.py --smoke-slot   # health + instance counts + real slot acquire/use/release
python3 down.py           # stop services; keep ./data
```

**Embedded exception:** `kailash-init-local:dev` is built locally, and `up.py`
builds the combined image. Neither image exists in a registry, so running the
`pull`/`check` steps above first will fail the image-presence check.

Build `kailash-init-local:dev` from the repository root using the commands in
[`deploy/embedded/README.md`](embedded/README.md#build-the-init-image-locally),
then run:

```bash
python3 init.py
python3 up.py              # builds the combined image and pulls its base images
python3 check.py --smoke-slot
```

`up.py` performs the following steps:

1. Validate the Chrome proxy-port allowlist for `full` and `standard`.
2. Render `${KAILASH_PUBLIC_HOST}` from `configs/agent.yml` into
   `runtime/agent-runtime.yml` (not required for `embedded`).
3. Fix data-directory ownership.
4. Run `docker compose up -d`.
5. Locate `kailash-init` with `docker compose ps -qa kailash-init` and check its
   exit code with `docker wait`; fixed container names are not required.

## Environment files

- `.env`: team defaults (image references, ports, non-secret identifiers). It is
  safe to commit.
- `.env.local`: machine-specific values and all secrets. `init.py` creates it
  with mode `600`; it is not committed.
- Load order is `.env` followed by `.env.local`. Explicitly exported shell
  variables take precedence, matching Docker Compose behavior.

## Operations

```bash
python3 user.py create <user> <password>   # kailash user; full/standard also sync chisel and restart the tunnel
python3 user.py list
python3 backup.py state                    # configuration/state files (stop-the-stack backup)
python3 backup.py infra                    # resource data + agent snapshots (stop-the-stack backup)
python3 restore.py infra backups/infra/...tar.gz
python3 update-deps.py                     # inspect image pins (resolve each registry from its image reference)
```

The seven kailash business-image pins must be upgraded together with the same
tag. The lockstep check rejects moving only one image to a new tag; selecting
the current tag for a member only refreshes its digest.

```bash
python3 update-deps.py --apply \
  app=0.10.1 init=0.10.1 agent=0.10.1 cdp-relay=0.10.1 \
  chrome=0.10.1 chisel=0.10.1 camellia=0.10.1
```

`update-deps.py` reads the pin list from each stack's `stack.json`. Registry
host, repository, and authentication are derived from the image references in
`.env`:

- Internal/self-hosted registries use `REGISTRY_USERNAME` and
  `REGISTRY_PASSWORD`. Internal hosts bypass proxies by default; use
  `REGISTRY_NO_PROXY_HOSTS` when an explicit list is required.
- Public registries (GHCR, Docker Hub, Elastic) use the Bearer anonymous or
  token flow.

## Public artifacts

The internal `.env.example` files use internal registries. The OSS export
(`export-github.py`) rewrites all three stack environment files to GHCR and
official public images and removes internal-stream filters such as `-tangka`.
Public references remain tag-only until `update-deps.py --apply` records the
target registry's real digest. Internal digests are never copied to a public
registry.
