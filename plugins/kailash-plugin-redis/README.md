# kailash-plugin-redis

The redis plugin (category = `redis`): a shared Redis instance + db index isolation. One slot = one db index (0-15) on the bound instance, with no resource entity — acquire only does a flushDB to clean this db (then fills the seed, if any), creating nothing.

## SlotSpec.precreateResource behavior (this plugin)

| Value | Behavior |
|---|---|
| Absent (null) | No action (the isolation unit is the db index itself; there is no resource entity to "pre-create") |
| Explicit `true` | Not supported → `400 INVALID_ARGUMENT` (no resource entity to create) |
| Explicit `false` | Not supported → `400 INVALID_ARGUMENT` (same as above; **any non-null value gets a 400**, no fallback, never silently ignored) |

### spec field notes

The semantics of `seed` (the key/value entries provision fills into this db) are documented in the sdk javadoc: `com.wxcount.kailash.plugin.redis.RedisSlotSpec` (kailash-plugin-redis-sdk). This plugin does not support credential groups (a non-null `requestedCredentials` also gets a 400 — credential groups are implemented by minio/postgresql/elasticsearch/mysql). For common fields (`precreateResource` / `version` / `timeoutSeconds`) see the base class `com.wxcount.kailash.sdk.dto.SlotSpec`.
