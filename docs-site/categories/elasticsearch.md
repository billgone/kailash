---
tags: [category]
---

# Elasticsearch

For search tests, let Kailash create the index or acquire credentials and let
your application create it. An `elasticsearch` slot's user can access indices
matching `kg-<grouphex>-*`, whoever created them. Decide which setup you need
before filling `indexSuffix`, `indexConfig`, and the seed. The
[contract matrix](#the-contract-matrix) shows how the combinations behave.

## Spec fields

Category-specific fields of `EsSlotSpec`:

| Field | Type | Required | Default | Meaning |
| --- | --- | --- | --- | --- |
| `indexSuffix` | string | no | `null` | Suffix for the index name; the full name is `kg-<8hex>-<suffix>` (hyphen variant; `<8hex>` = 8 random hexadecimal characters, derived by kailash). **`null` means a namespace-only slot**: credentials are created but no index at all, and `resourceName` returns the bare prefix `kg-<8hex>-`. `indexSuffix` determines the name; creation also depends on `precreateResource`, `indexConfig`, and `seed`, as shown below. Non-blank values are whitelist-validated: lowercase letters/digits/hyphens/underscores, 1–243 chars, not starting with `-`/`_`. |
| `indexConfig` | object | no | `null` | Inline create-index body (any JSON: `settings` / `mappings` / `aliases`; `{}` means server defaults). Requires `indexSuffix` — `400` otherwise. By default, providing this field creates the index. `null` with explicit `precreateResource: true` creates an index without explicit mappings, using dynamic mapping; see [Notes](#notes). |
| `seed` | object | no | empty | Documents indexed at provision; see [Seed fields](#seed-fields). |
| `templates` | object[] | no | `null` (= none) | Declarative index templates, installed **by kailash on your behalf** — each item is `{name, body}`: `name` is a suffix (same whitelist as `indexSuffix`) and the final template name is `kg-<8hex>-<name>` (kailash prepends the group prefix); `body` is the index-template JSON string and must contain a non-empty `index_patterns` array whose every entry starts with `kg-<8hex>-`. Validation is fail-fast — invalid name, non-JSON body or a cross-group pattern is a `400`. The group hex is random at acquire time, so `body` may contain the literal placeholder `{GROUP_PREFIX}` anywhere — kailash replaces it with the real group prefix before validation and installs the replaced body (a body without the placeholder must start its entries literally with `kg-<8hex>-`). The slot user gets **no cluster privileges at all** (a direct template `PUT` with slot credentials is `403`); templates installed under the group prefix are swept automatically when the group empties. See [Notes](#notes). |

The base spec fields apply as well: `callerApp`, `callerRun` and
`timeoutSeconds` are required everywhere; the optional engine-wide fields
`requestedCredentials`, `precreateResource` and `version` behave as described
in [Specs & Credentials](../concepts/specs-credentials.md). Elasticsearch
notes on those three:

- `requestedCredentials` — supported. Slots in one credential group share one
  user and one role, and with them one index prefix.
- `precreateResource` — the driver default (`null`) is **"create the index
  only if `indexConfig` is given"**. Explicit `true` / `false` override it;
  the full matrix is below.
- `version` — the driver declares `["9.*"]`; `null` means no version filter.

## The contract matrix

`indexSuffix` determines the index name. Whether the index is created also
depends on `precreateResource`, `indexConfig`, and `seed`. Acquire handles the
combinations below and returns `400` for unsupported combinations rather than
ignoring fields:

| # | `precreateResource` | `indexSuffix` | `indexConfig` | `seed` | Acquire behavior | `resourceName` returned |
| --- | --- | --- | --- | --- | --- | --- |
| 1 | `null` | given | given | any | created with `indexConfig` (create-if-absent) | `kg-<hex>-<suffix>` |
| 2 | `null` | given | absent | empty | **not created** (use explicit `true` for a bare index) | `kg-<hex>-<suffix>` (naming anchor) |
| 3 | `null` | absent | absent | absent | **not created** (pure namespace) | `kg-<hex>-` (the prefix itself, trailing hyphen included) |
| 4 | `true` | given | given | any | created with `indexConfig` (create-if-absent) | `kg-<hex>-<suffix>` |
| 5 | `true` | given | absent | any | creates a **bare index** (see [Notes](#notes)) | `kg-<hex>-<suffix>` |
| 6 | `true` | absent | — | — | **400** (cannot create a nameless resource) | — |
| 7 | `false` | given | any | empty / given | `false` suppresses only the bare creation: with `indexConfig` given or a non-empty `seed` the index is still created (create-if-absent), exactly like rows 1/4; with neither, **not created** | `kg-<hex>-<suffix>` (naming anchor) |
| 8 | `false` | absent | absent | absent | **not created** (pure namespace) | `kg-<hex>-` |
| 9 | any | absent | given | — | **400** (a structure belongs to a named index) | — |
| 10 | any | absent | — | non-empty | **400** (a seed belongs to a named index) | — |

Every supported combination creates the user and role. The role grants access
to `kg-<grouphex>-*`, whether or not a concrete index has been created.

Even when acquire leaves the index uncreated (rows 2, 3, 7, 8), you can
continue using the slot:

- **provision** — a non-empty seed materializes the index first (skipped if
  it already exists; built from `indexConfig`, else bare), then indexes the
  documents and refreshes. An empty seed is a no-op.
- **snapshot** — a missing index yields an empty snapshot (a valid reference,
  zero documents, no error).
- **restore** — with a suffix, the index is deleted and recreated **from the
  snapshot's mappings and settings**, then the documents are re-indexed;
  without a suffix it is a no-op — kailash owns no index to restore into.
- **release** — deletes the index named by `resourceName` (idempotent). For
  a namespace-only slot that name is the bare prefix, so no single index is
  selected. When the **last member of the group** is released, kailash deletes
  every index matching the group prefix `kg-<hex>-*`, including indices you
  created yourself, and removes the shared user, role and group templates.

## Seed fields

`EsSeedSpec` — the `seed` object:

| Field | Type | Required | Default | Meaning |
| --- | --- | --- | --- | --- |
| `seedDocs` | object[] | no | `[]` | Documents (arbitrary field maps) indexed into the index at provision, followed by a refresh. |

## Credentials and connecting

The acquire response carries:

- `resourceName` — the full index name `kg-a1b2c3d4-docs`, or the bare prefix
  `kg-a1b2c3d4-` for a namespace-only slot.
- `connection` — the structured connection: `scheme: http` and `host`/`port`
  (the cluster address). Read fields from here when your client cannot use a
  ready-made URL.
- `urls` — `http`: the cluster base URL — the category's only key, and there
  is no `Auth` variant (ES clients take credentials as basic auth options,
  not in the URL):

  ```text
  http://<your-host>:49200
  ```
- `credentials` — `username` + `password` of the slot user. For an
  auto-derived standalone slot these are `ku_<8hex>` and its generated password,
  the backing role is `kr_<8hex>`, and the index prefix is `kg-<8hex>-*`: the
  same hex appears in all three names. For a shared group the username is your
  group username (for example `alice`), the role is `kr_alice`, and the index
  prefix uses the group's separate hex (`kg-deadbeef-*`); that hex is not part
  of the user or role name.
- `status`, `expiresAt` — the usual slot bookkeeping.

Talk to the cluster over plain HTTP with basic auth.

## Minimal example

Start with an index that has explicit field mappings and one seed document.
Once both steps succeed, acquire returns `PROVISIONED`:

The Kailash API curl examples require `curl` and `jq`. Replace `<user>` and `<password>` with your Kailash account credentials. The token is valid for 12 hours; log in again after it expires.

```bash
TOKEN=$(curl -sS -X POST http://<your-host>:48080/api/auth/login \
  -H 'Content-Type: application/json' \
  -d '{"username":"<user>","password":"<password>"}' | jq -r .token)

curl -sS -H "Authorization: Bearer $TOKEN" -X POST http://<your-host>:48080/api/slots \
  -H 'Content-Type: application/json' \
  --data @- <<'JSON'
{"spec":{"category":"elasticsearch","indexSuffix":"docs","callerApp":"my-suite","callerRun":"run-001","timeoutSeconds":900,
 "indexConfig":{"mappings":{"properties":{"title":{"type":"text"},"status":{"type":"keyword"}}}},
 "seed":{"seedDocs":[{"title":"hello kailash","status":"PUBLISHED"}]}}}
JSON
```

Response `200` (values abbreviated):

```json
{
  "slotId": "slot-V1StGXR8-Z5jdHi6B-myT",
  "category": "elasticsearch",
  "resourceName": "kg-a1b2c3d4-docs",
  "connection": {
    "category": "elasticsearch", "scheme": "http",
    "host": "<your-host>", "port": 49200
  },
  "urls": { "http": "http://<your-host>:49200" },
  "credentials": { "username": "ku_a1b2c3d4", "password": "..." },
  "status": "PROVISIONED",
  "expiresAt": "2027-01-01T12:15:00Z"
}
```

Search with the slot credentials:

```bash
curl -sS -u ku_a1b2c3d4:<password> \
  'http://<your-host>:49200/kg-a1b2c3d4-docs/_search?q=status:PUBLISHED'
```

A namespace-only slot (create your own indices under the prefix later):

```json
{"spec":{"category":"elasticsearch","precreateResource":false,"callerApp":"my-suite","callerRun":"run-002","timeoutSeconds":900}}
```

## Notes

- **Behavior without explicit mappings** (matrix row 5 and provision creating
  an index for a seed without `indexConfig`): the index is created with
  dynamic mapping, so field types are guessed from the first document — a
  `status` field becomes `text`, and a `term status=PUBLISHED` filter then
  never matches the analyzed lowercase tokens: **searches silently return
  empty, with no error**. If you need a defined structure, always send
  `indexConfig`; if you only need the namespace, use the no-suffix form or
  explicit `precreateResource: false`.
- **Declarative templates**: index templates are installed by kailash, not by
  you. Declare them in `templates` (see the spec table); kailash validates each
  declaration (name whitelist, group-prefix `index_patterns`, JSON body) and
  installs it with an **admin connection** — `PUT /_index_template/kg-<hex>-<name>`
  — at acquire/provision. The slot user holds **zero cluster privileges**: a
  direct template `PUT` with slot credentials fails with `403`, because ES
  cannot scope `manage_index_templates` to a name prefix. When the credential
  group empties, templates installed under the group prefix are swept
  automatically (leftovers outside the prefix are skipped with a warning).
  The group hex is random at acquire time, so `body` may use the literal
  placeholder `{GROUP_PREFIX}` anywhere — kailash replaces it with the real
  group prefix before validating and installing, so you can declare
  group-matching templates before you know the hex (without the placeholder,
  entries must start with `kg-<hex>-` literally).
- **Migrating from `templatePrivilege`**: that flag was removed. Code that
  used `templatePrivilege: true` to install templates with slot credentials
  gets `403` after upgrading — declare the templates in `templates` instead
  (the `{GROUP_PREFIX}` placeholder lets you write the group prefix before
  the random hex exists).
- **Snapshots** capture the index's documents (and, since the payload is
  self-contained, its structure) — not credentials. A missing index snapshots
  as empty. Documents are exported through a PIT (point-in-time) view with
  `search_after` paging, so any document count exports in full. Payload capped
  at `kailash.plugin.elasticsearch.snapshot-max-bytes` (default 512 MB) —
  over-limit snapshots fail fast instead of being silently truncated. Restores
  — same-slot rollback and cross-slot distribution alike — recreate the index
  with the snapshot's own mappings and settings (ES-internal settings the
  cluster would reject are filtered out); previously the create-index call
  always failed on those settings, the failure was ignored, and the index fell
  back to dynamic mapping and default settings — keyword fields silently
  became `text`, aggregations returned 400, replica counts were lost. A
  failing index creation now fails the restore with an explicit error.
  Restores never recreate aliases from the payload (aliases belong to the
  consumer, not the snapshot). See [Snapshots](../concepts/snapshots.md).
- Suffix collision scan runs only when a suffix is given: two slots of the
  same group with the same suffix collide with `400`; namespace-only slots
  have nothing to collide on.
