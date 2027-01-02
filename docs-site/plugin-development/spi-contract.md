---
tags: [plugin-dev]
---

# SPI Contract

When writing a plugin, you'll often need to check request fields, execution
credentials, and who cleans up after failure. Two interfaces define that work:
`SpecModule` in the sdk declares types and translators; `SlotDriver` executes
operations. The sections below follow the implementation order.

`SpecModule` is a metadata object, not its registration file. The sdk jar's
ServiceLoader file names the implementation for host discovery. See
[Anatomy](anatomy.md) for module layout and [Packaging & Loading](packaging-loading.md)
for installation.

Two SPI surfaces, two discovery channels — they are deliberately different:

| Surface | Jar | Discovered via | Registers |
|---|---|---|---|
| `SpecModule` | sdk | `ServiceLoader` (`META-INF/services/...`) | spec classes + translators + docs |
| `SlotDriver` bean | driver | Spring Boot auto-configuration (`AutoConfiguration.imports`) | behavior |

## The two-phase request model

First separate resource management from execution of slot content. The two
request types express that division, **but do not enforce permission isolation
at compile time**. Your trusted driver still validates inputs and chooses the
correct identity for each operation:

- `ShellRequest` supports management operations such as `acquire`, `deprovision`,
  `snapshot`, `restoreSameNamespace(ShellRequest, ref)`, and `probeLogs`.
  Its `ShellSpec spec` describes resource-creation parameters. A separate
  `consumerSpec` field carries the full consumer spec for dispatch and transport;
  its presence does not permit executing consumer SQL or documents as admin.
  `credentialGroupId == null` selects a derived group and makes no credential-group
  membership calls. Only a non-null id enables `CredentialGroupMembership`.
  `credentialGroupId` and `slotId` are independent identifiers: neither can be
  derived from the other. The 5-, 6-, and 7-argument constructors keep their
  existing parameters and default `credentialGroupId` to `null`; the canonical
  8-argument constructor adds it after `tenantId`. For a shared group with
  `tenantId == null`, use the 8-argument constructor with both values explicit.
- `SeedRequest` + `SeedPayload` supports `provision` and the slot restore step.
  Consumer content executes with `slotCredentials`. `SeedRequest.instance` can
  also contain a full instance handle for validated administrative work on the
  consumer's behalf. For example, Elasticsearch validates index templates before
  installing them over an admin connection, while index configuration and
  documents use the slot connection.

The agent fills the full `InstanceHandle` from its local instance catalog.
Admin credentials remain on the agent: the control plane does not hold them,
and consumer REST responses do not expose them. The request types document
responsibilities; safety still relies on trusted drivers following validation
and execution-identity rules.

## DTOs: `SlotSpec` / `SeedSpec`

```java
@JsonTypeName("yourcat")               // single source of the discriminator —
                                       // engine registration and consumer
                                       // spec.category both read it from here
public class YourSlotSpec extends SlotSpec {

  @Override public String category() { return "yourcat"; }

  @Override public String resourceName(String slotId) {
    return "yourcat-" + slotId;        // initial resource name; acquire may
  }                                    // override via AcquireResult.resourceName

  // your parameter fields (with getters Jackson can see) + seed sub-spec:
  @Override public YourSeedSpec seed() { return seed; }   // null = no seed
}

@JsonTypeName("yourcat")               // the seed discriminator may share the
public class YourSeedSpec extends SeedSpec {   // slot's name (defaultImpl)
  // your seed fields (e.g. seedSql / entries / documents)
}
```

`SlotSpec` already provides the common fields, so don't redeclare them in each
plugin. Decide which your driver supports. A non-null value for an unsupported
field must return a clear 400 rather than being ignored:

- `requestedCredentials` — join a credential group (optional; see
  [Credential Groups](../guides/credential-groups.md)).
- `precreateResource` — tri-state (`null` = driver default, `true`/`false` =
  consumer override); only meaningful for drivers with a materializable primary
  resource.
