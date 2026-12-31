# Slots & Lifecycle

Why did acquire return `ALLOCATED`? When can you load data, and should you
retry a 409? The slot's state answers those questions. Start with the eight
states below, then check expiry and retry behavior. To try each step yourself,
follow [Your First Slot](../getting-started/first-slot.md).

## The eight states

A slot has a row in the engine's meta database, with its state stored in the
`status` column. Three states are **steady** (no lifecycle operation is running)
and five are **transitional** (a lifecycle operation is running):

| State | Kind | Meaning |
| --- | --- | --- |
| `ALLOCATED` | steady | The resource has been created (e.g. a schema), but no seed data has been loaded. |
| `PROVISIONED` | steady | Seeding finished; the slot is ready to use. |
| `FAILED` | steady | Seeding failed; terminal — clean up with `release`. |
| `ALLOCATING` | transitional | Acquire accepted; the driver is creating the resource. |
| `PROVISIONING` | transitional | Provision accepted; the driver is applying your seed. |
| `RELEASING` | transitional | Release accepted; the driver is tearing down the underlying resource. |
| `SNAPSHOTTING` | transitional | A snapshot is being captured; the slot's data plane is untouched. |
| `RESTORING` | transitional | A snapshot is being restored into the slot; the slot is temporarily unusable. |

The transitions:

- **acquire** → `ALLOCATING` → `ALLOCATED` (no seed given) or `PROVISIONED`
  (seed given; a separate provision succeeds after write-back)
- **provision** → `ALLOCATED` → `PROVISIONING` → `PROVISIONED`, or `FAILED`
  on driver error
- **release** → any steady state → `RELEASING` → the row
  is physically deleted, together with the underlying resource (schema,
  index, bucket, vhost, …) — there is no row-only path
- **snapshot / restore** are state-neutral detours: the engine records the
  previous status, flips to `SNAPSHOTTING` / `RESTORING`, and returns to the
  previous status when done — an `ALLOCATED` slot is never "promoted" by a
  failed restore.

What a restore leaves behind is owned by the target slot: PostgreSQL runs the
restore's statements as the target slot's own account (both rollback and
template distribution), and so does MySQL's template distribution — every
restored object (tables, indexes, functions, views, routines, triggers,
events) belongs to that account. MySQL's same-slot rollback reloads data over
the admin channel instead (identifiers stay fully qualified, so no session
state leaks), and Elasticsearch rebuilds its index from the
snapshot's mappings and settings. Details and the boundaries that remain are
on [Snapshots](snapshots.md).

## TTL: every slot has a deadline

`timeoutSeconds` is **required** in the acquire spec — there is no "never
expires":

- Omit it → `400 wxcount.validation.failed` (bean validation rejects the
  request before it reaches the engine).
- Pass 0, a negative number, or a value over the cap →
  `400 SLOT-1025 kailash.slot.spec_field_invalid`. The cap is the server-side
  `kailash.slot.max-timeout` (default **1h**).

Every response includes `expiresAt`: the acquire-acceptance time plus the TTL.
Set `timeoutSeconds` for the test's expected duration and release when it
finishes. Expiry reclamation handles resources the caller didn't release.

## The sweeper

A background sweeper runs every `kailash.slot.scan-interval` (default **60s**)
and does two things:

1. **Expiry reclaim** — every slot whose `expiresAt` has passed is released
   automatically, with the same semantics as a manual
   release: the underlying resource (schema, index, bucket…) is deprovisioned
   and the audit event is recorded with trigger source `SWEEPER`. (A slot
   caught mid-transition when its deadline passes is skipped for that round
   and converged by the second leg instead.)
2. **Transition reconcile** — a row stuck in a transitional state longer than
   `kailash.slot.transition-reconcile` (default **10min**) means the engine
   crashed mid-IO. The sweeper converges it: `ALLOCATING`/`RELEASING` rows are
   deprovisioned and deleted, `PROVISIONING` becomes `FAILED`, and
   `SNAPSHOTTING`/`RESTORING` return to their recorded previous status.

Slot metadata lives in the meta database, not in memory — a kailash restart
loses nothing, and the sweeper simply resumes its rounds.

## Why you sometimes get 409 SLOT_TRANSITIONAL

