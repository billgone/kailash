---
tags: [category]
---

# MySQL

Need to test both MySQL 8.4 and 9.x? Register an instance of each and choose
with `version` when acquiring. Each `mysql` slot gets a database on a shared
instance, named `kg-<8hex>[-<suffix>]` with eight random hex characters.
Acquire drops and recreates that database, creates or reuses the user, and
grants `ALL` on the target database. Credential groups and
`createSchemaPrivilege` affect access to other databases, as explained below.

## Spec fields

Category-specific fields of `MysqlSlotSpec`:

| Field | Type | Required | Default | Meaning |
| --- | --- | --- | --- | --- |
| `databaseName` | string | no | `null` | Database name suffix; the full name is `kg-<8hex>-<suffix>`. **`null`/empty means a purely random name** `kg-<8hex>` — the driver picks it for you. Non-empty values are whitelist-validated (`^[a-z][a-z0-9_-]{0,50}$`: lowercase start, then lowercase/digits/`_`/`-`, ≤51 chars — the `kg-<8hex>-` prefix takes 12 of MySQL's 64-char identifier limit). |
| `seed` | object | no | empty | SQL executed inside the database at provision; see [Seed fields](#seed-fields). |
| `createSchemaPrivilege` | boolean | no | `null` (= not granted) | Tri-state. `true` grants the slot user wildcard `ALL PRIVILEGES` on `kg-<slot hex>%.*`, so it can **create and use its own databases** under that prefix — needed by suites that manage their own database sets (a bare `CREATE` grant can create a database but not create tables in it). MySQL supports database-name wildcard grants, so unlike PostgreSQL this stays scoped to the slot's prefix. Default not granted (least privilege). |

The base spec fields apply as well: `callerApp`, `callerRun` and
`timeoutSeconds` are required everywhere; the optional engine-wide fields
`requestedCredentials`, `precreateResource` and `version` behave as described
in [Specs & Credentials](../concepts/specs-credentials.md). MySQL notes on
those three:

- `requestedCredentials` — supported. Slots in one credential group share one
  user (the group username you pass, or `ku_<8hex>` for a fresh group);
  `GRANT ALL ON <database>.*` is incremental, so reusing a group accumulates
  each member's database into the shared user's grants. A group username that
  already exists on the instance as a foreign account is rejected with `400`.
- `precreateResource` — both `null` and `true` create an empty database during
  acquire. `false` is unsupported and returns `400`.
- `version` — the driver declares `["8.*", "9.*"]`. `"8.4"` routes the slot
  to a healthy instance of the 8.4 line, `"9.x"` to the 9 line; `null` means
  no version filter. Matching is exact-or-`N.*`-prefix — note that a bare
  `"8"` does **not** match `8.*`.

## Seed fields

`MysqlSeedSpec` — the `seed` object:

| Field | Type | Required | Default | Meaning |
| --- | --- | --- | --- | --- |
| `seedSql` | string[] | no | `[]` | SQL statements executed in order, inside your database, as your slot user. Arbitrary SQL: create tables, load rows. A `null` element is rejected with an index-bearing error. |

Three things to know:

- The seed connection does `USE <your database>` first — unqualified table
  names always land in your slot's database, never in someone else's.
- Statements run **as the slot user**, with `ALL` on the requested database
  by default. Credential groups and `createSchemaPrivilege` can extend the
  database scope. Admin operations such as `CREATE USER` and `GRANT`, and
  cross-database writes outside granted permissions, fail with a permission error.
- The driver does not automatically wrap the SQL list in one transaction;
  MySQL DDL can also commit implicitly. A first-party driver's bare acquire only
  creates the database and user. After the engine writes back and persists the
  real `resourceName`, credentials, and connection details, it calls provision
  separately to run the seed and finalizes the slot as `PROVISIONED`.
- If a separate provision fails, the engine first attempts deprovision.
  Successful cleanup removes the resources; failed cleanup may leave residue.
  Both cases mark the slot `FAILED`. A later release retries resource cleanup
  idempotently and removes the record. For a seed failure in an acquire request,
  the engine first deprovisions outside the transaction. Only after successful
  cleanup does a short transaction delete the slot row and clear the credential
  group. If deprovision fails, the slot and group rows remain for the sweeper.

## Credentials and connecting

The acquire response carries:

- `resourceName` — the database actually created, e.g. `kg-a1b2c3d4-demo`.
- `connection` — the structured connection: `scheme`/`host`/`port` and
  `database` (your database). Read fields from here when your client cannot
  use a ready-made URL.
- `urls` — ready-made connection strings, computed fresh on every response,
  every one already ending at your database. Plain keys carry no
  credentials: `jdbc`, `mysql`, `sqlalchemyPymysql`, `sqlalchemyMysqldb`,
  `sqlalchemyMysqlconnector`; `jdbcAuth`/`mysqlAuth` carry them in the URL
  userinfo (MySQL Connector/J reads credentials from JDBC userinfo — no
  query pair needed, unlike PostgreSQL).
- `credentials` — `username` + `password` of the slot user
  (`ku_<8hex>` for a standalone slot, or your group username). This is never
  the instance admin account.
- `status`, `expiresAt` — the usual slot bookkeeping.

Using Go's `database/sql` MySQL driver? Build its DSN from `connection.host`,
`port`, and `database`; it does not accept the `mysql://` URL.

## Minimal example

This example selects 8.4 and creates a table with initial rows. A successful
response returns the slot at `PROVISIONED`:

The Kailash API curl examples require `curl` and `jq`. Replace `<user>` and `<password>` with your Kailash account credentials. The token is valid for 12 hours; log in again after it expires.

```bash
TOKEN=$(curl -sS -X POST http://<your-host>:48080/api/auth/login \
  -H 'Content-Type: application/json' \
  -d '{"username":"<user>","password":"<password>"}' | jq -r .token)

curl -sS -H "Authorization: Bearer $TOKEN" -X POST http://<your-host>:48080/api/slots \
  -H 'Content-Type: application/json' \
  --data @- <<'JSON'
{"spec":{"category":"mysql","databaseName":"demo","version":"8.4","callerApp":"my-suite","callerRun":"run-001","timeoutSeconds":900,
 "seed":{"seedSql":[
   "CREATE TABLE t (id INT PRIMARY KEY, name VARCHAR(50))",
   "INSERT INTO t VALUES (1, 'alpha'), (2, 'beta')"]}}}
JSON
```

Response `200` (values abbreviated):

```json
{
  "slotId": "slot-V1StGXR8-Z5jdHi6B-myT",
  "category": "mysql",
  "resourceName": "kg-a1b2c3d4-demo",
  "connection": {
    "category": "mysql", "scheme": "mysql",
    "host": "<your-host>", "port": 43306, "database": "kg-a1b2c3d4-demo"
  },
  "urls": {
    "jdbc": "jdbc:mysql://<your-host>:43306/kg-a1b2c3d4-demo",
    "jdbcAuth": "jdbc:mysql://ku_a1b2c3d4:<password>@<your-host>:43306/kg-a1b2c3d4-demo",
    "mysql": "mysql://<your-host>:43306/kg-a1b2c3d4-demo",
    "mysqlAuth": "mysql://ku_a1b2c3d4:<password>@<your-host>:43306/kg-a1b2c3d4-demo",
    "sqlalchemyPymysql": "mysql+pymysql://<your-host>:43306/kg-a1b2c3d4-demo",
    "sqlalchemyMysqldb": "mysql+mysqldb://<your-host>:43306/kg-a1b2c3d4-demo",
    "sqlalchemyMysqlconnector": "mysql+mysqlconnector://<your-host>:43306/kg-a1b2c3d4-demo"
  },
  "credentials": { "username": "ku_a1b2c3d4", "password": "..." },
  "status": "PROVISIONED",
  "expiresAt": "2027-01-01T12:15:00Z"
}
```

Use it:

```bash
mysql -h <your-host> -P 43306 -u ku_a1b2c3d4 -p'<password>' \
  kg-a1b2c3d4-demo -e 'SELECT * FROM t;'
```

Release when done:

```bash
curl -sS -H "Authorization: Bearer $TOKEN" -X DELETE \
  'http://<your-host>:48080/api/slots/slot-V1StGXR8-Z5jdHi6B-myT'
```

## Notes

- **Dual-version routing** is the whole point of declaring two instances:
  acquire with `"version": "8.4"` never lands on a 9.x instance and vice
  versa. With `null`, any healthy instance is eligible. Routing details are
  in [Instances & Placement](../concepts/instances-placement.md).
- **`createSchemaPrivilege` in a group**: the user is shared, so any one slot
  requesting the privilege grants it to the whole group (the grant is
  idempotent); it disappears with the user at deprovision. The wildcard
  prefix is the requesting **slot's own** hex (`kg-<slot hex>%`), not the
  group's.
- **Release cleans up self-made databases too**: after dropping the slot's
  own database, deprovision sweeps any remaining databases under the slot's
  `kg-<hex>%` prefix — databases you created via `createSchemaPrivilege`
  don't leak. The last slot of a group also drops the group user.
- **Snapshots** capture the database's full structure (`mysqldump
  --single-transaction --no-tablespaces --skip-masking-policies`: tables,
  views, triggers, stored procedures, events — online consistent read, no
  locking) plus all rows; the extra flags keep the export within the
  least-privilege ops account's reach. Template distribution rewrites the
  source database name everywhere, including inside foreign-key REFERENCES
  clauses and view/routine bodies, so a distributed slot never references the
  template database. Cross-slot restores execute the structural statements as
  the **target slot's account** with `DEFINER` clauses stripped, so restored
  views, stored routines, triggers and events carry the target account as
  their definer (previously the definer stayed the source slot's account, and
  those objects all failed with error 1449 once the source was released).
  Payload capped at `kailash.plugin.mysql.snapshot-max-bytes` (default
  512 MB). Same-slot rollback still fires template-created triggers while
  rows are reloaded. See [Snapshots](../concepts/snapshots.md).
- **Ops note — the admin account needs `SHOW_ROUTINE`.** Capturing snapshots
  of stored routines requires the `SHOW_ROUTINE` privilege; the ops-account
  provisioning SQL of the `deploy/full` and `deploy/standard` stacks
  (`ops-accounts/mysql.sql`) grants it (`GRANT SHOW_ROUTINE ON *.*`). After
  upgrading, apply the same grant manually on already-running instances and
  in the remote deployment repo.
- **Ops note — triggers/functions in seeds need
  `log_bin_trust_function_creators`.** Structural statements run as the slot
  account; on a server with the binary log enabled and this variable unset
  (the default), creating triggers or functions as a non-superuser fails with
  error 1419 — this affects seeding them and rebuilding them on cross-slot
  restore. Views, stored procedures and events are unaffected. Set the
  server variable if templates carry triggers or functions.
- **Capacity**: the per-instance database ceiling defaults to 50 (driver
  guardrail `kailash.plugin.mysql.max-capacity`).
