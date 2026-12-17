# kailash-plugin-minio

The minio plugin (category = `minio`): a shared MinIO instance + credential-group privilege isolation, strictly one bucket. One slot = one bucket (`kg-<group-hex>-<bucket>`) + the group's AK/SK credentials (the canned policy explicitly enumerates the ARNs of every bucket in the group; the privilege boundary = the group boundary); a multi-bucket scenario = multiple acquires with the same `requestedCredentials`. This plugin is the **first complete reference implementation** of the `requestedCredentials`/`precreateResource` common contract (elasticsearch aligned with it on 2026-09-16).

## SlotSpec.precreateResource behavior (this plugin)

| Value | Behavior |
|---|---|
| Absent (null) | **Does not create the bucket** — delivers the group credentials (user/policy) only; the bucket is created by the consumer or filled in by a later provision |
| Explicit `true` | Creates the bucket (makeBucket) |
| Explicit `false` | Does not create the bucket (equivalent to absent's "not created"; a provision that fills a seed **re-creates idempotently** — bucketExists probe + makeBucket, skipped when the bucket already exists) |

Companion semantics for slots without a created bucket: snapshot of a non-existent bucket = an **empty snapshot** (a normal ref, 0 objects, no error); an acquire carrying a seed likewise re-creates first, then fills.

### spec field notes

The semantics of `bucket` (required bucket-name suffix, validated at construction) and `seed` (the objects provision fills into this slot's bucket) are documented in the sdk javadoc: `com.wxcount.kailash.plugin.minio.MinioSlotSpec` (kailash-plugin-minio-sdk). For common fields (`precreateResource` / `requestedCredentials` / `version` / `timeoutSeconds`) see the base class `com.wxcount.kailash.sdk.dto.SlotSpec`.