Any non-read-only operation on a slot that is in a transitional state fails
with `409 SLOT_TRANSITIONAL` (SLOT-1017). The semantics are **retry later**:
the in-flight operation will finish and the slot will settle into a steady
state on its own. It is deliberately a different code from
`SLOT_STATE_CONFLICT` (SLOT-1002), which means the current state simply does
not allow the operation (e.g. provisioning an already-`PROVISIONED` slot) and
will *never* heal by waiting. Acquire callers can make such retries safe
against double-creation with an `idempotencyKey` — see
[Idempotent acquire](#idempotent-acquire). Acquire with `whenFull: "WAIT"`
also retries `SLOT_TRANSITIONAL`, including a shared credential group whose
creator has not confirmed yet, until the wait deadline. Other `409` errors
are not retried. After the deadline the response is `503 NO_CAPACITY`, with
the last retryable error (`NO_CAPACITY` or `SLOT_TRANSITIONAL`) in `cause`.

## Idempotent acquire: safe retries with `idempotencyKey` { #idempotent-acquire }

An acquire timeout doesn't tell you whether creation failed or only the
response was lost. A fresh request can leave you with a second slot that
nobody releases. Send an `idempotencyKey` on the first request and keep it when
retrying, so the server can recognize the same acquisition:

- The key is a string of **1–128 printable ASCII characters** (an empty
  value, a longer one, or one containing control/non-ASCII characters →
  `400`). The server does not interpret it — it only guarantees that the
  triple (your account, the category, the key) is unique while the slot
  acquired with it is alive.
- The key goes at the **top level** of the acquire request (a sibling of
  `spec`), **not inside the spec** — a stray field inside `spec` is rejected
  with `400` instead of being silently ignored, so a misplaced key can no
  longer look accepted while doing nothing.
- **Resending the same key with an identical `spec` returns the existing
  slot** instead of creating a second one. The response has exactly the
  first acquire's shape; the TTL is **not** renewed — it stays fixed at the
  first acceptance time.
- The key is bound only while the slot row lives: a release, the sweeper's
  reclamation or a crashed acquire's cleanup all free the key for reuse.
  There is no separate key TTL and nothing to clean up.

### One key per acquisition { #one-key-per-acquisition }

A key identifies **one logical acquisition of one category**. In one run,
every slot of the same category needs its own key: a run acquiring a main
PostgreSQL and an IAM PostgreSQL performs two acquisitions, with keys
`20261128-host-pid:pg-main` and `20261128-host-pid:pg-iam` —
`callerRun + ":" + the resource's role` is a good default shape. Keys of
different categories are independent, so the same key may be reused across
categories.

### What the server answers on a key hit { #what-the-server-answers-on-a-key-hit }

A resend hits the slot bound to your key; the bound row's state decides the
answer, checked in this order:

| Bound slot state | Answer | What to do |
| --- | --- | --- |
| Past its `expiresAt` (any state, including mid-release) | `410 SLOT-1016` — expired, reclamation pending | Wait for the sweeper to free the key (usually 1–2 minutes; longer when the reclaim queue is backed up), then retry — the retry acquires a fresh slot. |
| Transitional (`ALLOCATING`/`PROVISIONING`/`RELEASING`/`SNAPSHOTTING`/`RESTORING`) | `409 SLOT-1017` — an operation on the slot bound to the same key is running | Back off and resend **unchanged, same key** — do not switch keys. |
| Steady and the `spec` matches and the `snapshotId` matches the key's snapshot binding | The existing slot is returned | Use it — the hit does not keep the slot alive: if a concurrent release removes it right after your hit, just re-acquire with the same key (you get a fresh slot). |
| Steady but the `spec` differs, or the `snapshotId` differs from the key's snapshot binding (including a bare acquire retried with a snapshot and vice versa) | `400 SLOT-1025` — the key is bound to a different acquire request | Resend the original request unchanged, use a new key, or release the bound slot first. |
| `FAILED` | Returned as-is, with `status: FAILED` | The only way out is `release(slotId)`; then retry with the same key. |

`FAILED` is a steady state: it appears in the table separately because its
handling is special, but the ordering rules above apply to it too (a
matching resend returns it, a non-matching one gets the `400`).

How long the wait branches can run: a plain acquire's driver I/O finishes
within **≤ 60s**; an acquire with a `snapshotId` within **≤ 30min** (the
snapshot restore is the slowest instruction); and when the engine crashed
mid-acquire, the sweeper's transition reconcile converges the row within
**≤ 12min**.

### Retries must be verbatim { #retries-must-be-verbatim }

A retry must resend the request unchanged — the `spec` includes
`timeoutSeconds` and any seed, so *any* change (a longer TTL, a different
seed) is a new acquisition and needs either a new key or a release of the
bound slot first. The key also binds the `snapshotId`: the first
acquire-with-snapshot stamps the slot with that snapshot's id, and a retry
under the same key with a *different* `snapshotId` — including switching
between a bare acquire and a snapshot acquire — is a `400 SLOT-1025` (the
response message names both snapshot ids and the slot). `whenFull`/
`clientId` are admission and placement choices, not part of what the key
binds.

### Upgrade order matters { #upgrade-order-matters }

Upgrade the server before the calling code. An older server ignores an
unknown `idempotencyKey`; a new client sending the field cannot prevent that
server from creating a second slot on a retry.

## Driver I/O and metadata transactions { #why-a-slow-driver-does-not-block-the-api }

Each write records a transitional state in a short transaction, executes driver
I/O after that transaction ends, and records the result in another short
transaction. Running driver I/O outside the metadata transaction avoids holding
transaction row locks while waiting for resource operations. This does not imply
that no other locks or waits exist, or guarantee that other slots' API calls
cannot block.

For a first-party driver, a bare acquire runs in this order: `driverAcquire`
creates only the shell and returns the real `resourceName`, `credentials`, and
`connection` → `acquireWriteBackInTransaction` persists those values in a short
transaction → `driverProvisionAfterAcquire` runs the request's seed separately →
`finalize` records the final state. With `snapshotId`, `acquireWithSnapshot`
calls provision after acquiring the shell and restoring the snapshot; the engine
does not call `driverProvisionAfterAcquire` again. A plugin may still declare
that its own acquire performs seed/provision through
`performsInlineSeedProvision()`; that is a driver capability exception, not the
first-party bare-acquire order.

Failure handling has two paths:

- **Acquire failure**, including a request seed that fails during the separate
  provision: deprovision runs first, outside the transaction. Only successful
  cleanup lets a short transaction delete the slot row and clear the credential
  group. If deprovision fails, the slot and group rows remain for the sweeper.
- **Separate provision endpoint failure**: the engine first attempts
  deprovision. Successful cleanup removes the resources; failed cleanup may leave
  residue. Both cases mark the slot `FAILED`. A later `release` retries resource
  cleanup idempotently and removes the record.

## Connecting: `connection` and `urls`

Every slot response (the acquire response and every list row) tells you how
to reach the resource with two fields:

- **`connection`** — the structured facts: common fields
  `scheme`/`host`/`port` plus per-category fields (`database`/`searchPath`
  on PostgreSQL, `db`/`channelPrefix` on redis, `vhost` on rabbitmq, ...).
  The shape is polymorphic, keyed by its own `category` discriminator. If
  your client cannot use a ready-made URL, build the connection from these
  fields — do not parse URL strings.
- **`urls`** — ready-made connection strings computed from `connection` +
  `credentials` on every response (never persisted). Pick the key matching
  your client (`jdbc` for a JDBC driver, `libpq`/`libpqAuth` for psql,
  `sqlalchemyPsycopg2` for SQLAlchemy, `ws` for a CDP client, ...) and use
  it as-is. Plain keys carry no credentials — pass
  `credentials.username`/`password` separately; the same key with an `Auth`
  suffix carries them inside the URL.

Which keys exist and which client each key fits is category-owned: the full
per-key table is on each [category page](../categories/postgresql.md), and
`describe_category` returns the same usage notes at runtime. A few keys have
client-specific caveats (SQLAlchemy's asyncpg dialect rejects PostgreSQL URL `options`; the Go
MySQL driver rejects `mysql://` URLs; MinIO needs path-style addressing;
CDP clients want the chrome `ws` key) — each category page names them.

## One command channel: the agent

Driver operations run in the agent kernel. Every slot operation — acquire,
provision, release, snapshot, restore, and slot-level probes — is dispatched
through a single resolver to the agent that owns the slot's instance. The
agent runs in one of two forms:

- **Separate agent** (split deployment): the engine serializes the typed
  parameters and sends the instruction over the agent's reverse JSON-RPC
  WebSocket; the agent executes it against the resource and returns the
  result on the same connection. Instructions are journaled server-side, so
  a crashed engine can reconcile in-flight operations on restart.
- **Embedded agent** (all-in-one deployment, `kailash.agent.embedded=true`):
  the agent kernel runs inside the engine's JVM and the dispatch is a direct
  in-process method call — zero serialization, zero network.

The observable lifecycle is identical in both forms; the embedded form simply
skips the wire. One operational consequence: if the owning agent is offline
(a split deployment whose WebSocket is down), any write on its slots fails
fast with `503 AGENT-1003` (`kailash.agent.disconnected`) — no buffering, no
waiting — and resolves itself when the agent reconnects.

The split-deployment channel caps each text message at **8 MiB (UTF-8)**. An
oversized acquire/provision is rejected with `422 AGENT-1004`
(`kailash.agent.message_too_large`) before anything is sent; the connection
stays online, and the error's `args` are `[bytes, limit, target]` where `target`
names the operation type (`ACQUIRE`, `PROVISION`, ...). Acquire also checks the
stored spec against this cap using a worst-case shell estimate (normally a
deliberate upper bound). If the seed alone already exceeds the cap, the
early rejection instead reports the seed's exact serialized size, a lower
bound on the complete message. This ensures a slot that was accepted can still be
released and snapshotted with the same spec. Probes are not covered by that
guarantee: a probe carries a length-unbounded `query` parameter, so a probe
against a spec sitting near the cap with a very long query can still get a 422
(read-only failure, connection stays intact). Periodic reconciliation and other
channel messages use the same cap. If the agent's response is too large, the
caller receives `502 AGENT-1005` (`kailash.agent.response_too_large`): the
instruction may already have executed, so check the slot/resource state before
retrying.

## What's next

Where a slot lands is decided by the instance pool — see
[Instances & Placement](instances-placement.md); the fields you pass at
acquire are covered in [Specs & Credentials](specs-credentials.md).
