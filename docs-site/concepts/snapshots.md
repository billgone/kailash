# Snapshots

Repeating initialization can take more work than the test itself. A snapshot
saves prepared data so you can reset the original slot or acquire another one.
Choose its lifetime first: by default it is deleted with the source slot; set
`autoDeleteOnRelease: false` to keep it for later runs. Try steps 4–6 of
[Your First Slot](../getting-started/first-slot.md) for the calls.

## Baseline and template snapshots

`POST /api/slots/{slotId}/snapshot` captures the slot's data — for PostgreSQL,
the table definitions and row data of the slot's schema — into a payload file
stored by the **agent that owns the slot's instance** (one file per snapshot
under the agent's `agent.snapshot.dir`; the engine keeps only the metadata
row). Snapshot ownership follows the instance: every snapshot records its
owning `agentId`, and the payload never leaves that agent's host.

The request's **`autoDeleteOnRelease` (default `true`)** determines snapshot
lifetime. Default snapshots are deleted when the source slot is released,
whether explicitly or by the expiry sweeper. Background reclamation still
cleans these baselines after a test process stops. With
**`autoDeleteOnRelease: false`**, a snapshot can serve as a template and is not
deleted by source-slot release. Restart persistence requirements are described
in [storage](../administration/meta-and-snapshot-stores.md).

To use one as a template, add `snapshotId` to a normal acquire:

```json
{"spec": {"category": "postgresql", "schemaSuffix": "replay",
          "callerApp": "my-suite", "callerRun": "run-002", "timeoutSeconds": 900},
 "snapshotId": "snap-k7Fj3KcYx0mQ9pL2wN8aB"}
```

On success you get a new slotId, resource name, and credentials, already at
`PROVISIONED`. The driver creates an empty resource and restores the snapshot
into it; a failed restore cleans up the resource created by this call.

Before acquiring from a snapshot, check that you own it (or are ROOT), it has
finished, and its category matches your request. Unknown or foreign snapshots
return `404 SLOT-1018`; unfinished ones return `409 SLOT_TRANSITIONAL` to retry
later; a category mismatch returns `400`. All checks precede resource creation.
Chrome and Hatchet do not support template distribution and return `501 SLOT-1020`.

## Snapshot + seed: fixed order

You can pass both `snapshotId` and a `seed` in the same acquire request.
The order is fixed: **restore the snapshot, then execute the seed**.
`acquireWithSnapshot` calls provision after acquiring the shell and restoring the
snapshot; the engine does not repeat that call. The seed
can perform the initialization operations supported by its category; it is
not limited to appending data. The slot is returned as `PROVISIONED` only
after both steps succeed.

## Lifecycle: release-scoped by default, explicit opt-in for templates

The two kinds of snapshot have opposite lifecycles:

- **Baseline (`autoDeleteOnRelease: true`, the default)** — deleted with its
  source slot on explicit release or expiry reclamation. Background reclamation
  still handles it after a test process is killed; TTL expiry does not mean
  cleanup has already completed. Create a template explicitly to retain the
  snapshot after source-slot release.
- **Template (`autoDeleteOnRelease: false`)** — deliberately decoupled from
  slot housekeeping: `release` does **not** cascade, the snapshot itself has
  **no TTL**, and the only reclaim path is an explicit
  `DELETE /api/snapshots/{snapshotId}` by the owner (or ROOT).

Templates don't expire automatically, so watch their quotas. Defaults are
**20** per owner (`kailash.snapshot.max-per-owner`), no per-owner byte limit
(`kailash.snapshot.max-bytes-per-owner`), and **20 GB** globally
(`kailash.snapshot.max-total-bytes`). These defaults still apply if you leave
the settings unconfigured.

Exceeding a quota returns `400 SLOT-1019` for the new snapshot without evicting
existing ones. Delete unused templates first; raise the relevant limit explicitly
if you need more capacity.

## Visibility: strictly private

