---
tags: [administration]
---

# Meta & Snapshot Stores

Before upgrading or restoring services, check what needs to survive. Kailash
records live in the meta database, snapshot contents in agent files, and managed
resource data in their own stores. Backing up just one is not enough. The sections
below cover locations, consistent backups, recovery, and migration failures.

## What the meta database holds

You can still find and release slots after a restart because their records
aren't held only in memory. The meta database stores slots, snapshot records,
users, instance registrations, category overrides, credential groups, and audit
history. Background jobs use those records to continue expiry reclamation.

## Meta store: SQLite by default, MySQL by configuration

`kailash.meta.store` selects the engine; the schema is managed by Flyway on
startup either way (JPA runs in validate-only mode).

- **`sqlite` (default)** — a single embedded file at `/data/kailash.db` inside
  the container (`KAILASH_META_DB_PATH` overrides the path). The embedded demo
  stack (`deploy/embedded/`) bind-mounts `./data/kailash` to `/data`, so the file
  lands at `./data/kailash/kailash.db` on the host and survives container
  recreation. Zero configuration — the out-of-box choice.
- **`mysql`** — point kailash at a dedicated MySQL instance by setting
  `KAILASH_META_STORE: mysql` plus the three `SPRING_DATASOURCE_URL` /
  `SPRING_DATASOURCE_USERNAME` / `SPRING_DATASOURCE_PASSWORD` keys in the compose
  service environment. The full and standard stacks already do this: their
  `mysql-meta` service is kailash's metadata database, not a slot resource.
  The state database uses a separate instance from slot test data.
  Choose this once several machines acquire concurrently:
  SQLite's single-writer tuning is built for one writer at a time.

## Snapshot payloads: the agent's file store

Snapshot payloads are **not** in the meta database, and no longer on the
control plane at all. They are files — one `<snapshot-ref>.snap` per snapshot
under the **owning agent's** `agent.snapshot.dir` (the agent's own
configuration; the control plane keeps only the metadata row and reconciles
each agent's payload directory against its ref list), with a per-file cap of
`agent.snapshot.max-bytes` (default **512 MB**, enforced where the file is
written — on the agent). The data-plane
categories store payloads this way, so snapshots survive restarts wherever
the agent's directory persists — bind-mount it in your deployment if it must
survive container recreation. All three deployment stacks mount
`./data/agent-snapshots` at the in-container `/data/agent-snapshots`:
`kailash-agent` in full/standard, and the embedded agent host in embedded. Two
category exceptions:
`demo` data and snapshots live in the driver process's memory and are lost when
that agent process restarts (the Kailash process in embedded deployments).
The current `chrome` plugin does not support snapshots.

Template snapshots (`autoDeleteOnRelease: false`) are long-lived objects with no
TTL; timeout reclamation never touches them, and the only reclaim path is an
explicit `DELETE /api/snapshots/{id}` by the owner (or ROOT). Default baseline
snapshots (`autoDeleteOnRelease: true`) instead cascade-delete when their source
slot is released, whether release is explicit or performed by the TTL sweeper.
Lifecycle, template quotas and the seed→snapshot workflow are in
[Seeds & Snapshots](../guides/seeds-and-snapshots.md).

## Backup and restore: full-stop

kailash's own state and the managed resources' data all live under the stack's
`./data` directory (the meta database file and every infra service's data
tree), plus the agent's snapshot directory wherever you mounted it. Every
deployment stack places snapshots at `./data/agent-snapshots` — inside
`./data`, so one copy covers it. The embedded stack's SQLite file is under
`./data/kailash`; full/standard keep metadata in `./data/mysql-meta` instead.
The stacks also provide full-stop backup/restore commands that read their own
directory list from `stack.json` (not from the directory name):

```bash
python3 backup.py state    # configuration, users and kailash state files
python3 backup.py infra    # resource data, metadata database and agent snapshots
python3 restore.py state backups/state/...tar.gz
python3 restore.py infra backups/infra/...tar.gz
python3 check.py --smoke-slot
```

For a manual backup, stop the stack and copy the files, but don't take only
`./data`. Recovery also needs the matching encryption key and configuration.
Include these three parts:

1. `./data` — the meta store, resource data trees and `./data/agent-snapshots`;
2. `.env.local` — the deployment credentials, **including
   `KAILASH_META_ENCRYPTION_KEY`**: meta rows are encrypted with it, and a
   restored meta database without the same key does not decrypt;
3. the rendered tunnel-user file under `configs/` — `init.py` seeds it from
   the `.example` template on first deploy (it is part of the `state` archive
   the stack's own `backup.py` produces).

```bash
docker compose --env-file .env --env-file .env.local down
cp -a data /path/to/backup-$(date +%Y%m%d-%H%M%S)
cp -a .env.local /path/to/backup-$(date +%Y%m%d-%H%M%S)/
cp -a configs /path/to/backup-$(date +%Y%m%d-%H%M%S)/configs
docker compose --env-file .env --env-file .env.local up -d
```

`backup.py state` and `backup.py infra` produce two separate archives. Each
command stops the stack for its own copy, but the two archives are taken at
different moments — they are **not** a mutually consistent point-in-time
snapshot. To get a consistent pair, run them back to back during the same
stopped window (or make your own single copy of everything per the list above
while the stack is down). Plan for downtime; there is no online backup.

Verify after a restore: `curl -fsS http://<your-host>:48080/actuator/health`,
then acquire, use and release a real slot end to end.

## If an upgrade fails, check the migration first { #upgrade-caution-never-hand-edit-the-meta-schema }

At startup, Flyway compares applied migration checksums with
`flyway_schema_history` and refuses startup on a mismatch. A manual `ALTER`
does not update migration history and can cause a later migration or JPA
schema validation to fail. Use supported migrations to repair the schema;
do not treat manual schema edits or deleting the meta database as routine recovery.

The meta database holds users, tokens, tenants, slot ownership, credential
groups, snapshot indexes, and audit records. Agent registration can restore the instance list, not those records.
**Deleting the meta database can also cause snapshot files to be lost**: agents
clean orphan files against the control plane's snapshot-reference list. An
empty database can send an empty list and cause old `.snap` files to be deleted;
the short file-protection period does not guarantee their retention.

For migration or schema failures, stop the affected control-plane and agent
services first. Preserve the meta database, `KAILASH_META_ENCRYPTION_KEY`,
agent snapshot directories, and managed resource data. Restore a consistent
point-in-time backup or apply a supported migration repair. Confirm the data
and key match before starting services, then verify resource access, snapshot
restore, and release.

## What's next

The role and ownership rules are in [Auth & Ownership](../concepts/auth-ownership.md).
