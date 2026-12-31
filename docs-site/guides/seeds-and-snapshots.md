---
tags: [guide]
---

# Seeds & Snapshots

Repeatedly setting up the same test data adds work and makes steps easy to
miss. Load the seed once, keep a template snapshot, and acquire new slots from
it on later runs. The PostgreSQL example below shows the calls; snapshot
contents, visibility, and lifetimes are covered in [Snapshots](../concepts/snapshots.md).

## The main line: seed → snapshot → stamp out

**Step 1 — acquire with a seed in the request.** The seed rides in the spec.
The engine creates the shell, writes back the real resource details, runs a separate
provision, and finalizes the slot. The slot is returned at `PROVISIONED`:

The Kailash API curl examples require `curl` and `jq`. Replace `<user>` and `<password>` with your Kailash account credentials. The token is valid for 12 hours; log in again after it expires.

```bash
TOKEN=$(curl -sS -X POST http://<your-host>:48080/api/auth/login \
  -H 'Content-Type: application/json' \
  -d '{"username":"<user>","password":"<password>"}' | jq -r .token)

curl -sS -H "Authorization: Bearer $TOKEN" -X POST http://<your-host>:48080/api/slots \
  -H 'Content-Type: application/json' \
  --data @- <<'JSON'
{"spec":{"category":"postgresql","schemaSuffix":"base","callerApp":"my-suite","callerRun":"run-001","timeoutSeconds":900,
 "seed":{"seedSql":[
   "CREATE TABLE t (id INT PRIMARY KEY, name VARCHAR(50))",
   "INSERT INTO t VALUES (1, 'alpha'), (2, 'beta')"]}}}
JSON
```

**Step 2 — snapshot it as a template.** `POST /api/slots/{slotId}/snapshot`
with `autoDeleteOnRelease: false` captures the slot's data (for PostgreSQL:
table definitions plus rows) into the server-side snapshot store as a
long-lived template. (Without the flag the default is `true`: the snapshot
would be deleted together with the slot in step 3 — release-scoped baselines
are the default, templates are opt-in.)

```bash
curl -sS -H "Authorization: Bearer $TOKEN" -X POST \
  http://<your-host>:48080/api/slots/slot-V1StGXR8-Z5jdHi6B-myT/snapshot \
  -H 'Content-Type: application/json' \
  -d '{"autoDeleteOnRelease": false}'
```

```json
{ "snapshotId": "snap-k7Fj3KcYx0mQ9pL2wN8aB", "slotId": "slot-V1StGXR8-Z5jdHi6B-myT", "createdAt": "2027-01-01T12:10:00Z", "autoDeleteOnRelease": false }
```

**Step 3 — release the source slot.** Snapshots created with
`autoDeleteOnRelease: false` are independent objects: the release does not
cascade, the snapshot stays.

**Step 4 — from now on, acquire from the snapshot.** Add the top-level
`snapshotId` to an ordinary acquire:

```bash
curl -sS -H "Authorization: Bearer $TOKEN" -X POST http://<your-host>:48080/api/slots \
  -H 'Content-Type: application/json' \
  --data @- <<'JSON'
{"spec":{"category":"postgresql","schemaSuffix":"run","callerApp":"my-suite","callerRun":"run-002","timeoutSeconds":900},
 "snapshotId":"snap-k7Fj3KcYx0mQ9pL2wN8aB"}
JSON
```

The response contains a new `slotId`, schema, and credentials, at
`PROVISIONED` with the snapshot's data. On this path,
`acquireWithSnapshot` calls provision after acquiring the shell and restoring the
snapshot; the engine does not call `driverProvisionAfterAcquire` again. Use the
template request on the next run instead of repeating table creation and row
inserts.

## Snapshot + seed in one acquire

You can pass both `snapshotId` and a `seed` in the request. The order is fixed:
**restore the snapshot, then execute the seed**. `acquireWithSnapshot` calls
provision after acquiring the shell and restoring the snapshot; the engine does
not repeat that call. The seed is not limited to appending data. The slot is
returned as `PROVISIONED` after both steps succeed.

## Seed request limits { #seed-request-limits }

Both seeds in `acquire` requests and seeds sent to `POST /api/slots/{slotId}/provision`
are checked before any state change or driver call. The serialized seed JSON
must be at most **64 MiB** and contain at most **10,000 entries** by default.
RabbitMQ counts exchanges, queues and bindings together.

Configure the limits with:

