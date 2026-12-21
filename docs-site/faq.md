---
tags: [faq]
---

# FAQ

When a request fails or a resource behaves unexpectedly, find the symptom
below. Each entry explains the cause and the next step without requiring you
to read implementation code. Use [API Reference](api-reference.md) for all
fields and error codes, or [Concepts](concepts/slots-lifecycle.md) for states
and permissions.

All examples assume the API at `http://<your-host>:48080`. The curl commands
require `curl` and `jq`. Replace `<user>` and `<password>` with your account
credentials, log in once at the first example, and reuse the shell variable
`$TOKEN` for the protected requests that follow. The token is valid for
12 hours; after it expires, log in again and use the new token.

## `curl -u` gets 401

**You see:** a request made with `curl -u` is rejected with `401`.

**Why:** HTTP Basic is disabled by default. The username and password must first
be exchanged for a Bearer token.

**What to do:** call `POST /api/auth/login`, extract the returned token with `jq`
as shown in the first example, and send `Authorization: Bearer $TOKEN` on each
protected request. Set `KAILASH_AUTH_BASIC_ENABLED=true` only when deliberately
testing the Basic channel itself, not as the normal client configuration.

## Acquire fails with 400: validation failed

**You see:** `POST /api/slots` answers `400` with message key
`wxcount.validation.failed`, or `400` with `KAILASH-4001`
(`kailash.invalid_argument`).

**Why:** the spec failed field validation or a bound check. Common field rules:

- `timeoutSeconds` is **required** on every category. Missing → `400 wxcount.validation.failed`. `0`, negative, or above the server cap (`kailash.slot.max-timeout`, default **1h**) → `400 SLOT-1025` (`kailash.slot.spec_field_invalid`). There is no "never expires" value.
- `version` is optional. When supplied, it must match a version supported by the category; categories with no version concept require it to be omitted. Supplying a version to a category with no version concept, or requesting one outside the supported list → `400 SLOT-1025` (`kailash.slot.spec_field_invalid`). Omitting it means no version filter.
- `callerApp` and `callerRun` are required (max 64 chars each) — they are the audit attribution dimensions.

