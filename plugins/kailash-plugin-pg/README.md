# kailash-plugin-pg

The postgresql plugin (category = `postgresql`): a shared PG instance + schema-name isolation + credential-group role/GRANT — the "random name + privilege-scoped credential group" paradigm. One slot = an empty schema shell (`kg_<8hex>[_suffix]`, DROP old + CREATE new) + the group's role credentials (GRANT + default privileges).

## SlotSpec.precreateResource behavior (this plugin)

| Value | Behavior |
|---|---|
| Absent (null) | Creates the empty schema shell (DROP + CREATE SCHEMA + the group role's CREATE/GRANT/ALTER DEFAULT PRIVILEGES) — the schema entity is consumed by the app directly (usable as soon as you connect), so no "do not create yet" shape exists |
| Explicit `true` | Equivalent to absent (creates the empty schema shell) |
| Explicit `false` | Not supported → `400 INVALID_ARGUMENT` (acquire always creates the empty schema shell; no fallback, never silently ignored) |

### spec field notes

The semantics of `schemaSuffix` (required schema-name suffix, whitelist-validated), `seed` (statements executed inside the schema at provision), and `createSchemaPrivilege` (explicitly request schema-level self-management privileges; not granted by default) are documented in the sdk javadoc: `com.wxcount.kailash.plugin.pg.PgSlotSpec` (kailash-plugin-pg-sdk). For common fields (`precreateResource` / `requestedCredentials` / `version` / `timeoutSeconds`) see the base class `com.wxcount.kailash.sdk.dto.SlotSpec`.
