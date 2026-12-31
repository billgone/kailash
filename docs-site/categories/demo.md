---
tags: [category]
---

# Demo

You don't need a database container just to try the slot lifecycle or start
writing a plugin. `demo` stores strings in the driver process's memory, with
no network resource or credentials. You can exercise acquire, provision,
snapshot, restore, and release, then read its source for minimal implementations
of the `SlotDriver` methods.

## Spec fields

Category-specific fields of `DemoSlotSpec`:

| Field | Type | Required | Default | Meaning |
| --- | --- | --- | --- | --- |
| `label` | string | no | `null` | A free-form label carried in the spec. The driver does not act on it — it exists to demonstrate what a category-specific pass-through field looks like. |
| `seed` | object | no | empty | String entries appended to the slot's in-memory list at provision; see [Seed fields](#seed-fields). |

Demo still needs `callerApp`, `callerRun`, and `timeoutSeconds` to identify
the test and its lifetime, just like other resources. See
[Specs & Credentials](../concepts/specs-credentials.md). These options are not
supported here:

- `requestedCredentials` — **not supported**: any non-null value is a
  fail-fast `400`. An in-memory list has no credentials, so there is no
  sharing model.
- `precreateResource` — **not supported**: there is no resource entity to
  create (the "resource" is a few in-memory entries), so *any* non-null value
  (`true` or `false`) is a `400`. The default (`null`) is the only accepted
  value.
- `version` — the driver declares no version patterns, so `version` must be
  `null`; any value is a `400`.

## Seed fields

`DemoSeedSpec` — the `seed` object:

| Field | Type | Required | Default | Meaning |
| --- | --- | --- | --- | --- |
| `entries` | string[] | no | `[]` | String entries appended to the slot's in-memory list at provision, in order. A `null` element is rejected with an index-bearing error. |

## Credentials and connecting

The acquire response carries:

- `resourceName` — `demo-<slotId>` — a placeholder; there is no real resource
  to name.
- `connection` — all base fields (`scheme`/`host`/`port`) are `null` — there
  is no network resource behind the slot.
- `urls` — an empty object; there is nothing to connect to.
- `credentials` — `null`.
- `status`, `expiresAt` — the usual slot bookkeeping; TTL and timeout
  reclamation work exactly like any other category.

There's no separate database or broker connection to open. Try the lifecycle
API directly: acquire, load a seed, snapshot and restore, probe, then release.

## Minimal example

Give the slot a label and two strings. After the seed in the acquire request
loads successfully, the slot is returned at `PROVISIONED`:

The Kailash API curl examples require `curl` and `jq`. Replace `<user>` and `<password>` with your Kailash account credentials. The token is valid for 12 hours; log in again after it expires.

```bash
TOKEN=$(curl -sS -X POST http://<your-host>:48080/api/auth/login \
  -H 'Content-Type: application/json' \
  -d '{"username":"<user>","password":"<password>"}' | jq -r .token)

curl -sS -H "Authorization: Bearer $TOKEN" -X POST http://<your-host>:48080/api/slots \
  -H 'Content-Type: application/json' \
  --data @- <<'JSON'
{"spec":{"category":"demo","label":"hello","callerApp":"my-suite","callerRun":"run-001","timeoutSeconds":900,
 "seed":{"entries":["alpha","beta"]}}}
JSON
```

Response `200` (values abbreviated):

```json
{
  "slotId": "slot-V1StGXR8-Z5jdHi6B-myT",
  "category": "demo",
  "resourceName": "demo-slot-V1StGXR8-Z5jdHi6B-myT",
  "connection": { "category": "demo", "scheme": null, "host": null, "port": null },
  "urls": {},
  "credentials": null,
  "status": "PROVISIONED",
  "expiresAt": "2027-01-01T12:15:00Z"
}
```

Exercise the lifecycle — snapshot, restore, delete, release:

```bash
# capture the current entries
curl -sS -H "Authorization: Bearer $TOKEN" -X POST \
  http://<your-host>:48080/api/slots/slot-V1StGXR8-Z5jdHi6B-myT/snapshot

# roll the entries back to the snapshot
curl -sS -H "Authorization: Bearer $TOKEN" -X POST \
  http://<your-host>:48080/api/snapshots/snap-k7Fj3KcYx0mQ9pL2wN8aB/restore

# delete the snapshot (default snapshots are deleted with their source slot;
# set autoDeleteOnRelease:false to keep one across release)
curl -sS -H "Authorization: Bearer $TOKEN" -X DELETE \
  http://<your-host>:48080/api/snapshots/snap-k7Fj3KcYx0mQ9pL2wN8aB

# release the slot
curl -sS -H "Authorization: Bearer $TOKEN" -X DELETE \
  'http://<your-host>:48080/api/slots/slot-V1StGXR8-Z5jdHi6B-myT'
```

## Notes

- **Instance-mode is the operative form** (agent-only topology): every
  acquire places on a registered instance, demo included — acquiring demo
  with no declared instance answers `503 SLOT-1010`. Run the agent's demo
  driver with `kailash.plugin.demo.instance-mode=true` and declare one demo
  instance in its `agent.yml` (the full reference stack declares `demo-1`,
  `capacity: 1` — the endpoint only serves the instance-level TCP health
  probe; there is no container behind it). With the driver's `maxCapacity()=1`
  semantics, one declared instance means exclusive-mode capacity control
  without any container — that is what the switch exists to verify.
- **Disabled by default**: the product ships demo disabled
  (`kailash.plugin.demo.enabled` defaults to `false`); the repository's
  reference Compose stack explicitly enables it. For your own deployment,
  enable it at deploy time (`kailash.plugin.demo.enabled=true`) or
  hot-switch it with `POST /api/categories/demo/enable` (ROOT — see
  [Auth & Ownership](../concepts/auth-ownership.md)); acquiring while
  disabled fails with `400 SLOT-1008` (`CATEGORY_DISABLED`).
- **Data and snapshots are in the driver process's memory**: snapshot
  deep-copies entries into an in-memory map. A separate agent's restart loses
  them; with an embedded agent, a Kailash process restart loses them.
  Restarting only the separate control plane does not clear agent memory.
  Restoring a ref no longer held by the driver returns `400`
  (`snapshot does not exist`). See [Snapshots](../concepts/snapshots.md).
- **Probe results**: the slot health probe always returns `UP`, logs return an
  empty page, and stats report the current entry count.
- **Release clears the entries.** Repeated cleanup succeeds, and TTL
  reclamation uses the same cleanup operation.
