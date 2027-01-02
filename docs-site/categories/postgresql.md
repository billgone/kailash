---
tags: [category]
---

# PostgreSQL

You can run integration tests against real PostgreSQL without starting an
instance for each test. Acquire a `postgresql` slot to get a private schema
on a shared instance and a database role that owns it. A non-pooled schema is
named `kg_<8hex>_<suffix>`; a pooled schema uses `kp_<8hex>_<suffix>`. The eight
hexadecimal characters are randomly generated. Use this page for parameters
and connections, or follow
[Your First Slot](../getting-started/first-slot.md) to try the complete flow.

## Spec fields

Category-specific fields of `PgSlotSpec` (all JSON names as sent in the
acquire `spec` object):

| Field | Type | Required | Default | Meaning |
| --- | --- | --- | --- | --- |
| `schemaSuffix` | string | yes | — | Suffix for the schema name. The driver generates the full name `kg_<8hex>_<suffix>` with a random prefix. Validated as a PostgreSQL identifier (`^[a-zA-Z_][a-zA-Z0-9_]{0,62}$`); the derived full name must stay within the 63-byte identifier limit, so keep suffixes short — the `kg_<8hex>_` prefix already takes 12 characters. |
| `seed` | object | no | empty | Initial data applied at provision; see [Seed fields](#seed-fields). |
| `createSchemaPrivilege` | boolean | no | `null` (= not granted) | Tri-state. `true` grants the slot role database-level `CREATE` (`GRANT CREATE ON DATABASE`), so it can create its own schemas — needed by test suites that manage their own schema sets. PostgreSQL has no schema-level wildcard grant, so the grant is database-wide. Default not granted (least privilege). |

The base spec fields apply as well: `callerApp`, `callerRun` and
`timeoutSeconds` are required everywhere; the optional engine-wide fields
`requestedCredentials`, `precreateResource` and `version` behave as described
in [Specs & Credentials](../concepts/specs-credentials.md). PostgreSQL notes
on those three:

- `requestedCredentials` — supported. Slots in one credential group share a
  single role (the group username you pass, or `ku_<8hex>` for a fresh group)
  and are pinned to one instance. A username you pass is validated before any
  resource is created: its length is measured in UTF-8 bytes and must stay
  within PostgreSQL's 63-byte identifier limit; a longer username is rejected
  with `400`.
- `precreateResource` — both `null` and `true` create an empty schema for the
  application. `false` is unsupported and returns `400`.
- `version` — the driver declares `["18"]`; `null` means no version filter.

## Seed fields

`PgSeedSpec` — the `seed` object:

| Field | Type | Required | Default | Meaning |
| --- | --- | --- | --- | --- |
| `seedSql` | string[] | no | `[]` | SQL statements executed in order, inside your schema, as your slot role. Arbitrary SQL: create tables, create extensions, load rows. |

Kailash executes SQL on a new JDBC connection with default auto-commit settings;
it **does not automatically create one transaction for the entire list**. Users
can still include explicit `BEGIN`/`COMMIT`. Without explicit transaction control,
statements before a failure may already have committed; this is not a PostgreSQL
DDL implicit-commit rule.

A first-party driver's bare acquire only creates the schema and role. After the
engine writes back and persists the real `resourceName`, credentials, and
connection details, it calls provision separately to load the seed and then
finalizes the slot as `PROVISIONED`.

If a separate provision fails, the engine first attempts deprovision. Successful
cleanup removes the resources; failed cleanup may leave residue. Both cases mark
the slot `FAILED`. A later `release` retries resource cleanup idempotently and
removes the record.

A seed failure in an acquire request follows a different path: the engine first
deprovisions outside the transaction. Only after successful cleanup does a short
transaction delete the slot row and clear the credential group. If deprovision
fails, the slot and group rows remain for the sweeper instead of being deleted.

## Credentials and connecting

The acquire response carries:

- `resourceName` — the schema actually created, e.g. `kg_a1b2c3d4_demo` for a
  non-pooled slot or `kp_a1b2c3d4_demo` for a pooled slot.
- `connection` — the structured connection: `scheme`/`host`/`port`,
  `database` (the instance database your schema lives in), `searchPath`
  (`kg_a1b2c3d4_demo,public`) and `parameters` (query parameters carried by
  the instance URL itself, e.g. `sslmode`; `null` when there are none, as the
  field is declared `nullable=none`). Read fields from here when your
  client cannot use a ready-made URL — never parse the URL strings.
- `urls` — ready-made connection strings, computed fresh on every response.
  Plain keys carry no credentials: `jdbc`, `libpq`, `sqlalchemyPsycopg2`,
  `sqlalchemyPsycopg`; the `Auth` keys (`jdbcAuth`, `libpqAuth`) carry them
  — `jdbcAuth` puts `user`/`password` in the query (pgjdbc ignores URL
  userinfo), `libpqAuth` uses userinfo. Every URL pins `search_path` to your
  schema, so unqualified SQL lands there by default.
- `credentials` — `username` + `password` of the slot role
  (`ku_<8hex>` for a standalone slot, or your group username). This is never
  the instance admin account.
- `status`, `expiresAt` — the usual slot bookkeeping.

Client compatibility: the SQLAlchemy URL keys support psycopg2/psycopg (3).
SQLAlchemy's asyncpg dialect does not accept the URL's `options` parameter;
`libpqAuth` contains it too and does not solve the problem. Build the connection
from `connection.host`/`port`/`database` and `credentials`, then set
`connect_args={"server_settings": {"search_path": connection.searchPath}}`.
When using asyncpg directly, you can likewise connect with the structured fields
and set `search_path` through `server_settings`. Map instance `parameters` to the
target driver's options individually (for example `sslmode` versus `ssl`), rather
than expanding the map as arguments. node-postgres may ignore `user`/`password`
beside a credential-less `connectionString`; use `libpqAuth` in that case.

## Minimal example

Put table creation and test rows in `seed` so a successful acquire returns a
`PROVISIONED` slot you can query straight away:

The Kailash API curl examples require `curl` and `jq`. Replace `<user>` and `<password>` with your Kailash account credentials. The token is valid for 12 hours; log in again after it expires.

```bash
TOKEN=$(curl -sS -X POST http://<your-host>:48080/api/auth/login \
  -H 'Content-Type: application/json' \
  -d '{"username":"<user>","password":"<password>"}' | jq -r .token)

curl -sS -H "Authorization: Bearer $TOKEN" -X POST http://<your-host>:48080/api/slots \
  -H 'Content-Type: application/json' \
  --data @- <<'JSON'
{"spec":{"category":"postgresql","schemaSuffix":"demo","callerApp":"my-suite","callerRun":"run-001","timeoutSeconds":900,
 "seed":{"seedSql":[
   "CREATE TABLE t (id INT PRIMARY KEY, name VARCHAR(50))",
   "INSERT INTO t VALUES (1, 'alpha'), (2, 'beta')"]}}}
JSON
```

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
    "jdbcAuth": "jdbc:postgresql://<your-host>:45432/kailash?user=ku_a1b2c3d4&password=<password>&options=-c%20search_path%3Dkg_a1b2c3d4_demo%2Cpublic",
    "libpq": "postgresql://<your-host>:45432/kailash?options=-c%20search_path%3Dkg_a1b2c3d4_demo%2Cpublic",
    "libpqAuth": "postgresql://ku_a1b2c3d4:<password>@<your-host>:45432/kailash?options=-c%20search_path%3Dkg_a1b2c3d4_demo%2Cpublic",
    "sqlalchemyPsycopg2": "postgresql+psycopg2://<your-host>:45432/kailash?options=-c%20search_path%3Dkg_a1b2c3d4_demo%2Cpublic",
    "sqlalchemyPsycopg": "postgresql+psycopg://<your-host>:45432/kailash?options=-c%20search_path%3Dkg_a1b2c3d4_demo%2Cpublic"
  },
  "credentials": { "username": "ku_a1b2c3d4", "password": "..." },
  "status": "PROVISIONED",
  "expiresAt": "2027-01-01T12:15:00Z"
}
```

Pass `urls.libpqAuth` from your response to `psql`, as below. Or use a URL
without credentials and supply the username and password separately:

```bash
psql "postgresql://ku_a1b2c3d4:<password>@<your-host>:45432/kailash?options=-c%20search_path%3Dkg_a1b2c3d4_demo%2Cpublic" \
  -c 'SELECT * FROM kg_a1b2c3d4_demo.t;'
