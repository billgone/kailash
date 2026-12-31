# Your First Slot

Your test needs tables and initial rows, not just an empty database. It would
also be useful to reuse that setup on the next run. Here you'll acquire a
PostgreSQL schema, load a seed, query it, take a snapshot, and acquire a new slot
from that snapshot—with the response and cleanup steps along the way.

Start the full stack using [Deploy Your Own](deploy-your-own.md). These examples
use `http://<your-host>:48080` and Bearer authentication; standard and embedded
use ports `12080` and `14080`. The curl commands require `jq` to extract the token
from the login response. The token is valid for 12 hours; after it expires, log
in again and use the new token. Replace `<user>` and `<password>` with your
account credentials before running them. For just an acquire and release, start
with the [Quickstart](quickstart.md).

## 1. Acquire

```bash
TOKEN=$(curl -sS -X POST http://<your-host>:48080/api/auth/login \
  -H 'Content-Type: application/json' \
  -d '{"username":"<user>","password":"<password>"}' | jq -r .token)

curl -sS -H "Authorization: Bearer $TOKEN" -X POST http://<your-host>:48080/api/slots \
  -H 'Content-Type: application/json' \
  -d '{"spec":{"category":"postgresql","schemaSuffix":"demo","callerApp":"my-suite","callerRun":"run-001","timeoutSeconds":900}}'
```

The `spec` fields, line by line:

| Field | Meaning |
| --- | --- |
| `category` | Which resource type to allocate — `postgresql` here. The valid values are listed by `GET /api/categories`. |
| `callerApp` | Required audit attribution: which suite is using the slot (max 64 chars). |
| `callerRun` | Required audit attribution: which run of that suite (max 64 chars). |
| `timeoutSeconds` | Required TTL in seconds. On expiry the slot is reclaimed automatically. Omitting it is a 400; the cap is the server-side `kailash.slot.max-timeout` (default 1h). |
| `schemaSuffix` | PostgreSQL-specific: a suffix for the schema name. The driver generates a schema name with a random prefix: `kg_<8hex>_<suffix>`. |
| `seed` | Optional (omitted above): initial data, applied at provision. |

Response `200` (values abbreviated):

```json
{
  "slotId": "slot-V1StGXR8-Z5jdHi6B-myT",
  "category": "postgresql",
  "resourceName": "kg_a1b2c3d4_demo",
  "connection": {
    "category": "postgresql", "scheme": "postgresql",
    "host": "<your-host>", "port": 45432, "database": "kailash",
    "searchPath": "kg_a1b2c3d4_demo,public", "parameters": null
  },
  "urls": {
    "jdbc": "jdbc:postgresql://<your-host>:45432/kailash?options=-c%20search_path%3Dkg_a1b2c3d4_demo%2Cpublic",
    "libpqAuth": "postgresql://ku_a1b2c3d4:<password>@<your-host>:45432/kailash?options=-c%20search_path%3Dkg_a1b2c3d4_demo%2Cpublic"
  },
  "credentials": { "username": "ku_a1b2c3d4", "password": "..." },
  "status": "ALLOCATED",
  "expiresAt": "2027-01-01T12:15:00Z"
}
```