Every snapshot records its owner (the slot's owner at creation time). Only the
owner — or ROOT — can see it, restore it, acquire from it, or delete it; a
snapshot whose owner row is gone is ROOT-only. Existence itself is private:
an unknown id and someone else's snapshot both get the identical `404
SLOT-1018` — there is no way to tell "exists but not yours" from "does not
exist" (anti-enumeration).

## The payload carries full structure

A snapshot is restorable onto a fresh, empty resource, so it must carry
structure, not just rows. Each driver captures it with the database's own
native dump tooling, so what you snapshotted is what a new slot gets —
constraints, indexes, views, types, defaults and all:

- **PostgreSQL** runs `pg_dump --schema-only` on the slot's schema, so identity
  columns, primary/foreign/unique/check constraints, indexes, views, custom
  types (enum/domain/composite), generated columns and comments all round-trip;
  the data itself is streamed via COPY. Schemas containing partitioned tables
  snapshot fine — the partition parents are excluded from the table list.
  Template distribution rewrites the source schema name to the new slot's, so
  references never point back at the template.
- **MySQL** runs `mysqldump --single-transaction --no-tablespaces
  --skip-masking-policies` (schema + routines + triggers + events) with an
  online consistent read, so a least-privilege ops account can capture the
  dump; it rewrites the source database name everywhere it appears — including
  inside foreign-key REFERENCES clauses and view/routine bodies.
- **MinIO** snapshots object content, contentType, user metadata
  (`x-amz-meta-*`) and object tags (current object versions only; bucket
  configuration stays on the acquire/spec side).
- **RabbitMQ** snapshots topology (exchanges/queues/bindings with their
  arguments), not messages.
- **Redis** snapshots every key with its serialized value and remaining TTL.
- **Elasticsearch** snapshots documents plus index structure (aliases are
  consumer-owned and are not recreated).

Distribution (acquire-with-snapshot) is supported for every category except
Chrome and Hatchet, which answer `501 SLOT-1020`. Snapshots taken by older
versions (payload without schema DDL) still restore into a slot
that already has the tables; they cannot be used as templates.

PostgreSQL snapshots support schemas with **bidirectional foreign-key
cycles** — table A referencing B while B references A back. This is a legal,
common shape (ORM frameworks such as Django and Rails generate it), not a
data problem. At export time, the tables of each cycle are captured together
as one batch (the order inside a batch does not matter), while the batches
themselves still follow the parents-before-children order of the foreign-key
dependencies. At restore time, a cycle batch whose foreign keys are all
deferrable is loaded with constraint checking deferred until the batch
completes; a batch containing non-deferrable foreign keys has its cycle
constraints dropped before loading and re-created from the definitions
stored in the snapshot once the rows are in. Schemas without cycles behave
exactly as before.

## Ownership and fidelity of restored objects { #ownership-and-fidelity-of-restored-objects }

A restore — same-slot rollback or cross-slot distribution alike — runs its
statements as the **target slot's own account**, never as the instance admin:

- **PostgreSQL**: every restored object (tables, sequences, indexes,
  functions, …) is owned by the target slot's role. Consumers can `ALTER
  TABLE`, `DROP INDEX`, replace or drop functions and so on, exactly as in a
  slot they populated themselves. The pre-fix behavior — objects owned by the
  admin account, including `SECURITY DEFINER` functions that gave the admin's
  privileges to whoever could execute them — is gone.
- **MySQL**: the structural statements of a cross-slot restore are executed by
  the target slot's account with `DEFINER` clauses stripped, so restored
  views, stored routines, triggers and events carry the target account as
  their definer. Previously the definer stayed the *source* slot's account,
  and once that source was released these objects all failed with error 1449
  (definer does not exist).
- **Elasticsearch**: restore (rollback and distribution alike) recreates the
  index with the snapshot's own mappings and settings. Previously the
  create-index call always failed — the snapshot carries ES-internal settings
  the cluster rejects — and the failure was ignored, leaving the index on
  dynamic mapping and default settings (keyword fields silently became
  `text`, aggregations returned 400, replica counts were lost). A failing
  index creation now fails the restore with an explicit error.

Boundaries that remain by design:

- **PostgreSQL exports with `--no-privileges`.** Grants to other roles or
  PUBLIC, and default privileges, are not part of the payload — a slot
  distributed from a snapshot starts without them, so re-grant whatever your
  consumers need.
- **MySQL same-slot rollback still fires template-created triggers** while the
  rows are reloaded (the temporary trigger disable during data load is a
  PostgreSQL restore behavior).
- **Elasticsearch aliases are not restored** — aliases belong to the consumer,
  as before.

## restore vs acquire-with-snapshot: which one do I want?

To reset **the original slot**, use `POST /api/snapshots/{id}/restore`. It
restores the snapshot's own source slot and accepts no other target. To get
**a new slot**, pass `snapshotId` to acquire instead. That creates the resource
with the usual capacity, placement, and ownership checks.

Snapshots record the source instance name and owning agent. When a source
instance name is present, acquire with `snapshotId` must use that original
instance and satisfy the agent-ownership constraint; another compatible
instance on the same agent is not a substitute. An unregistered source returns
`404 SLOT-1014` (`INSTANCE_NOT_FOUND`); an unhealthy source returns
`400 SLOT-1012` (`INSTANCE_UNREACHABLE`). If agent-ownership filtering leaves
no candidate, acquire returns `409 SLOT-1021`. Restore likewise requires the
slot and snapshot to share an agent, otherwise it returns `400`.

The owning agent reads the payload locally. The engine sends the valid snapshot
ref list to agents for reconciliation; files absent from the list are cleaned
as orphans. Backups and restores must therefore preserve both the metadata
snapshot index and the agent files.

A common mistake: calling restore expecting it to fill a *new* slot. If your
slot is not the snapshot's source slot, restore is not your tool — acquire
with the `snapshotId` instead. (Drivers that need the distinction in their own
APIs: `SlotDriver.restore` targets whatever slot the engine passes it — the
source slot on the restore endpoint, the fresh slot on
acquire-with-snapshot.)

### PostgreSQL: restoring the source slot resets data { #restore-is-data-level-not-a-clean-reset }

Whether a source-slot restore preserves or rebuilds structures depends on the
category: Elasticsearch deletes and recreates its index, while Redis flushes
the db and restores keys. The following describes only PostgreSQL's same-schema
restore.

The PostgreSQL driver truncates each snapshotted table, preserves its structure,
reloads rows through COPY, and resets sequences. It does not replay CREATE/DROP
TABLE DDL. (One narrow
exception: a foreign-key cycle batch containing non-deferrable constraints has
those constraints dropped and re-added around the row load.) Two details of
the reload: materialized views are refreshed after the data load (`pg_dump`
exports them unpopulated, `WITH NO DATA`; previously a restored materialized
view stayed empty and querying it failed with "has not been populated"), and
user triggers are temporarily disabled while rows load and re-enabled after —
previously they fired once more on the reloaded rows, adding extra rows to
audit-style tables. Two consequences follow:

- **Objects created after the snapshot stay.** A table, view or anything else
  you added to the schema after taking the snapshot is not in the snapshot's
  payload, so restore neither drops it nor touches it.
- **Table-structure changes can make restore fail.** Changes to column names,
  counts, or types can leave the snapshot's column list incompatible with the
  current table. Restore returns `500 SLOT-1007` rather than inferring a
  structure conversion. To recreate the resource, release and acquire again,
  optionally from a template snapshot.

## Restore timeout budget

Restore is dispatched as **two ordered instructions to the agent, split by
credential channel**: an admin step (resource parameters, instance admin
credentials) followed by a slot step (the slot's own credentials). Each
instruction gets its own wait budget — the per-operation default is **1800
seconds** (`kailash.agent.operation-timeouts.restore` overrides it) — the
nominal wait budgets of the two instructions total 3600 seconds (not a strict
wall-clock bound: each step's wait adds a 1-second result-fetch margin and
journal-write overhead on top of the budget). In practice every driver
concentrates the actual re-load in one step and uses the other for clearing
or no-ops — PostgreSQL/Elasticsearch/MinIO re-load and RabbitMQ topology
replay run in the slot step (executed with the slot's own credentials, so
restored objects belong to the slot account); MySQL's template distribution
re-creates structure as the slot account in the slot step while its same-slot
rollback reloads data in the admin step; Redis restores in the admin
step — so the real total stays close to a
single step's budget. Under that instruction budget, drivers apply two
finer-grained IO limits of their own (whichever fires first): a per-HTTP-request
timeout (for Elasticsearch: 10 seconds for light requests, 120 seconds for bulk
and paged search, fixed in driver code) and a driver-level wait for the whole step
(300 seconds). Both are far below the instruction budget, so a large restore does
not wait the full 1800 seconds to fail — the request-level or step-level limit
fires first and the step fails through its normal path. Acquire-with-snapshot is one instruction (the agent
chains the two restore phases internally) and therefore one 1800s budget,
timed as a restore.

## What's next

Who may call these endpoints and how identity is established is covered in
[Auth & Ownership](auth-ownership.md); the slot states a snapshot operation
moves through are in [Slots & Lifecycle](slots-lifecycle.md).
