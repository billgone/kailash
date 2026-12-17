# kailash-plugin-mysql

The mysql plugin (category = `mysql`): a shared MySQL instance + database-name isolation + credential-group user/GRANT — the "random name + privilege-scoped credential group" paradigm. One slot = an empty database shell (`kg-<8hex>[-suffix]`, DROP old + CREATE new) + the group's user credentials (GRANT ALL); version routing is supported (e.g. 8.4 / 9.x dual-version instances placed by the `version` field).

## SlotSpec.precreateResource behavior (this plugin)

| Value | Behavior |
|---|---|
| Absent (null) | Creates the empty database shell (DROP + CREATE DATABASE + CREATE USER + GRANT ALL) — the database entity is consumed by the app directly (usable as soon as you connect), so no "do not create yet" shape exists |
| Explicit `true` | Equivalent to absent (creates the empty database shell) |
| Explicit `false` | Not supported → `400 INVALID_ARGUMENT` (acquire always creates the empty database shell; no fallback, never silently ignored) |

### spec field notes

The semantics of `databaseName` (nullable database-name suffix — null/empty = purely random name), `seed` (executed inside the database at provision), and `createSchemaPrivilege` (explicitly request database-level self-management privileges: grants a wildcard `kg-<slot hex>%`.* GRANT so an IT can create and use databases under its own self-managed-database scheme; not granted by default) are documented in the sdk javadoc: `com.wxcount.kailash.plugin.mysql.MysqlSlotSpec` (kailash-plugin-mysql-sdk). For common fields (`precreateResource` / `requestedCredentials` / `version` / `timeoutSeconds`) see the base class `com.wxcount.kailash.sdk.dto.SlotSpec`.
