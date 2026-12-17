# kailash-plugin-hatchet

The hatchet plugin (category = `hatchet`): slot = a hatchet tenant (shared instance + tenant isolation). acquire = login → createTenant → mintToken, credentials = the hatchet token; workflow definitions are registered by the client's workers — kailash holds no structure.

## SlotSpec.precreateResource behavior (this plugin)

| Value | Behavior |
|---|---|
| Absent (null) | Creates the tenant (createTenant + mintToken) — the tenant entity is consumed by the app directly (a worker connects as soon as it holds the token), so no "do not create yet" shape exists |
| Explicit `true` | Equivalent to absent (creates the tenant) |
| Explicit `false` | Not supported → `400 INVALID_ARGUMENT` (acquire always creates the tenant; no fallback, never silently ignored) |

### spec field notes

This plugin's spec has no fields of its own (no seed — hatchet's data-plane content relies on workers registering workflows, not on seeds); for common fields (`precreateResource` / `version` / `timeoutSeconds`) see the base class `com.wxcount.kailash.sdk.dto.SlotSpec` javadoc (kailash-sdk). This plugin does not support credential groups (a non-null `requestedCredentials` → 400 — credential groups are implemented by minio/postgresql/elasticsearch/mysql).