- `version` — requested resource version, validated against
  `supportedVersions()` and used as a placement filter
  ([versions](#capability-declarations)).
- `timeoutSeconds` (required), `callerApp`, `callerRun` — audit metadata the
  consumer must fill in; you never read them in the driver.
- `seed()` — the seed sub-spec; `null` means the category has no seed.
- `pool` — optional `{ "empty": Boolean, "initialized": Boolean }`. Each value
  is tri-state: `null` follows server and agent configuration, `false` disables
  that layer for this acquire, and `true` requires it (no silent fallback to the
  synchronous path). Pool selection is excluded from idempotency equivalence.

## `SpecModule` metadata { #the-specmodule-report }

`SpecModule` is pure metadata — "category → spec classes" plus the translation
entry points — with zero container dependencies. The engine discovers it
through **ServiceLoader** and this is the **only** channel: the old
`@Bean SpecModule` wiring was removed; a SpecModule that is not in the
services file does not exist.

```java
public class YourSpecModule implements SpecModule {

  @Override public Class<? extends SlotSpec> slotSpecType() { return YourSlotSpec.class; }

  @Override public Class<? extends ResourceConnection> connectionType() {
    return YourConnection.class;   // the concrete ResourceConnection subclass, @JsonTypeName("yourcat")
  }

  @Override public Map<String, String> urlsOf(ResourceConnection connection, SlotCredentials credentials) {
    // urls computed at the exit from the persisted connection + this call's credentials;
    // delegate to your subclass: return ((YourConnection) connection).deriveUrls(credentials);
    // (assembly/encoding goes through the shared sdk ConnectionUrls utility — never your own encoder)
  }

  @Override public List<GaugeFieldDoc> gaugeFields() {
    // default is List.of(); override to document keys reported in InstanceHealth.gauges
    return List.of();
  }

  @Override public Class<? extends SeedSpec> seedSpecType() { return YourSeedSpec.class; }

  @Override public ShellSpec toShellSpec(SlotSpec spec) {
    // consumer spec → phase-one shell parameters; reject illegal identifiers
    // here (fail-fast at translation time — they never reach the driver)
    return YourSpecTranslator.toShellSpec((YourSlotSpec) spec);
  }

  @Override public SeedPayload toSeedPayload(SlotSpec spec) {
    return YourSpecTranslator.toSeedPayload((YourSlotSpec) spec);  // null = no content
  }

  @Override public String description() { /* one-liner: what this resource is, when to use it */ }
  @Override public String usage()      { /* copy-paste acquire JSON + how to use the credentials */ }
}
```

Registration file inside the **sdk** jar —
`src/main/resources/META-INF/services/com.wxcount.kailash.sdk.spi.SpecModule`,
one fully-qualified class name per line:

```text
com.example.yourplugin.YourSpecModule
```

Contract notes:

- The discriminator name is **not** declared in the SpecModule — the single
  source is the `@JsonTypeName` annotation on the DTO class. The engine builds
  the "discriminator → class" mapping from the annotations when registering
  your classes with the JSON mapper.
- **The connection subclass** (`connectionType()`) is a `ResourceConnection`
  subclass annotated `@JsonTypeName("yourcat")`, carrying the common
  `scheme`/`host`/`port` plus your category's own fields. It is a value
  object: implement `equals`/`hashCode` over the **full** field set
  (`getClass()`-based, comparing the base trio through the getters — the base
  declares neither method). Registering it (engine, agent, and the slot-row
  JSON converter all read `connectionType()`) is what makes `AcquireResult`
  round-trip to your concrete class.
- `urlsOf(connection, credentials)` computes the category's `urls` key set at
  the exit (acquire responses and slot list rows) from the persisted
  connection + that call's credentials — never persisted, never your own
  encoder: the shared `com.wxcount.kailash.sdk.dto.ConnectionUrls` utility
  owns assembly/encoding/masking. Plain keys carry no credentials;
  `Auth`-suffixed keys carry them. A category with no URL (demo) returns an
  empty map.
- `default List<GaugeFieldDoc> gaugeFields()` defaults to `List.of()`.
  Override it to document the keys your driver writes into
  `InstanceHealth.gauges` during instance probing. The `gaugeFields` component
  of `GET /api/categories/{category}` detail comes from this report entry.
- `seedSpecType()` defaults to `null` — categories without seeds (hatchet,
  chrome) keep the default.
- `payloadType()` defaults to `null` — the phase-two payload subclass to
  register on both JSON mappers; categories without a payload carrier keep the
  default.
- `resourceSlotCount()` defaults to `0` — the category's slotted-resource
  domain size. `0` means names are derived randomly; a positive value declares
  positions `[0, n)` and lets the engine pick the smallest free position.
- `requiresBareHttpEndpoint()` defaults to `false`. Override it to `true`
  when this category accepts only a bare `http(s)://host:port` endpoint
  (lowercase scheme, explicit port in 1-65535, no user info, and no
  path/query/fragment beyond a single trailing slash). The
  engine validates the shape during `agent.register`, a JSON-RPC request over
  WebSocket. A validation failure returns an error response carrying
  `httpStatus`, `messageKey` and `message`; the engine closes the connection
  about 5 seconds later. The agent logs the failure at WARN and stops
  registering until restarted after the correction.
  MinIO overrides it to `true`; PostgreSQL JDBC URLs do not need this rule.
- `toSeedPayload(SlotSpec, SeedSpec)` is a second translation entry for the
  standalone provision endpoint: data comes from the request body seed, the
  structural base from the slot's persisted spec. Default `null`; only
  override it if your provision is driven by both.
- `description()` / `usage()` feed the category detail endpoint and the
  `describe_category` MCP tool.

## The `SlotDriver` contract

```java
public class YourSlotDriver implements SlotDriver {

  // --- identity & capacity -------------------------------------------------
  @Override public String categoryId() { return "yourcat"; }   // must equal @JsonTypeName
  @Override public int maxCapacity()   { return 50; }          // per-instance capacity ceiling
  @Override public List<String> supportedVersions() { return List.of(); }  // no version concept

  // --- capability declarations (all abstract — no defaults) --
  @Override public boolean requiresInstances() { return true; }
  @Override public boolean requiresAdminCredentials() { return true; }
  @Override public OptionalInt pickResourceSlot(Collection<String> names) { return OptionalInt.empty(); }
  @Override public InstanceHealth probeInstanceHealth(InstanceHandle h) {
    return InstanceTcpProbe.probe(h.endpoint(), 2000);   // plain TCP probe
  }

  // --- interface defaults --------------------------------------------------
  // supportsAgent: not overridden = "yes, BYOC instances welcome".
  // performsInlineSeedProvision: not overridden = explicit follow-up provision.
  // validateInstanceDeclaration: not overridden = no extra declaration checks.
  // reconcile: not overridden = "this category cannot reconcile" — the default
  //   throws InternalErrorException / sys.illegal_state (500; see below).
  @Override public boolean supportsAgent() { return true; }
  @Override public boolean performsInlineSeedProvision() { return false; }
  @Override public void validateInstanceDeclaration(InstanceHandle instance) { }
  @Override public ReconcileResult reconcile(InstanceHandle instance, Collection<Slot> slots) {
    throw new InternalErrorException(SystemErrorCode.ILLEGAL_STATE, "driver of category '"
        + categoryId() + "' does not support reconcile");
  }

  // --- lifecycle (phase 1: admin) ------------------------------------------
  @Override public AcquireResult acquire(ShellRequest req) { ... }
  @Override public AcquireResult acquireWithSnapshot(
      ShellRequest req, SeedPayload payload, String snapshotRef) {
    return SlotDrivers.acquireWithSnapshotComposition(this, req, payload, snapshotRef);
  }
  @Override public void deprovision(ShellRequest req) { ... }
  @Override public String snapshot(ShellRequest req) { ... }

  // --- lifecycle (phase 2: slot credentials) --------------------------------
  @Override public void provision(SeedRequest req, SeedPayload payload) { ... }

  // --- snapshot restore: same = rollback, cross = template distribution ------
  @Override public void restoreSameNamespace(ShellRequest req, String snapshotRef) { ... }  // admin step
  @Override public void restoreSameNamespace(SeedRequest req, String snapshotRef) {
    // empty = this category's rollback has no slot step
  }
  @Override public void restoreCrossNamespace(ShellRequest req, String snapshotRef) { ... } // admin step
  @Override public void restoreCrossNamespace(SeedRequest req, String snapshotRef) { ... }  // slot step

  // --- probes ----------------------------------------------------------------
  @Override public ProbeResult.HealthProbe probeHealth(Slot slot) { ... }
  @Override public ProbeResult.LogsProbe probeLogs(ShellRequest req, int page, int size, String query) { ... }
  @Override public ProbeResult.StatsProbe probeStats(Slot slot) { ... }
}
```

That is the full contract surface: 25 methods, **20 abstract + five defaults**
(four capability declarations — `supportsAgent()`,
`performsInlineSeedProvision()`, `capabilities()`, `reconcile()` — plus the declaration hook
`validateInstanceDeclaration()`). Every other method is abstract — "this
category has no such step" is declared with an explicit empty method body
(plus a comment saying so), never a silent inherited no-op. The defaults must
also be explicit answers: `supportsAgent()` defaults to `true`,
`performsInlineSeedProvision()` to `false`, `capabilities()` to an empty set,
and `reconcile()` to throwing
`InternalErrorException` (`sys.illegal_state`, 500 — this category declares no
reconcile capability; reconcile has no client-facing surface, so a hit means
the engine's reconcile category list was configured beyond driver capability).
`validateInstanceDeclaration()` defaults to a non-null instance check because that
precondition is universal; it adds no category-specific rules. None of these is a
silent success fallback. Each method is covered below.

### `categoryId()` and `maxCapacity()`

- **`categoryId()` must equal the DTO's `@JsonTypeName`** — otherwise startup
  reconciliation fails fast on the name mismatch
  ([reconciliation](packaging-loading.md#startup-reconciliation)).
- **`maxCapacity()`** is the plugin's documented per-instance capacity ceiling.
  The engine no longer caps declared capacity against it (the check retired
  with the agent-only topology — `capacity ≥ 1` is validated, and capacity
  discipline belongs to whoever writes the `agent.yml` declaration);
  placement still counts against each instance's own declared value
  (pg-1 declares 50, pg-2 may declare 20). First-party drivers
  expose it as a plugin property (env `KAILASH_PLUGIN_<CAT>_MAX_CAPACITY`
  on the agent, default = the original hard-coded value); redis is fixed at
  16 (the database count) and demo at 1 — neither is configurable.

### `acquire(ShellRequest)` — create the resource { #acquire-shellrequest-create-the-shell }

Use the instance admin identity here to remove same-name leftovers, create an
empty resource (index/schema/database/bucket/vhost), and create the slot's role,
user, or policy. Leave consumer SQL and documents to `provision`.

```java
@Override
public AcquireResult acquire(ShellRequest req) {
  // req.slotId() / req.resourceName()  — placeholder resource name (from YourSlotSpec.resourceName)
  // req.credentialGroupId()            — shared group id, or null for a derived group
  // req.spec()                          — ShellSpec (precreateResource, requestedCredentials, version, ...)
  // req.instance()                      — InstanceHandle: endpoint + adminCredentials (engine-resolved)
  ...
  return new AcquireResult(credentials, finalResourceName, connection);
  // connection = your category's full ResourceConnection subclass, built from
  // instance.endpoint() / instance.managementUrl() + the slot's facts
}
```

**`AcquireResult`** has three fields: `credentials` / `resourceName` /
`connection`. The driver owns all three — the connection especially: the
engine never parses instance addresses and knows no category's connection
rules, so every driver constructs the full `ResourceConnection` subclass of
its category (reading `req.instance().endpoint()` and
`req.instance().managementUrl()` as before) and returns it.

- `connection` is a nullable field of this record only for the
  fixture/testing shape (the harness in-memory driver) — a production driver
  always returns its category's full connection. Demo (no network resource)
  still carries a class: all base fields `null`.
- Category-specific facts are fields on the connection subclasses — the
  redis channel prefix, hatchet's management URL, chrome's relay path —
  not separate write-back fields; there is nothing to hand back
  separately.

A database rollback won't remove infrastructure resources already created by
`acquire`. Before throwing, your driver must clean up the partial resources
created by that call. The engine does not write back a failed result.

### `acquireWithSnapshot` — template distribution

When an acquire request carries a `snapshotId`, the engine calls

```java
AcquireResult acquireWithSnapshot(ShellRequest req, SeedPayload payload, String snapshotRef)
```

instead of plain `acquire`. Usually you can delegate to
`SlotDrivers.acquireWithSnapshotComposition(this, req, payload, snapshotRef)`.
It calls **acquire → `restoreCrossNamespace(ShellRequest, ref)` admin step →
`restoreCrossNamespace(SeedRequest, ref)` slot step → `provision(...)` when a
seed is present**. On failure it calls `deprovision` before propagating the error.

The target is a new empty resource, with structure rebuilt by the cross-namespace
restore steps, not the same-namespace rollback methods. If your resource supports
a single clone operation, such as an LVM volume, implement it directly instead
of using the composition helper.

### `provision(SeedRequest, SeedPayload)` — deliver content

Phase two, running as **the slot's own credentials** (`req.slotCredentials()`;
the connection the credentials belong to rides on `req.connection()`): create
structures if the payload carries them (idempotent)
and load the seed. `payload == null` is a no-op (the translator decided there
was nothing to do).

Call-count contract (engine-guaranteed): **at most once per slot**, reachable
only through three mutually exclusive paths —

1. the engine's follow-up `provision` after a bare `acquire`: the driver returns
   the built shell first, the engine persists the real
   `resourceName`/`credentials`/`connection` onto the `ALLOCATING` row, then
   calls `provision` unless the driver declares
   `performsInlineSeedProvision() == true`;
2. the provision endpoint, called by the consumer while the slot is
   `ALLOCATED` (after that the slot is `PROVISIONED`; a repeat call is rejected
   engine-side with 409 `SLOT_STATE_CONFLICT` and never reaches you);
3. the `acquireWithSnapshot` composition: after the snapshot restore completes,
   the composition calls `provision` for the seed increment, and the engine does
   not call it a second time.

### `deprovision(ShellRequest)` — teardown, must be idempotent

Called on release, timeout reclaim, sweeper reconciliation, and provision
failure cleanup. Remove what the slot occupied: most categories drop the
resource itself (schema/database/index/bucket/tenant/browser context);
slotted categories only clear the data and keep the slot reusable (redis
`FLUSHDB`).

**Idempotency contract**: a repeat call against an already-removed or
never-created resource must succeed as a no-op — the engine's failure retries
and the sweeper reconciliation loop will call this repeatedly for slots stuck
in `RELEASING`.

### `snapshot` and the restore pairs

- `snapshot(ShellRequest)` — admin, **pure read**. Returns a snapshot
  reference string; the engine persists it on the snapshot row. On restore the
  engine passes that same string back as `snapshotRef` — the value you receive
  in either restore pair is exactly what `snapshot` returned. A category that
  deliberately does not support snapshots (chrome) throws
  `UnsupportedOperationException` — that is a legitimate contract form, not an
  error.
- Rollback and template distribution are **two separate method pairs**, each
  with an admin step and a slot step:
  - `restoreSameNamespace(ShellRequest, snapshotRef)` — the rollback **admin
    step**: reset the data plane of the slot's own resource with hard-coded
    commands (`TRUNCATE`/`FLUSHDB`/...). No admin step in your category → an
    explicit empty body with a comment.
  - `restoreSameNamespace(SeedRequest, snapshotRef)` — the rollback **slot
    step**: rebuild structures and reload data using the slot credentials.
    Structure definitions come from the snapshot payload itself
    (self-contained). No slot step → an explicit empty body with a comment.
    The engine always calls the admin step first, then the slot step.
  - `restoreCrossNamespace(ShellRequest, snapshotRef)` /
    `restoreCrossNamespace(SeedRequest, snapshotRef)` — the **distribution**
    steps, called only from `acquireWithSnapshot` (see above): fill a freshly
    created empty resource, structure rebuilt from the snapshot payload. A
    category that does not support template distribution (by design, like
    chrome/hatchet — or because support has not landed) throws
    `UnsupportedOperationException`; the engine translates it into a clear
    501 `SLOT-1020` response, so "unsupported" is never disguised as an
    internal error.

### The three probes

All three are read-only, invoked on demand through the probe endpoints.

- `probeHealth(Slot)` — unreachable infrastructure or command errors return an
  unhealthy result. Instance-resolution failures must propagate their project
  exception instead of appearing as ordinary unhealthy results. Probes are
  read-only and do not automatically mark a slot `FAILED`.
- `probeLogs(ShellRequest, page, size, query)` — paged, filterable logs. Most
  first-party implementations return empty or bounded pages; a category
  without logs (chrome) throws `UnsupportedOperationException`.
- `probeStats(Slot)` — document count, size, and extra statistics. Some drivers
  indicate failure with values such as `docCount = -1`; others throw. Both
  must propagate instance-resolution exceptions.

### Capability declarations (all abstract) { #capability-declarations }

Implement all five methods below; none has an interface default. Start with
the minimal values shown and adjust them to the resource's actual capabilities
rather than advertising behavior it doesn't provide:

- **`supportedVersions()`** — the resource version
  patterns you support, e.g. `List.of("8.*", "9.*")`. Empty list = the category
  has no version concept (instances must be declared with a null version,
  specs must not set one). Matching is exact or `N.*` prefix (`"8.*"` matches
  `"8.4"` but not bare `"8"`). This is the reporting source for the registered
  version lists: each agent reads its local driver's list and sends it with
  every instance it declares; the engine validates each acquire's
  `spec.version` against the registered list (400 on mismatch) and placement
  filters candidate instances by it — one category can serve several versions
  through the pool (mysql-8 / mysql-9) without the driver forking internally.
  An acquire whose spec carries no `version` is eligible for every instance.
  The categories endpoint exposes the aggregated list.
- **`requiresInstances()`** — declares whether the category is inherently
  instanceless (demo). Under the agent-only topology the engine no longer
  offers an instanceless execution path — every acquire places on a registered
  instance — so an instanceless-shaped category must run in instance mode
  (demo's `kailash.plugin.demo.instance-mode=true`) with one declared anchor
  instance. Keep the declaration truthful: it documents the category's shape.
  The driver still self-writes the slot's `connection` either way (for demo:
  the all-null-fields subclass — the engine never parses instance addresses).
- **`requiresAdminCredentials()`** — return `false` only if you accept
  unauthenticated instances (redis without a
  password, demo in instance-mode): declaring the instance without
  admin credentials becomes legal and your driver treats `null` as "no auth".
- **`pickResourceSlot(Collection<String> existingResourceNames)`** — pure
  function, called with the resource names already taken on that instance.
  Return an `OptionalInt` naming the free slot to allocate (redis: the db
  index); `OptionalInt.empty()` = your resources are not slotted and names are
  derived randomly. Slotted categories also declare the domain size on their
  `SpecModule` (`resourceSlotCount()`, sdk report) — the engine's placement
  picks the smallest free position via the shared sdk helper
  `SlotDrivers.pickResourceSlot(existingResourceNames, resourceSlotCount)`,
  and your driver's override should delegate to the same helper so both sides
  run one algorithm (redis does).
- **`probeInstanceHealth(InstanceHandle)`** — instance-level health, consumed
  by the registration validation chain and the instances list. Implement your
  driver's real connection path when the endpoint is a URL form (JDBC URL,
  `redis://`) or when "port open" is not "service ready" (precedents: ES
  `GET _cluster/health`, PG `SELECT 1`, redis `PING`). Plain port instances
  use the sdk helper `InstanceTcpProbe.probe(endpoint, 2000)` (the body of the
  former default). This is a different probe from the slot-level
  `probeHealth(Slot)` — instance granularity, not resource granularity.
  Reuse a per-instance cached connection inside the probe rather than dialing
  fresh each time (rebuilding per probe is how connection leaks happen).

### The five defaults { #the-two-defaults-supportsagent-and-reconcile }

Everything above is abstract. The interface carries five defaults: four
capability declarations and one declaration-validation hook. Each default is
an explicit answer, never a silent fallback:

- **`supportsAgent()`** (default `true`) — whether this category accepts
  instances registered through a BYOC data-plane agent. "Not overridden"
  means "yes", so existing drivers are untouched; only categories whose slot
  delivery genuinely cannot work on agent-registered bare instances override
  to `false`. The override is declarative only — the registration gate no
  longer reads it (agent-only topology made `agent.register` the only
  registration channel and the engine image carries no drivers; a `400` at
  the gate would lock out the stack-local agent's legitimate declarations
  too): registration succeeds, and the misdeclared bare instance instead
  fails fast at acquire time, where the driver requires the stack-local
  admin-plane attributes (`CamelliaInstanceAttributes`) a bare agent host
  cannot provide. The proxy-backed redis
  categories override to `false`: their delivery needs the proxy and its
  admin plane, which live in the kailash stack, not on a bare agent host.
- **`performsInlineSeedProvision()`** (default `false`) — bare acquire is
  followed by an explicit `provision` call from the engine. This is the
  universal first-party contract (in-process drivers, the embedded kernel shell,
  and the remote agent dispatcher all run under it). The engine persists the
  acquired real resourceName/credentials/connection onto the ALLOCATING row
  first, then dispatches a separate provision — so a crash during provision
  still leaves a row the sweeper can clean by the real resource name. Override
  to `true` only if your own `acquire` seeds inline; the engine then skips its
  follow-up provision to avoid loading the seed twice.
- **`capabilities()`** (default `Set.of()`) — declares optional resource-pool
  support as `DriverCapability.EMPTY_POOL` / `INITIALIZED_POOL`. PostgreSQL
  currently returns only `EMPTY_POOL`; the initialized layer is reserved but
  not implemented. This declaration uses the word "capability" like
  `performsInlineSeedProvision()`, but means something different: that method
  defines seed call order, not resource-pool support. The engine persists the
  reported names in the instance metadata row; an absent declaration means
  no pool support.
- **`validateInstanceDeclaration(InstanceHandle)`** (default: non-null instance
  check, no category-specific rules) — category-specific validation of an instance
  declaration. The agent calls it locally at startup, before the first register; an
  invalid declaration must throw `BadRequestException` and fail fast, without entering
  the reconnect loop. MinIO overrides it to require a bare `http(s)://host:port`
  endpoint with a lowercase scheme, an explicit port in 1-65535, no user info,
  an empty path or only `/`, and no query or
  fragment. The MinIO driver repeats this check before probing, because the MinIO
  Java client rejects a non-root path during construction.
- **`reconcile(InstanceHandle, Collection<Slot>)`** (default throws
  `InternalErrorException`, `sys.illegal_state`, surfaced as a 500) —
  instance-level reconciliation, run by
  the engine **once at startup plus periodically** (the interval is
  configured server-side). The engine hands you every non-deleted slot row
  bound to that instance; you check the infrastructure side and return the
  facts in a `ReconcileResult`:
  - `missingResourceSlotIds` — live slots whose underlying resource is gone.
    You **report** them; the engine — never the driver — flips those slots
    to `FAILED` with a conditional update (only `ALLOCATED`/`PROVISIONED`
    rows; zero rows affected means the state already changed and the update
    is dropped). Missing credentials are not rebuilt: consumers re-acquire.
  - `deletedRouteSlotIds` / `deletedAclUsernames` — the orphans you actually
    cleaned this round (routes and ACL users that are not in the
    anti-mistaken-delete set, i.e. not among the passed slot rows).
  - `helperUserRestored` — whether you idempotently restored the restricted
    helper account (if your category has one).

  Contract rules: **idempotent** (the engine calls it in a loop — a repeat
  run must find "nothing to do"); **fail-closed on data sources** (if any
  source you reconcile against — a routing control plane, the backend ACL,
  the DB — cannot be read, throw and abort the round; returning a partial
  survivor list would make the engine delete live infrastructure);
  **single-writer** (the engine guarantees reconcile does not interleave
  with acquire/release on the same instance — you may assume exclusive
  write access for the duration); and orphan data cleanup must not touch
  resources a live slot still occupies (e.g. a re-used slot index is left
  for the normal acquire path to clear). Multi-instance kailash ownership
  of one infra is outside this SPI.

CDP relay rewrite policy is no longer declared on `SlotDriver` —
`SlotDriver#cdpRelayHooks()` has been removed. Browser-automation categories
register their rewrite policy through a `CdpRelayHooksProvider` ServiceLoader
registration file inside the **sdk** jar:
`src/main/resources/META-INF/services/com.wxcount.kailash.sdk.relay.CdpRelayHooksProvider`
(implement `category()` / `hooks()`). Categories without a registration get
501 from the relay websocket endpoint; the chrome sdk holds the only
first-party registration (`ChromeCdpRelayHooksProvider`).

## Consuming registered instances

The instance pool is the boundary between drivers and infrastructure:
**instances are stood up and registered by the deployment side; drivers only
consume them.** A plugin jar contains no container lifecycle code at all.

Engine-side semantics you rely on (you don't implement them):

- **Declaration**: the owning agent's `agent.yml` lists the instance
  (`name` / `category` / `version` / `endpoint` / `managementUrl` /
  `admin-username`+`admin-password` / `capacity` / `site` / `attributes`) and
  the agent reports it over its register channel with full-replacement
  semantics. Validation chain (engine-side, connectivity-free): category
  exists → version matches the `supportedVersions` list the agent reported →
  `capacity ≥ 1` → endpoint SSRF guard. Credentials never leave the agent.
  See
  [Instances & Enablement](../administration/instances-and-enablement.md).
- **Placement** (during acquire, before the driver's `acquire` runs): when a
  snapshot records a source instance name, pin placement to that instance.
  An unregistered source returns `404 INSTANCE_NOT_FOUND`; an unhealthy source
  returns `400 INSTANCE_UNREACHABLE`, without switching instances. Then filter
  by snapshot agent ownership; no remaining candidate returns
  `409 SNAPSHOT_AGENT_UNAVAILABLE` (`SLOT-1021`). Credential-group affinity,
  health and version filters, and the remaining instance-selection rules follow.
  A normal acquire with no healthy candidate returns `503 NO_AVAILABLE_INSTANCE`
  without creating a slot record. The chosen instance is bound to the slot, and
  later operations route to it. See
  [Instances & Placement](../concepts/instances-placement.md) for the full rules.

Driver-side conventions:

1. **The agent fills the full instance handle locally.** `req.instance()`
   contains name/category/version/endpoint/managementUrl/**adminCredentials**/
   attributes. The driver builds clients from the endpoint and appropriate
   credentials; admin credentials are not sent to the control plane or exposed
   through consumer REST APIs.
2. **`slot.instance()` is the sanitized descriptor, not a connection target.**
   `InstanceDescriptor` has eleven fields (name/category/version/endpoint/
   managementUrl/healthy/activeSlots/capacity plus the read-only ownership
   fields agentId/tenantId/site) and **no credentials** — use it
   for names and display only. In the slot's outbound view `healthy` is a
   fixed placeholder `true`, `activeSlots` a fixed `0`, and the three
   ownership fields are `null`; live values belong
   to the instances list endpoint.
3. **Slot-level probes resolve through `InstanceCatalog`.** `probeHealth(Slot)`
   and `probeStats(Slot)` receive the sanitized `Slot`, so they resolve the
   real handle themselves: `catalog.require(category, slot.instance().name())`.
   The agent provides the `InstanceCatalog` bean from `agent.yml`; inject it in
   auto-configuration. A missing local declaration makes `require` throw
   `BadRequestException` (`INVALID_ARGUMENT`, 400). Internal state failures,
   such as a missing control-plane binding or host assembly, may instead throw
   `InternalErrorException` (`ILLEGAL_STATE`, 500). Do not swallow these errors
   or convert them into normal probe results; probes do not change slot state.
   `find` returns `Optional`; `list(category)` lists local declarations.
4. **The control plane owns credential-group identity and isolation.** Groups
   are keyed by `(category, instanceName, tenantId, username)`, so the same
   username on different instances or in different tenants denotes different
   groups. The control plane resolves the group row and verifies that the slot
   belongs to it; the driver receives only `req.credentialGroupId()` and
   `req.slotId()` and passes both to `CredentialGroupMembership`. Do not build a
   registry or derive one id from the other. The methods are:
   - `join(credentialGroupId, slotId, requestedPassword)` has two in-progress
     forms. An embedded membership implementation can return a result whose
     decision is `IN_PROGRESS`; the remote implementation converts that result
     into `CredentialGroupInProgressException` (a `ConflictException` with
     `SLOT_TRANSITIONAL`) before returning. `CREATE` makes
     this slot the creator: create the account, then call `confirm`. `REUSE`
     uses the returned account credentials without repeating account creation.
     Both in-progress forms mean another slot is creating or releasing the
     account: perform no DDL, and allow the exception to propagate directly.
     Retry the acquire later.
   - `confirm(credentialGroupId, slotId, actualPassword, groupHex)` seals the
     join after the creator has created the account. Repeating it with the same
     values is idempotent.
   - `leave(credentialGroupId, slotId, accountCreated)` records that this slot no
     longer uses the group. `accountCreated` says whether this call's context
     proves that the account was created on the instance. The returned `last`
     says whether this was the last member that had not left; only then should
     the driver remove the shared account or role. If the group row no longer
     exists, the control plane throws `NotFoundException`. The driver must treat
     that as “the group is already absent and the account is an orphan” and
     perform idempotent final cleanup. This rule applies only to `leave`: a
     missing group during `join` or `confirm` is an internal state error and
     must not be converted into orphan cleanup.
   `memberResourceNames` is a non-null immutable list in both join and leave
   results. It contains the resource names of members that have not left and
   have already written back their real names. `CREATE` and `IN_PROGRESS` join
   results return an empty list; do not use `null` for “none”.
   When `credentialGroupId == null`, the request selects a derived group and the
   driver must not call any membership method. One boundary remains below the
   group ledger: the underlying account name is unique per physical instance, so
   a name already held by another tenant is rejected with
   `400 already exists on the instance` by the driver's instance-level existence
   check rather than overwritten. Semantics:
   [Credential Groups](../guides/credential-groups.md).
5. **Cache clients by the `InstanceHandle` record itself**, not by name. The
   record is a value type over all fields (its compact constructor normalizes
   `attributes = null` to an empty map), so handles built anywhere are equal.
   Re-registering the same name with a new endpoint/credential produces a new
   handle → a new key → the cache rebuilds itself. If you cache by name, a
   stale client keeps serving after re-registration — health probes lie and
   live slots keep hitting the old connection until restart. Size pools with
   `minimumIdle = 0` and a short `idleTimeout` (first-party plugins use 60 s)
   so rotated-out entries actually release connections.

## Spring wiring

The driver bean is wired through Spring Boot auto-configuration (**not**
ServiceLoader — ServiceLoader is only for SpecModule):

```java
@AutoConfiguration
@ConditionalOnClass(name = "com.wxcount.kailash.engine.KailashEngineAutoConfiguration")
public class YourPluginAutoConfiguration {

  @Bean
  YourSlotDriver yourSlotDriver(InstanceCatalog catalog, CredentialGroupMembership membership) {
    return new YourSlotDriver(catalog, membership);
  }
}
```

Registration file inside the **driver** jar —
`src/main/resources/META-INF/spring/org.springframework.boot.autoconfigure.AutoConfiguration.imports`:

```text
com.example.yourplugin.driver.YourPluginAutoConfiguration
```

- The `@ConditionalOnClass` guard uses the engine class **name string** (the
  driver jar has no compile-time engine dependency): consumers that only pull
  your sdk jar skip the auto-configuration naturally and need no exclusions.
- Don't annotate the driver `@Component` — expose it as a `@Bean`; the engine's
  driver collector injects `List<SlotDriver>` and gathers every
  driver bean. **A duplicate category id (two drivers with the same
  `categoryId`) fails fast at startup.**
- The `InstanceCatalog` / `CredentialGroupMembership` beans are provided when
  the engine is present — no extra wiring needed. Production must use the
  engine-provided membership implementation, never the in-memory test fake.

**Outside the engine** (unit tests, embedding): a driver depends on the
`kailash-sdk` contracts; the engine merely provides production implementations.
`new YourSlotDriver(...)` in your own tests takes your own catalog (a Mockito
mock, or a fixed-handle `InstanceCatalog`) and
`new com.wxcount.kailash.test.InMemoryCredentialGroupMembership()` from
`kailash-test`. That fake is for tests only and must not be used in production.
See [Testing Your Plugin](testing.md) for the full test setup.