```

Release when done:

```bash
curl -sS -H "Authorization: Bearer $TOKEN" -X DELETE \
  'http://<your-host>:48080/api/slots/slot-V1StGXR8-Z5jdHi6B-myT'
```

## Empty resource pool { #empty-resource-pool }

The optional empty resource pool keeps prebuilt PostgreSQL schemas and roles
ready for acquisition. Every lease still gets its own schema, role and
password. A pooled resource is rebuilt with new names and a new password after
each release, so tables, privileges, role settings and connections from the
previous lease are not carried into the next one.

### Selection and switches

The acquire `spec.pool` object controls selection:

| Request | Behavior |
| --- | --- |
| `pool` omitted | Use the synchronous non-pooled path. |
| `pool: {}` or `pool.empty: null` | Follow the server and agent switches. Use the pool only when all eligibility checks pass; otherwise use the non-pooled path. |
| `pool.empty: true` | Require the empty pool. If it cannot be delivered, return `400 SPEC_FIELD_INVALID` rather than silently falling back. |
| `pool.empty: false` | Force the synchronous non-pooled path. |

`pool.initialized` is reserved for a future initialized pool. The current
implementation provides only the `EMPTY_POOL` driver capability and does not
provide an initialized pool.

Pool use requires all of the following:

1. The engine switch `kailash.pool.empty.enabled` is `true` (default `false`).
2. The owning agent switch `agent.pool.empty.enabled` in `agent.yml` is `true`
   (default `false`). It is reported to the engine as `pool_empty_enabled`.
3. The PostgreSQL driver declares the `EMPTY_POOL` capability.
4. The instance declares both `poolEndpoint` and `pool.capacity`/`pool.warmup`.
   `poolEndpoint` is the client-facing PgBouncer address used for pool
   self-checks; the administrative `endpoint` still connects directly to
   PostgreSQL.
5. The request has no `requestedCredentials` and no `snapshotId`.

For example, the agent declaration for one warmed group is:

```yaml
agent:
  pool:
    empty:
      enabled: true
  instances:
    - name: pg-1
      category: postgresql
      # endpoint/admin credentials omitted here
      poolEndpoint: jdbc:postgresql://<pgbouncer-host>:6432/kailash
      pool:
        capacity: 20
        warmup:
          - schemaSuffix: app
            createSchemaPrivilege: false
            count: 20
