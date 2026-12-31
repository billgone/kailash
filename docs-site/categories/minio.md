---
tags: [category]
---

# MinIO

For upload, download, or object-metadata tests, a `minio` slot gives you one
bucket on a shared instance. Acquire returns an access key / secret key pair
(AK/SK). Permissions belong to the credential group, not just one slot: its
canned policy lists each bucket's resource identifier (ARN), without bucket-name
wildcards. To use several buckets with one login, acquire several slots in the
same credential group.

## Spec fields

Category-specific fields of `MinioSlotSpec`:

| Field | Type | Required | Default | Meaning |
| --- | --- | --- | --- | --- |
| `bucket` | string | yes | — | Bucket name suffix; the full bucket name is `kg-<grouphex>-<bucket>` (`<grouphex>` = the group's 8 random hexadecimal characters, derived by kailash). Validated at construction: lowercase letters/digits/hyphens only, 1–51 chars (the `kg-<8hex>-` prefix takes 12 of S3's 63-char limit), not starting or ending with a hyphen. |
| `seed` | object | no | `null` | Objects put into this slot's bucket at provision; see [Seed fields](#seed-fields). |

The base spec fields apply as well: `callerApp`, `callerRun` and
`timeoutSeconds` are required everywhere; the optional engine-wide fields
`requestedCredentials`, `precreateResource` and `version` behave as described
in [Specs & Credentials](../concepts/specs-credentials.md). MinIO notes on
those three:

- `requestedCredentials` — supported. Slots in one credential group share a
  single AK/SK pair (the group username you pass, or `ku-<8hex>` for a fresh
  group), one canned policy (`kp-<8hex>`) and one bucket prefix
  (`kg-<8hex>-`). The policy is rewritten on acquire and on non-final
  releases when at least one bucket remains; if no buckets remain it is kept
  until the final release removes it together with the shared account.
  **Multi-bucket topologies = several
  acquires with the same `requestedCredentials`.** A group username that
  already exists on the instance as a foreign account is rejected with `400`.
- `precreateResource` — with the default (`null`) the bucket is **not** created: acquire
  delivers credentials only, and your application creates the bucket itself.
  Explicit `true` creates the bucket at
  acquire; explicit `false` behaves like the default. A seed applied at
  provision re-creates a missing bucket idempotently first.
- `version` — the driver declares no version patterns, so `version` must be
  `null`; any value is a `400`.

## Seed fields

`MinioSeedSpec` — the `seed` object. All entries go into this slot's one
bucket, so entries carry no bucket field:

| Field | Type | Required | Default | Meaning |
| --- | --- | --- | --- | --- |
| `entries` | object[] | no | `[]` | Objects put into the bucket at provision, in order. |

Entry shape:

| Field | Type | Required | Default | Meaning |
| --- | --- | --- | --- | --- |
| `objectKey` | string | yes | — | The object key. Null or empty is rejected with `400`. |
| `content` | string (base64) | yes | — | The object bytes. In JSON this is a **base64 string** (the DTO field is a byte array); e.g. `aGVsbG8=` for `hello`. Null is rejected with `400`. |
| `contentType` | string | no | `null` | Object content type; `null` lets the client library default apply (`application/octet-stream`). |

Seeding uses **the slot's group credentials**: the policy allows `s3:*` on the
group's buckets, and object writes do not use admin credentials. A first-party
driver's bare acquire prepares the group credentials and, when
`precreateResource=true`, creates the bucket. After the engine writes back and
persists the real `resourceName`, credentials, and connection details, it calls
provision separately to write the seed and finalizes the slot as `PROVISIONED`.

A separate provision failure first triggers a deprovision attempt. Successful
cleanup removes the resources; failed cleanup may leave residue. Both cases mark
the slot `FAILED`. A later release retries resource cleanup idempotently and
removes the record. For a seed failure in an acquire request, the engine first
deprovisions outside the transaction. Only after successful cleanup does a short
transaction delete the slot row and clear the credential group. If deprovision
fails, the slot and group rows remain for the sweeper.

## Credentials and connecting

The acquire response carries:

- `resourceName` — the full bucket name, e.g. `kg-a1b2c3d4-main`.
- `connection` — the structured connection: `scheme: http` and `host`/`port`
  (the S3 API address). minio-py/minio-js take no full URL — read host and
  port from here and pass the bucket (`resourceName`) separately.
- `urls` — `http`: the instance base URL — the category's only key, and
  there is no `Auth` variant (S3 clients take the AK/SK as options):

  ```text
  http://<your-host>:49000
  ```
- `credentials` — `username` + `password` are the group's access key and
  secret key (`ku-<8hex>` for a standalone slot, or your group username).
  This is never the instance root account.
- `status`, `expiresAt` — the usual slot bookkeeping.

Configure your S3 client with the AK/SK pair and **path-style addressing**
(such as `forcePathStyle: true`). Otherwise it puts the bucket name in the
hostname. Here's how to check the connection and bucket contents with `mc`:

```bash
mc alias set slot http://<your-host>:49000 <accessKey> <secretKey>
mc ls slot/kg-a1b2c3d4-main
```

## Minimal example

Try creating a bucket with one text object. On success, acquire returns the
slot at `PROVISIONED`:

The Kailash API curl examples require `curl` and `jq`. Replace `<user>` and `<password>` with your Kailash account credentials. The token is valid for 12 hours; log in again after it expires.

```bash
TOKEN=$(curl -sS -X POST http://<your-host>:48080/api/auth/login \
  -H 'Content-Type: application/json' \
  -d '{"username":"<user>","password":"<password>"}' | jq -r .token)

curl -sS -H "Authorization: Bearer $TOKEN" -X POST http://<your-host>:48080/api/slots \
  -H 'Content-Type: application/json' \
  --data @- <<'JSON'
{"spec":{"category":"minio","bucket":"main","callerApp":"my-suite","callerRun":"run-001","timeoutSeconds":900,
 "precreateResource":true,
 "seed":{"entries":[{"objectKey":"seed/hello.txt","content":"aGVsbG8=","contentType":"text/plain"}]}}}
JSON
```

Response `200` (values abbreviated):

```json
{
  "slotId": "slot-V1StGXR8-Z5jdHi6B-myT",
  "category": "minio",
  "resourceName": "kg-a1b2c3d4-main",
  "connection": {
    "category": "minio", "scheme": "http",
    "host": "<your-host>", "port": 49000
  },
  "urls": { "http": "http://<your-host>:49000" },
  "credentials": { "username": "ku-a1b2c3d4", "password": "..." },
  "status": "PROVISIONED",
  "expiresAt": "2027-01-01T12:15:00Z"
}
```

Release when done:

```bash
curl -sS -H "Authorization: Bearer $TOKEN" -X DELETE \
  'http://<your-host>:48080/api/slots/slot-V1StGXR8-Z5jdHi6B-myT'
```

## Notes

- **One slot corresponds to one bucket.** If your app needs five buckets with
  one login, acquire five slots using the same `requestedCredentials`. Each
  acquire or release updates the shared policy's ARN list.
- **Bucket never created? Snapshots still work**: with the default
  `precreateResource`, a slot whose bucket was never created snapshots as an
  **empty snapshot** (a valid reference, zero objects, no error).
- **Snapshots save current object versions**: bytes, content type, user
  metadata (`x-amz-meta-*`), and tags. Restore creates a missing bucket, empties
  it, then restores objects and metadata. Older object versions and bucket
  configuration (versioning/lifecycle/quota) aren't captured; bucket settings
  remain part of acquire/spec. To copy into a new bucket, pass `snapshotId`
  to acquire; clearing a new empty bucket needs no action. Both restore modes
  use the same implementation. `kailash.plugin.minio.snapshot-max-bytes`
  defaults to 512 MB including metadata and tags; exceeding it fails instead
  of truncating the payload. See [Snapshots](../concepts/snapshots.md).
- **Release** empties and deletes the bucket, then rewrites the group policy
  without it; the last slot of a group also deletes the group user and
  policy — nothing is left behind on the instance.
- **Capacity**: the per-instance bucket ceiling defaults to 100 (driver
  guardrail `kailash.plugin.minio.max-capacity`).