**What to do:** re-check the spec against the category's field list
([Categories](categories/postgresql.md) has one page per category, and every
field's constraints). The error message names the rejected field.

```bash
TOKEN=$(curl -sS -X POST http://<your-host>:48080/api/auth/login \
  -H 'Content-Type: application/json' \
  -d '{"username":"<user>","password":"<password>"}' | jq -r .token)

curl -sS -H "Authorization: Bearer $TOKEN" -X POST http://<your-host>:48080/api/slots \
  -H 'Content-Type: application/json' \
  -d '{"spec":{"category":"redis","callerApp":"my-app","callerRun":"run-1","timeoutSeconds":600}}'
```

## Acquire (or release/provision/snapshot) fails with 409 SLOT_TRANSITIONAL

**You see:** `409` with code `SLOT-1017` (`kailash.slot.transitional`) on an
operation against a slot you just touched.

**Why:** another operation on this slot hasn't finished. Its state is
`ALLOCATING`, `PROVISIONING`, `RELEASING`, `SNAPSHOTTING`, or `RESTORING`, so a
new write cannot run alongside it. Distinguish this from `409 SLOT-1002`, which
means the current state doesn't allow your operation; waiting alone won't fix it.

**What to do:** retry the same request after a short wait — the semantics of
`SLOT-1017` are *retry later* and it heals by itself when the in-flight
operation finishes. If you hit it in tests, back off and retry instead of
failing the test. If the 409 came from an acquire that carried an
`idempotencyKey`, the key is bound to a slot whose acquisition is still in
flight — keep the same key and resend unchanged; the wait is bounded by the
in-flight window (≤ 60s for a plain acquire, ≤ 30min with a `snapshotId`,
≤ 12min after an engine crash). Details:
[Slots & Lifecycle](concepts/slots-lifecycle.md#why-you-sometimes-get-409-slot_transitional)
and [Idempotent acquire](concepts/slots-lifecycle.md#idempotent-acquire).

**release** already retries internally before giving up: a
release waits out a transitional window (up to
`kailash.slot.claim-retry-attempts` × `claim-retry-backoff`, 3 × 5s by
default) for the rival operation to commit, and only answers `409` when the
slot is still transitional after that. If you see `409` on release, the
window is genuinely stuck — find the slot with `GET /api/slots` (filter by
`q`, `callerApp` or `callerRun`) or inspect the server logs. There is no
single-slot `GET` endpoint.

## My acquire timed out — will resending it create a second slot?

**You see:** your acquire call hit its client-side timeout (the server-side
driver may still be creating the resource) and you want to retry — without
creating a duplicate slot that leaks until its TTL expires.

**Why:** without protection the server cannot tell a retry from a fresh
acquire — a resend that arrives after the first request actually succeeded
creates a second slot with its own credentials and TTL.

**What to do:** send `idempotencyKey` on the first acquire, then keep the key
and full request unchanged after a timeout. A still-valid bound slot is returned
instead of creating another. Follow the response: back off on an in-progress
`409`, wait for the key to free on expired `410`, or correct a mismatched `400`
by restoring the original request, using a new key, or releasing first:

```bash
curl -sS -H "Authorization: Bearer $TOKEN" -X POST http://<your-host>:48080/api/slots \
  -H 'Content-Type: application/json' \
  -d '{"spec":{"category":"redis","callerApp":"my-app","callerRun":"run-1","timeoutSeconds":600},"idempotencyKey":"run-1:redis-main"}'
```

One key per logical acquisition (`callerRun + ":" + the resource's role` is
a good shape); keys of different categories are independent and may be
shared. The key sits at the **top level** of the request (a sibling of
`spec`, as in the curl above) — putting it inside `spec` is rejected with
`400 SYS-3007` (unknown field), not silently ignored. Full semantics:
[Idempotent acquire](concepts/slots-lifecycle.md#idempotent-acquire).

## Acquire fails with 400 SLOT-1008 CATEGORY_DISABLED

**You see:** `400` with code `SLOT-1008` (`kailash.slot.category_disabled`),
possibly for a category that `GET /api/categories` clearly lists.

**Why:** the category exists but is disabled. Every category ships disabled
by default; a deployment enables the ones it needs (the repository's
full reference stack enables all eleven at startup). Disabled
categories remain visible and their instances keep registering — only acquire
is gated.

**What to do:** enable it (requires ROOT), then acquire again:

```bash
curl -sS -H "Authorization: Bearer $TOKEN" -X POST \
  http://<your-host>:48080/api/categories/mysql/enable
```

Enablement semantics and the stack's default state:
[Instances & Enablement](administration/instances-and-enablement.md#category-enablement-the-hot-switch).

## Acquire fails with 503: instance DOWN or out of capacity

**You see:** `503` with code `SLOT-1010` (`no_available_instance`) or
`SLOT-1015` (`no_capacity`).

**Why:** placement found no candidate. `SLOT-1010` means no healthy registered
instance for the category (and version, when you requested one) — including
the case of no declared instance at all; `SLOT-1015`
means healthy instances exist but all are full. The owning agent probes its
instances and reports the results with its heartbeats, whose default interval
is **10s**. By default, **3 consecutive** unhealthy reports mark an instance
**DOWN**; one healthy report restores it to UP. The elapsed time depends on
probe and report timing, not a fixed number of seconds. A WebSocket disconnect
is a separate case: all instances owned by that agent are marked DOWN
immediately, until it reconnects and re-registers.

**What to do:** look at the instances and their health:

```bash
curl -sS -H "Authorization: Bearer $TOKEN" http://<your-host>:48080/api/categories/redis/instances
```

- Instance `healthy: false` → check that the resource is actually reachable at
  its declared endpoint; it flips back to healthy on its own once the agent's
  probe succeeds. If its address or credentials changed permanently, update
  the agent's `agent.yml` and restart the agent (register is an upsert).
- Healthy but at capacity → free slots (see [the next-but-one entry](#slots-left-over-after-a-crashed-or-killed-test-run))
  or declare more instances in the agent's inventory.

Placement and health probing in depth:
[Instances & Placement](concepts/instances-placement.md#health-probing).

## Slots left over after a crashed or killed test run

**You see:** `GET /api/slots` shows slots from an old run that will never be
released by anyone — leaked until their TTL expires.

**Why:** the test process exited before release, but the slot record is in the
database rather than that process's memory. The resource and credentials remain
allocated until you release them or the sweeper reclaims them after expiry.

**What to do:** list slots by the finished run's `callerApp`/`callerRun` and
release them individually. First check that the run is no longer active.
A non-ROOT user receives 403 for another user's slot.

```bash
curl -sS -H "Authorization: Bearer $TOKEN" \
  'http://<your-host>:48080/api/slots?callerApp=my-app&callerRun=run-42&size=100'

curl -sS -H "Authorization: Bearer $TOKEN" -X DELETE \
  'http://<your-host>:48080/api/slots/slot-V1StGXR8-Z5jdHi6B-myT'
```

Releasing deprovisions the underlying resource too, so nothing is left
behind on the infrastructure side. To reconstruct what a slot went through,
read its audit trail: `GET /api/slots/{slotId}/history`.

## How to keep a slot's data after releasing it

**You see:** you want the data (schema contents, keys, objects…) to outlive the
slot, but release always deprovisions the underlying resource.

**Why:** release is a full teardown — the row, the resource and the credentials
all go. There is no row-only release to fall back on.

**What to do:** snapshot the slot with `autoDeleteOnRelease: false` — a
template snapshot is decoupled from the slot's housekeeping, survives the
release, and can be distributed onto new slots afterwards:

```bash
curl -sS -H "Authorization: Bearer $TOKEN" -X POST \
  http://<your-host>:48080/api/slots/slot-V1StGXR8-Z5jdHi6B-myT/snapshot \
  -H 'Content-Type: application/json' \
  --data '{"autoDeleteOnRelease": false}'
```

You can then release the slot and keep the template. With the default
`autoDeleteOnRelease: true`, the snapshot is deleted with the slot—useful for
resetting data within that slot. Templates have no expiry reclamation and are
limited by owner quotas; delete them with `DELETE /api/snapshots/{snapshotId}`
when no longer needed.

## EVAL fails with `ERR lua script is not registered` (redis-pinned)

**You see:** on a `redis-pinned` slot, `EVAL`/`EVALSHA` answers
`ERR lua script is not registered`.

**Why:** the pinned tier never rewrites keys, so the proxy cannot know
whether a `KEYS[n]` in an arbitrary script names a key or a channel. Instead
of guessing, it only runs scripts that structurally match a **registered
rule** (AST match, never regex). Redisson's lock/unlock script families are
pre-registered, so Redisson users see nothing; any other script is rejected
until the kailash operator registers a rule for its exact structure.

**What to do:** if you are on Redisson, check the version — the
pre-registered lock/unlock rule families cover **Redisson 3.1.0 through
3.52.0** (per-family ranges in the
[category page](categories/redis-pinned.md#eval-is-registered-scripts-only));
scripts from versions outside that range are rejected too. Otherwise either have
the operator register the rule, or move the workload to `redis-ns` (scripts
run there, with the key-name visibility boundary) or the direct `redis`
category (no script restrictions, no server-enforced isolation). Details:
[Redis (Pinned)](categories/redis-pinned.md#eval-is-registered-scripts-only).

## What a Lua script on redis-ns can see

**Before use:** this entry explains what Lua scripts can see on `redis-ns`;
it is not an explanation of an error message.

**Why:** the namespace tier rewrites every key your commands name, but a
script runs inside Redis and Redis ACLs do not filter command *results*. So
inside a script, `KEYS` / `SCAN` / `RANDOMKEY` / `DBSIZE` see the physical
keyspace: another slot's key **names** and the whole keyspace's counts are
enumerable. Everything else stays sealed — other slots' values (`GET`,
`DUMP`), `SORT`-indirect keys, streams and channels are rejected by the
backend ACL, and `PUBSUB` management queries (`CHANNELS`, `NUMSUB`,
`SHARDCHANNELS`, `SHARDNUMSUB`, `NUMPAT`) are disabled outright, both as
commands and inside Lua.

**What to do:** treat key *names* as non-secret on this tier (values remain
isolated). If even name visibility is unacceptable, use the
[redis-pinned](categories/redis-pinned.md) tier, where scripts are
restricted to registered rules instead. Full boundary:
[Redis (Namespace)](categories/redis-ns.md#the-honest-boundary-what-scripts-can-still-see).

## Connection refused

**You see:** curl or a client fails immediately with `Connection refused`
(nothing answers on the port).

**Why:** the kailash stack is not running, or you are pointing at the wrong
host/port. This is a network-level refusal — the request never reached the API.

**What to do:**

1. Probe the anonymous health endpoint:

   ```bash
   curl -sS http://<your-host>:48080/actuator/health
   ```

   `{"status":"UP",...}` confirms a successful health check at that address;
   then compare the client's address, port, and network. If the connection is
   still refused, check whether the service is running and where it listens.

2. Check your client configuration — the host and port your code connects
   with — against the values the operator of
   your instance published. The default port layout is in
   [Deploy Your Own](getting-started/deploy-your-own.md#ports).
3. Stack is down → whoever operates it must start it (compose up; see
   [Deploy Your Own](getting-started/deploy-your-own.md)). Nothing on the
   client side fixes a down server.

## Your slot vanished mid-test (TTL and the sweeper)

**You see:** a slot that worked minutes ago is gone: release answers `404`,
its resource no longer exists, or (on the Chrome relay) the handshake answers
`410 SLOT-1016`.

**Why:** every slot has a hard deadline — acquire-acceptance time plus its
`timeoutSeconds`. A background sweeper scans every
`kailash.slot.scan-interval` (default **60s**) and reclaims expired slots with
a full release (credentials revoked, resource deprovisioned, row removed).
From the server's point of view nothing went wrong: the slot outlived its TTL.

**What to do:** set `timeoutSeconds` for the expected slot lifetime and fixture
scope, without exceeding the server cap (default 1h). Release the slot when
tests finish. If a scenario outlasts the allocated lifetime, acquire a new slot
after expiry and adjust the TTL for the next acquisition based on actual runtime.

The full TTL and sweeper model: [Slots & Lifecycle](concepts/slots-lifecycle.md#ttl-every-slot-has-a-deadline).

## 404 says "reclaimed by the sweeper" (slot expired)

**You see:** a call on a slot you acquired earlier answers `404 SLOT-1001` with
`slot not found: <id>; slot expired (TTL) and was reclaimed by the sweeper at <time>; acquire a new slot (TTL is set by acquire timeoutSeconds)`.

**Why:** slots have a TTL (`timeoutSeconds` at acquire). When it expires, the
sweeper reclaims the slot and deletes its row — subsequent calls return
`404 SLOT-1001`. When the audit trail still holds the sweeper's RELEASE event,
the 404 message carries the reclaim fact — `<time>` is ISO-8601 UTC, taken
from the audit row. Two attributions exist: the TTL wording above appears only
when the slot was past its `expiresAt` at reclaim time, while
`a release was in flight and the sweeper completed the reclaim at <time>; acquire a new slot if still needed` is
the neutral variant — a stuck in-flight release that the sweeper's reconcile
finished off, not a TTL expiry. A plain `slot not found: <id>` (no "reclaimed"
segment) means the slot never existed, was released manually, its audit rows
passed the retention window (30 days by default), or the audit was manually
purged (a ROOT audit purge deletes slot RELEASE rows too — only the purge and
export rows themselves are exempt). In the very short window right after a
reclaim completes, the audit row may not be visible yet and the message
briefly stays the plain wording.

**What to do:** acquire a new slot, and raise `timeoutSeconds` on the next
acquire if slots expire sooner than your test runs. To reconstruct the slot's
full lifecycle, read its audit trail — the owner can query it only while the
audit trail still holds their successful ACQUIRE row for that slot (that row
is what ownership is decided from once the slot row is deleted); once the
audit rows are gone (retention or purge), only ROOT can query — ROOT sees the
(most likely empty) list, the former owner gets 403:

```bash
curl -sS -H "Authorization: Bearer $TOKEN" \
  http://<your-host>:48080/api/slots/slot-V1StGXR8-Z5jdHi6B-myT/history
```

For sizing `timeoutSeconds` properly, see
[Your slot vanished mid-test](#your-slot-vanished-mid-test-ttl-and-the-sweeper).

## Still stuck?

- [API Reference](api-reference.md) — every endpoint, permission and error code.
- [Guides](guides/pytest-fixtures.md) — task-specific walkthroughs (pytest, JUnit, credential groups, snapshots, Chrome tunnel, Web UI).
- [Deploy Your Own](getting-started/deploy-your-own.md) — run and operate a stack.