```

### Prewarming and capacity

When pooling is enabled, the engine prewarms the groups and counts declared in
each eligible instance's `pool.warmup`. A resource becomes deliverable only
after creation and self-check succeed. A new group that is absent from the
warmup declaration is built synchronously on its first pooled acquire and goes
directly to `IN_USE`; it does not wait in a `READY` state that another request
could claim.

The two limits are independent:

- Instance `capacity` limits leased slots. A `READY` pool resource does not
  consume it; non-`READY` pool resources do.
- Instance `pool.capacity` limits the total number of pool resources,
  including `READY`, leased, waiting and disabled resources. It is not a second
  leased-slot limit.

When a new group is requested and `pool.capacity` is reached, the engine can
fully recycle the least recently used `READY` resource from another group and
deliver it directly to the request. If no `READY` resource is available,
`whenFull: "FAIL_FAST"` returns no capacity and `whenFull: "WAIT"` waits. It
never recycles an `IN_USE`, `REVOKING`, `RECYCLING` or `DISCARDING` resource.

### Acquire and release behavior

A pooled acquire first claims a `READY` resource with a conditional state
change. With no seed, the engine writes the slot as `ALLOCATED` and returns
without calling the agent or executing PostgreSQL SQL. With a seed, it claims
the resource and then runs the normal `slot.provision` step before returning
`PROVISIONED`.

Pooled snapshots are not supported. An acquire with both `snapshotId` and
`pool.empty: true` returns `400 SPEC_FIELD_INVALID`. Omit `pool` or set
`pool.empty: false` to use the existing snapshot path. Requests with
`requestedCredentials` also stay on the shared-credential non-pooled path.

Release has two stages:

1. **Synchronous before the response:** mark the resource `REVOKING`, run
   `ALTER ROLE ... NOLOGIN`, revoke schema `USAGE`/`CREATE`, terminate every
   backend belonging to the old role, and confirm none remain. Uncommitted
   transactions roll back when those backends terminate. The slot row is then
   deleted and the resource becomes `RECYCLING`.
2. **Asynchronous after the response:** a worker drops the old schema and role,
   creates the next schema/role/password, reapplies the group's requested
   privileges, and self-checks the new resource before marking it `READY`.

If synchronous revocation or backend termination fails, release fails and the
resource remains `REVOKING` for retry by release, TTL reclamation or the
sweeper. It is not reported as successfully released. Release, acquire/provision
failure cleanup and TTL recovery all use this same pooled revocation path.

Pool administration and the exact Prometheus alert expressions are described
in [Metrics & Monitoring](../administration/metrics.md#postgresql-pool-metrics).
The ROOT-only list/discard endpoints are in the
[API Reference](../api-reference.md#postgresql-empty-pool-administration).

## Instance gauges

The agent's heartbeat probe (default every 10s) collects two numeric
metrics on the probe connection after `SELECT 1` and reports
them with the health result. They surface read-only in the instances list
(`GET /api/categories/postgresql/instances`, the `gauges` map), and this
category's `gaugeFields` (on the `GET /api/categories/postgresql` detail)
declares the same keys self-describingly:

| Key | Meaning |
| --- | --- |
| `connections` | `pg_stat_activity` connection count within the instance admin credential's visibility scope — a superuser sees all sessions; a non-superuser only sees its visible rows, so the reading reflects the connections visible to that account. The probe connection itself counts. |
| `connections_limit` | The instance's `SHOW max_connections` value. |

These are the most recently collected values, not live readings. An agent
disconnect preserves existing gauges. A failed instance probe or metric
collection reports `null`, not a map of zero values; later successful
collection updates the values. Read `healthy` and `lastProbeDetail` for the
current status. `lastProbedAt` can also record a disconnect time, so it is not
necessarily the gauges' collection time; there is currently no separate gauges
timestamp. Collection failures are logged on the agent and do not change the
health probe's verdict.

## Management connection pools

Each registered instance has three independent Hikari pools. Foreground
acquire/release/snapshot and slot-level probes use the **admin** pool;
background empty-pool `RECYCLE`/`DISCARD` cleanup, next-generation shell
creation, and self-checks use the **worker** pool; instance health probes use
the single-connection **probe** pool. A busy worker pool therefore cannot
consume foreground capacity, and an exhausted admin pool cannot block health
probes.

| Environment variable | Default | Validation |
| --- | --- | --- |
| `KAILASH_PLUGIN_PG_POOL_SIZE` | `8` | Must be at least `3` |
| `KAILASH_PLUGIN_PG_WORKER_POOL_SIZE` | `8` | Must be greater than `0` |

The per-instance budget is `pool-size + worker-pool-size + 1` probe
connection (17 with defaults). Account for every agent replica and other
clients against PostgreSQL's `max_connections` before increasing either
setting. Pooled release and background recycle completion do not wait for
the instance row lock; resource row locks and conditional updates still
protect state transitions. During instance address rotation, old-address
cleanup keeps using the old handle's worker pool; next-generation creation
and self-checks use the new handle's worker pool. Old pools close after
their last outstanding lease is returned.

## Notes

- **Snapshots** are not supported by the empty pool. Use the non-pooled path
  for snapshot acquires. Snapshots capture the schema's full structure (`pg_dump --schema-only`:
  identity columns, constraints, indexes, views, custom types, generated
  columns, comments) plus row data via COPY — not credentials or roles, and
  not privileges either: the export keeps `--no-privileges`, so grants to
  other roles or PUBLIC and default privileges are not carried — re-grant
  what a distributed slot's consumers need. Schemas containing partitioned
  tables snapshot fine (partition parents are excluded from the table list).
  Restores — same-slot rollback and cross-slot distribution alike — run as the
  **target slot's role**, so every restored object (tables, sequences,
  indexes, functions, …) is owned by that role and consumers can `ALTER
  TABLE`, `DROP INDEX`, replace or drop functions exactly as in a slot they
  populated themselves. After the row load, materialized views are refreshed
  (`pg_dump` exports them `WITH NO DATA`) and user triggers, temporarily
  disabled during the load, are re-enabled. Acquiring from a snapshot creates
  a fresh schema and a fresh role; the source schema name is rewritten to the
  new slot's, so nothing points back at the template. See
  [Snapshots](../concepts/snapshots.md).
- **Credential-group pinning**: a group physically exists on one instance, so
  all its slots land there; group capacity is one instance's capacity.
- **`createSchemaPrivilege` in a group**: the role is shared, so any one slot
  in the group requesting the privilege grants it to the whole group (the
  grant is idempotent); it disappears with the role at deprovision.
- Non-pooled release drops the schema and, for the last slot of a credential
  group, the role. Pooled release synchronously revokes access first, then a
  worker asynchronously drops and rebuilds the schema/role as described in
  [Empty resource pool](#empty-resource-pool).