- `resourceName` — the schema actually created for you.
- `connection` — the structured connection facts (here: host, port,
  database, and the schema's `searchPath`). Read fields from here when your
  client cannot use a ready-made URL.
- `urls` — ready-made connection strings; the `jdbc` key shown above pins
  `search_path` to your schema already, and `libpqAuth` is the same URL in
  libpq shape with the credentials in it (plain keys like `libpq` carry no
  credentials — pass them separately). The full key set is on the
  [category page](../categories/postgresql.md).
- `credentials` — a per-slot database role, not the instance admin.
- `status: ALLOCATED` — the resource has been created, but no seed has been loaded.
- `expiresAt` — the hard deadline (acquire time + `timeoutSeconds`).

## 2. Seed (provision)

```bash
curl -sS -H "Authorization: Bearer $TOKEN" -X POST http://<your-host>:48080/api/slots/slot-V1StGXR8-Z5jdHi6B-myT/provision \
  -H 'Content-Type: application/json' \
  --data @- <<'JSON'
{"spec":{"category":"postgresql","seedSql":[
  "CREATE TABLE t (id INT PRIMARY KEY, name VARCHAR(50))",
  "INSERT INTO t VALUES (1, 'alpha'), (2, 'beta')"
]}}
JSON
```

The statements run in order, inside your schema, as your slot role. Kailash
uses JDBC's default auto-commit behavior and does not create one transaction
for the entire SQL list. When all statements succeed, the slot becomes
`PROVISIONED`.

This is a separate provision call: when a statement fails, earlier statements
may already have committed. The engine then first attempts deprovision.
Successful cleanup removes the resources; failed cleanup may leave residue.
Both cases retain a `FAILED` slot record. `release` retries resource cleanup
idempotently and removes the record.

You can also pass the same `seed` object in the acquire `spec`. A first-party
driver's bare acquire still creates only the shell. The engine runs
`driverAcquire` → `acquireWriteBackInTransaction` (persist the real
`resourceName`, credentials, and connection) → `driverProvisionAfterAcquire` →
`finalize`; the returned slot is `PROVISIONED` after the seed loads. If that
separate provision fails, the engine first deprovisions outside the transaction.
Only successful cleanup lets a short transaction delete the slot row and clear
the credential group. If deprovision fails, both rows remain for the sweeper.

## 3. Use it

Pass `urls.libpqAuth` directly to `psql`; it already sets `search_path`.
Unqualified table names resolve in your schema too. The example includes
`resourceName` explicitly so you can see which table is queried:

```bash
psql "postgresql://ku_a1b2c3d4:<password>@<your-host>:45432/kailash?options=-c%20search_path%3Dkg_a1b2c3d4_demo%2Cpublic" \
  -c 'SELECT * FROM kg_a1b2c3d4_demo.t;'
```

```text
 id | name
----+-------
  1 | alpha
  2 | beta
(2 rows)
```

## 4. Snapshot

```bash
curl -sS -H "Authorization: Bearer $TOKEN" -X POST \
  http://<your-host>:48080/api/slots/slot-V1StGXR8-Z5jdHi6B-myT/snapshot \
  -H 'Content-Type: application/json' \
  -d '{"autoDeleteOnRelease": false}'
```

Response `200`:

```json
{ "snapshotId": "snap-k7Fj3KcYx0mQ9pL2wN8aB", "slotId": "slot-V1StGXR8-Z5jdHi6B-myT", "createdAt": "2027-01-01T12:10:00Z", "autoDeleteOnRelease": false }
```

The snapshot saves the schema's table definitions and rows. We explicitly set
`autoDeleteOnRelease: false` because step 5 releases the source slot and step 6
still needs the snapshot to create a new one.

For resetting tests within the same slot, the default `true` is enough: release
also deletes the snapshot. Either kind is private to its owner and ROOT.

## 5. Release the source slot

```bash
curl -sS -H "Authorization: Bearer $TOKEN" -X DELETE \
  'http://<your-host>:48080/api/slots/slot-V1StGXR8-Z5jdHi6B-myT'
```

The schema `kg_a1b2c3d4_demo` is dropped with the slot; the snapshot is
untouched — because it was created with `autoDeleteOnRelease: false`.

## 6. Acquire from the snapshot

Add the top-level `snapshotId` to a normal acquire:

```bash
curl -sS -H "Authorization: Bearer $TOKEN" -X POST http://<your-host>:48080/api/slots \
  -H 'Content-Type: application/json' \
  --data @- <<'JSON'
{"spec":{"category":"postgresql","schemaSuffix":"replay","callerApp":"my-suite","callerRun":"run-002","timeoutSeconds":900},
 "snapshotId":"snap-k7Fj3KcYx0mQ9pL2wN8aB"}
JSON
```

The response is a **new** slot — new `slotId`, new schema `kg_<8hex>_replay` —
already at `status: PROVISIONED`, with the snapshot's tables and rows in it:

```bash
psql "postgresql://ku_e5f6a7b8:<password>@<your-host>:45432/kailash?options=-c%20search_path%3Dkg_e5f6a7b8_replay%2Cpublic" \
  -c 'SELECT * FROM kg_e5f6a7b8_replay.t;'
```

You'll see the same two rows as step 3, but in a new schema. The next test run
can use this `snapshotId` again instead of repeating the initialization SQL.
To reset the original slot rather than create another, call
`POST /api/snapshots/{snapshotId}/restore`.

## 7. Clean up

Release the second slot — this also deletes any default baseline snapshots
attached to it — then delete the template snapshot created in step 4. Templates
do not cascade-delete with their source slot, so they require explicit deletion:

```bash
curl -sS -H "Authorization: Bearer $TOKEN" -X DELETE \
  'http://<your-host>:48080/api/slots/<secondSlotId>'
curl -sS -H "Authorization: Bearer $TOKEN" -X DELETE \
  'http://<your-host>:48080/api/snapshots/snap-k7Fj3KcYx0mQ9pL2wN8aB'
```

## What's next

The mechanics behind each stage: [Slots & lifecycle](../concepts/slots-lifecycle.md)
(the eight slot states and the sweeper), [Specs & credentials](../concepts/specs-credentials.md)
(credential groups), [Snapshots](../concepts/snapshots.md) (quotas and
visibility). The full PostgreSQL spec field table is on its [category
page](../categories/postgresql.md); every other category has one too.
