---
tags: [category]
---

# Hatchet

Give each Hatchet worker test its own tenant instead of mixing workflows and
runs from different tests. Acquiring a `hatchet` slot creates the tenant and
returns its scoped API token, gRPC address, and REST management URL. Your worker
then registers workflow definitions as usual; your code owns those definitions,
not Kailash.

## Spec fields

No category-specific spec fields are needed: use `{"category": "hatchet"}`
with the required base fields. There is no `seed`, because workers register
the workflow definitions. The server generates the tenant slug
`kailash-slot-<slotId>`; clients cannot choose it.

The base spec fields apply: `callerApp`, `callerRun` and `timeoutSeconds` are
required everywhere — see
[Specs & Credentials](../concepts/specs-credentials.md). The three optional
engine-wide fields are restricted here:

- `requestedCredentials` — **not supported**: any non-null value is a
  fail-fast `400`. Every hatchet slot is its own tenant with its own token;
  there is no sharing model.
- `precreateResource` — the tenant is always created at acquire (`null` and
  `true` are equivalent — the tenant is what your application consumes
  directly); explicit `false` is rejected with `400`.
- `version` — the driver declares no version patterns, so `version` must be
  `null`; any value is a `400`.

## Credentials and connecting

The acquire response carries:

- `resourceName` — the tenant UUID (not the slug).
- `connection` — the structured connection: `host`/`port` with `scheme` left
  `null` — a bare gRPC address has no URL scheme — plus `managementUrl` (the
  REST address, e.g. `http://<your-host>:48888`; `null` when no management URL
  is configured for the instance). Read the REST and gRPC addresses separately;
  do not derive one from the other.
- `urls` — `grpc`: the bare `host:port` — the category's only key, and there
  is no `Auth` variant (the token is a credential option, not URL material):

  ```text
  <your-host>:47077
  ```
- `credentials` — `token` only (`username`/`password` are `null`): a
  tenant-scoped token minted at acquire.
- `status`, `expiresAt` — the usual slot bookkeeping.

Two ways in:

- **Workers and SDK clients** connect to `urls.grpc` (gRPC) with the token —
  the standard Hatchet env vars `HATCHET_CLIENT_HOST_PORT` and
  `HATCHET_CLIENT_TOKEN` are all they need.
- **REST calls** go to `connection.managementUrl` with
  `Authorization: Bearer <token>`. Tenant-scoped endpoints carry the tenant
  id in the path (`/api/v1/tenants/{tenant}/...`) — the tenant id is
  `resourceName`.

## Minimal example

The Kailash API curl examples require `curl` and `jq`. Replace `<user>` and `<password>` with your Kailash account credentials. The token is valid for 12 hours; log in again after it expires.

```bash
TOKEN=$(curl -sS -X POST http://<your-host>:48080/api/auth/login \
  -H 'Content-Type: application/json' \
  -d '{"username":"<user>","password":"<password>"}' | jq -r .token)

curl -sS -H "Authorization: Bearer $TOKEN" -X POST http://<your-host>:48080/api/slots \
  -H 'Content-Type: application/json' \
  --data @- <<'JSON'
{"spec":{"category":"hatchet","callerApp":"my-suite","callerRun":"run-001","timeoutSeconds":900}}
JSON
```

Response `200` (values abbreviated):

```json
{
  "slotId": "slot-V1StGXR8-Z5jdHi6B-myT",
  "category": "hatchet",
  "resourceName": "7f3d9c2e-1a2b-4c5d-8e9f-0a1b2c3d4e5f",
  "connection": {
    "category": "hatchet", "scheme": null,
    "host": "<your-host>", "port": 47077,
    "managementUrl": "http://<your-host>:48888"
  },
  "urls": { "grpc": "<your-host>:47077" },
  "credentials": { "token": "..." },
  "status": "ALLOCATED",
  "expiresAt": "2027-01-01T12:15:00Z"
}
```

Use it with any Hatchet SDK:

```bash
export HATCHET_CLIENT_HOST_PORT='<your-host>:47077'
export HATCHET_CLIENT_TOKEN='<token>'
# register workers and trigger workflows as usual — everything lands in your tenant
```

Release when done — token records are revoked and the tenant is soft-deleted,
immediately freeing its slug:

```bash
curl -sS -H "Authorization: Bearer $TOKEN" -X DELETE \
  'http://<your-host>:48080/api/slots/slot-V1StGXR8-Z5jdHi6B-myT'
```

## Snapshots and restore

Take a snapshot when you need to reset the same tenant, but don't treat it as
a copy of tenant data. It records identifiers for named entities such as crons,
scheduled runs, and rate limits. Restore cancels unfinished runs and removes
entities created after the snapshot, leaving baseline entities in place. Run
history remains append-only. See [Snapshots](../concepts/snapshots.md) for the
shared API.

Hatchet snapshots store entity identifiers, not the full definitions needed
to recreate a tenant. **Template distribution is not supported**: acquire with
a Hatchet `snapshotId` returns `501 SLOT-1020`
(`kailash.snapshot.template_distribution_unsupported`) rather than creating
a new tenant without the snapshot's contents.

## Notes

- **Deprovision is a single path**: release revokes the tenant's token records,
  then soft-deletes the tenant through the engine's
  `DELETE /api/v1/tenants/{tenant}` API — the slug is freed for reuse
  immediately. A reap job deletes the physical data after a grace period.
  Already-issued JWTs may still be accepted by individual read endpoints, so
  release must not be treated as immediate token invalidation.
- **Scheduling is initialized during acquire**: after the tenant is created,
  acquire completes its scheduling setup.
- **Capacity**: the per-instance tenant ceiling defaults to 20 (driver
  guardrail `kailash.plugin.hatchet.max-capacity`).
