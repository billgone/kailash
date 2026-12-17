# kailash-plugin-es

The elasticsearch plugin (category = `elasticsearch`): a shared ES instance + random-name index + credential group (role/user) isolation — the "random name + privilege-scoped credential group" paradigm. One slot = the `kg-<group-hex>-<suffix>` index namespace + dedicated user credentials (the role is granted privileges on the group wildcard `kg-<group-hex>-*`).

## SlotSpec.precreateResource behavior (this plugin)

| Value | Behavior |
|---|---|
| Absent (null) | **Creates the index only when `indexConfig` is present** (DELETE old + CREATE new, with the structure from `indexConfig`); without `indexConfig` nothing is created — a bare index requires an explicit `true` |
| Explicit `true` | Creates the index; without `indexConfig` it creates a **bare index** (dynamic mapping, see the warning below); without `indexSuffix` → 400 (no name to materialize) |
| Explicit `false` | Does not create the index (delivers credentials only); a later provision that fills a seed **materializes idempotently** (see "Lifecycle of an unmaterialized slot" below) |

One-line decision rule: **an explicit true/false is the consumer's call; absent = materialize only when `indexConfig` is present**. Naming (choosing a name via `indexSuffix`) and materialization (whether an index is created) are two orthogonal axes. Credentials (role/user) are created under every valid combination — the credentials are the slot's core deliverable; privileges are granted on the `kg-<group-hex>-*` wildcard, regardless of whether any specific index exists.

### Contract matrix (ten rows, evaluated row by row at acquire)

| # | precreateResource | indexSuffix | indexConfig | seed | acquire behavior | resourceName returned |
|---|---|---|---|---|---|---|
| 1 | absent (null) | present | present | any | DELETE+CREATE with indexConfig | `kg-<hex>-<suffix>` |
| 2 | absent (null) | present | absent | empty | **not created** (a bare index requires explicit true) | `kg-<hex>-<suffix>` (naming anchor) |
| 3 | absent (null) | absent | absent | absent | **not created** (pure namespace) | `kg-<hex>-` (the prefix itself, including the trailing hyphen) |
| 4 | true | present | present | any | DELETE+CREATE with indexConfig | `kg-<hex>-<suffix>` |
| 5 | true | present | absent | any | DELETE+CREATE **bare index** (see the warning) | `kg-<hex>-<suffix>` |
| 6 | true | absent | — | — | **400** INVALID_ARGUMENT (creating an unnamed resource) | — |
| 7 | false | present | any | empty/present | **not created**; a provision that fills a seed **materializes idempotently** (see below) | `kg-<hex>-<suffix>` (naming anchor) |
| 8 | false | absent | absent | absent | **not created** (pure namespace; the qc e2e shape) | `kg-<hex>-` |
| 9 | any | absent | present | — | **400** (the structure belongs to a named index) | — |
| 10 | any | absent | — | non-empty | **400** (the seed belongs to a named index) | — |

Additional notes:

- Row 2 is a behavior change effective 2026-09-16: previously "suffix present, no indexConfig" created a bare index (the probe placeholder index in qc e2e had this shape); after the change, nothing is created by default.
- Collision scanning (a 400 when the same group and same suffix collide on a name) runs only when the suffix is non-empty; a pure-namespace slot's resourceName is the prefix itself, so no collision is possible.
- All 400s are fail-fast rejections (no fallback, never silently ignored).

### Bare-index warning (row 5)

`precreateResource=true` without `indexConfig` creates a **dynamic-mapping bare index**: field types are guessed from the first write (e.g. `status` gets mapped as `text`), after which a term filter (`term status=PUBLISHED`) never matches the analyzed lowercase tokens — **retrieval silently returns empty, with no error at all**. This is exactly the shape of the all-empty-retrieval incident after the qc e2e merge on 2026-09-16. If you need a custom structure, carry `indexConfig`; if you only need a namespace + credentials, use the no-suffix shape (next section) or an explicit `false`.

Note: a provision that materializes a first fill of a non-empty seed also creates a bare index when there is no `indexConfig` (see "Lifecycle of an unmaterialized slot" below — the "explicit true bare creation" warning above applies to that path as well).

### No-suffix pure-namespace usage (rows 3/8)

Omitting `indexSuffix` (and carrying no `indexConfig`/`seed`/`true`) = a pure-namespace slot: kailash creates only the user/role credentials and no index at all, and acquire returns `resourceName = kg-<group-hex>-` (the prefix itself, including the trailing hyphen). Index creation, structure, and lifecycle are entirely the consumer's responsibility — with the `kg-<group-hex>-*` privilege wildcard, any index the consumer creates under that prefix lies within the slot's privilege boundary. qc e2e uses this shape (the app itself PUTs templates and creates the real indexes at startup):

```json
{
  "spec": {
    "category": "elasticsearch",
    "precreateResource": false,
    "callerApp": "qc-e2e",
    "callerRun": "<run-id>"
  }
}
```

### Lifecycle of an unmaterialized slot (false / absent without indexConfig)

- **provision**: when the seed is non-empty, materialize idempotently first (skip if the index already exists; create per `indexConfig` if not; bare-create without `indexConfig`), then fill the data + refresh; an empty seed stays a no-op.
- **snapshot**: when the index does not exist (an `index_not_found`-type error) → an empty snapshot (a normal ref, docs=0, no error); other errors fail as usual.
- **restore**: non-empty suffix → behavior unchanged (DELETE+CREATE with `indexConfig` + refill); empty suffix → no-op with a warn log trail (kailash has no owned index to restore; the consumer self-manages).
- **return/deprovision**: delete by the exact resourceName (idempotent; a 404 when the index does not exist is safely skipped) — a named slot deletes its own index; a pure-namespace slot's resourceName=`kg-<group-hex>-` is the prefix itself, not a real index, and is always an idempotent 404 skip; **indexes the consumer created under the prefix are outside kailash's cleanup scope** (the old design did not clean them either — existing semantics).

### spec field notes

The semantics of `indexSuffix` (nullable = pure namespace), `indexConfig` (an inline create-index body; the default materialization rule = create only when it is present), `seed` (the documents provision fills in), and `templates` (a declarative list of index templates installed by kailash on the consumer's behalf: `name` is the template-name suffix with the final name = `kg-<group-hex>-<name>`; every `index_patterns` entry in the `body` must start with this group's prefix `kg-<group-hex>-`, and since the group hex is derived randomly at acquire time you may write the `{GROUP_PREFIX}` placeholder) are documented in the sdk javadoc: `com.wxcount.kailash.plugin.es.EsSlotSpec` (kailash-plugin-es-sdk). For common fields (`precreateResource` / `requestedCredentials` / `version` / `timeoutSeconds`) see the base class `com.wxcount.kailash.sdk.dto.SlotSpec`.