- `kailash.seed.max-bytes`: serialized JSON bytes, default `67108864` (64 MiB).
- `kailash.seed.max-entries`: total seed entries, default `10000`.
- `kailash.seed.max-spec-envelope-bytes`: non-seed spec envelope bytes, default
  `1048576` (1 MiB), hard maximum `4194304` (4 MiB). The engine calculates it as
  the serialized whole-spec byte count minus the serialized seed byte count.

These settings cannot exceed the global hard ceilings: 64 MiB for seed JSON,
10,000 entries, and 4 MiB for the spec envelope. The envelope default remains
1 MiB, but it may be configured up to 4 MiB. A value above any hard ceiling is
rejected at startup. Exceeding an effective limit returns `400` with the actual
value and the limit. The error does not include seed contents. Specs without a
seed are also subject to the envelope limit.

Kailash accepts request bodies up to **69 MiB**, calculated as **64 MiB seed +
4 MiB spec-envelope hard maximum + 1 MiB JSON request allowance**. The extra
allowance covers the outer acquire/provision JSON fields, so a legal seed and
envelope are not rejected by the body filter first. A seed over 64 MiB in a body
of at most 69 MiB returns the seed-limit `400`; an envelope over its effective
limit returns `400`; a body over 69 MiB returns `413` before seed validation. The
shared wxcount default remains 64 MiB. Requests with a body must send
Content-Length; a body sent with Transfer-Encoding: chunked is rejected with 411
before this check runs. A body declared far above the 69 MiB cap may surface as
a connection reset instead of the `413` response.

### Plugin migration { #seed-plugin-migration }

A plugin seed DTO must implement `SeedSpec.seedEntryCount()` and return the
real number of entries it will write. It may override `seedEntryLimit()` to set
a stricter per-plugin entry limit; the engine uses the smaller of that value and
the global limit. Neither method can relax the global limit.

The default `seedEntryCount()` fails fast with an explicit migration error. It
does not return `0`, because doing so would bypass entry-limit enforcement.
When an older plugin has not implemented the method, the engine logs the plugin
class and category that require migration and returns a controlled internal
error instead of `AbstractMethodError`. Upgrade the plugin before using its
seed DTO again.

## Check these conditions if the request is rejected { #guardrails-you-will-meet }

These checks run before resource creation:

- unknown snapshot id, or one owned by someone else → the identical `404
  SLOT-1018` (existence itself is private — anti-enumeration);
- snapshot still being created → `409 SLOT_TRANSITIONAL`, retry shortly;
- snapshot's category ≠ your spec's category → `400`;
- creation would exceed a configured quota → `400 SLOT-1019`, with the error
  message pointing at `DELETE`.

## Template quotas and cleanup

Template snapshots (`autoDeleteOnRelease: false`) have **no TTL** and the sweeper
never touches them — the only reclaim path is an explicit delete by the owner
(or ROOT). Default baseline snapshots (`autoDeleteOnRelease: true`) are instead
deleted automatically when their source slot is released:

```bash
curl -sS -H "Authorization: Bearer $TOKEN" -X DELETE \
  http://<your-host>:48080/api/snapshots/snap-k7Fj3KcYx0mQ9pL2wN8aB
```

Because templates have no automatic reclaim path, their creation is guarded by
per-owner quotas instead of expiry: `kailash.snapshot.max-per-owner` (count,
default **20**),
`kailash.snapshot.max-bytes-per-owner` (bytes, unlimited by default) and the
global backstop `kailash.snapshot.max-total-bytes` (default **20 GB**). All
three unset does not mean "no limit" — the count and global-bytes defaults
still apply; configure a larger value explicitly to raise one. Quotas only
ever refuse new snapshots; they never evict existing ones.

Keep template snapshots that are still in use and explicitly delete those you
no longer need.

## Category notes

Every category except `chrome` supports snapshots; the current Chrome plugin
does not implement them. `hatchet` supports snapshots and source-slot restore,
but creating a new slot from its snapshot returns `501 SLOT-1020`.
`demo` data and snapshots live in the driver process's memory: a separate agent
restart loses them, or a Kailash process restart when the agent is embedded.
Restarting only the separate control plane does not clear them. Other data
plugins use agent snapshot files; see [storage requirements](../administration/meta-and-snapshot-stores.md).

## What's next

Rolling a slot back to its own snapshot between tests (the pytest / JUnit
reset pattern) is shown in [pytest Fixtures](pytest-fixtures.md) and
[JUnit Integration Tests](junit-it.md).
