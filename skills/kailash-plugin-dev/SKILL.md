---
name: kailash-plugin-dev
description: Write or modify a kailash plugin (add a resource category) — the sdk+driver jar pair, SpecModule/SlotDriver registration, the 25-method two-phase driver contract (20 abstract methods + the supportsAgent/performsInlineSeedProvision/capabilities/validateInstanceDeclaration/reconcile defaults; ShellRequest admin credentials vs SeedRequest slot credentials), packaging and /plugins loading (Kailash-Sdk-Version manifest, startup reconciliation), and the four test levels. Use when adding a category to kailash or changing a plugin's acquire/provision/snapshot/restore/probe/reconcile behavior.
---

# kailash-plugin-dev

How to teach kailash one new resource category (or change an existing plugin's behavior). A plugin is an
in-process jar pair that the engine discovers through two standard registration mechanisms — the kailash
core never changes. This skill is the working contract; the authoritative reference is the docs site
[Plugin Development](https://billgone.github.io/kailash/plugin-development/anatomy/) section (anatomy →
SPI contract → packaging & loading → testing) and the first-party sources, especially
`plugins/kailash-plugin-demo` (in-memory, zero containers — the template to copy).

## What you are building

One Maven aggregator, two nested modules, two jars:

```text
your-plugin/                              # aggregator pom (packaging=pom, no jar)
├── pom.xml                               # modules = sdk + driver
├── your-plugin-sdk/                      # contract jar: DTOs + SpecModule report
│   └── src/main/
│       ├── java/.../YourSlotSpec.java        # @JsonTypeName("yourcat") extends SlotSpec
│       ├── java/.../YourSeedSpec.java        # @JsonTypeName("yourcat") extends SeedSpec
│       ├── java/.../YourSpecModule.java      # implements SpecModule (+ translators)
│       └── resources/META-INF/services/
│           └── com.wxcount.kailash.sdk.spi.SpecModule
└── your-plugin-driver/                   # runtime jar: SlotDriver + auto-configuration
    └── src/main/
        ├── java/.../driver/YourSlotDriver.java
        ├── java/.../driver/YourPluginAutoConfiguration.java
        └── resources/META-INF/spring/
            └── org.springframework.boot.autoconfigure.AutoConfiguration.imports
```

- **sdk jar** depends only on `kailash-sdk`; consumers (clients, ITs) depend on it to write a correct
  `spec.category` payload.
- **driver jar** depends on the sdk jar + your infrastructure client library; the engine is a
  compile-time guard only (`@ConditionalOnClass` name string) and `test` scope in practice.
- Naming: aggregator `kailash-plugin-<cat>`, submodules `-sdk` / `-driver`; sdk classes in
  `com.wxcount.kailash.plugin.<cat>`, driver classes in `...<cat>.driver`; `categoryId()` and
  `@JsonTypeName` carry the same category string.

## Two discovery channels (and nothing else)

| Surface | Jar | Discovered via | Registers |
|---|---|---|---|
| `SpecModule` | sdk | `ServiceLoader` (`META-INF/services/com.wxcount.kailash.sdk.spi.SpecModule`, one FQCN per line) | spec classes + translators + docs |
| `SlotDriver` bean | driver | Spring Boot auto-configuration (`AutoConfiguration.imports`) | behavior |

A `SpecModule` that is not in the services file does not exist (the old `@Bean SpecModule` wiring is
gone). Two drivers with the same `categoryId` fail fast at startup.

## The two-phase request model

The engine never hands your driver the raw consumer spec — it splits every operation so that admin
credentials and consumer content can never share a method (a wrong direction is a compile error):

- `ShellRequest` — **admin credentials** (carries the resolved `InstanceHandle`). Phase one: `acquire`,
  `deprovision`, `snapshot`, `restoreSameNamespace(ShellRequest, ref)`,
  `restoreCrossNamespace(ShellRequest, ref)`, `probeLogs`. Its `ShellSpec` carries shell parameters only
  (`precreateResource` / `requestedCredentials` / `version` / category options) — no field could carry
  SQL, JSON documents, or other consumer content.
- `SeedRequest` + `SeedPayload` — **slot credentials + consumer content**. Phase two:
  `provision(SeedRequest, SeedPayload)` and the `SeedRequest` halves of the restore pairs.

Rule of thumb: takes `ShellRequest` → runs as the instance admin; takes `SeedRequest` → runs as the
slot's own user.

## DTOs

`SlotSpec` subclass with `@JsonTypeName("yourcat")` (the single source of the discriminator),
`resourceName(slotId)` for the initial resource name, `seed()` returning your `SeedSpec` (null = no
seed). Base fields every consumer can set — support them or fail fast with 400, never silently ignore:

- `requestedCredentials` — join a credential group
- `precreateResource` — tri-state (null = driver default, true/false = consumer override)
- `version` — validated against `supportedVersions()`, also a placement filter
- `timeoutSeconds` (required) / `callerApp` / `callerRun` — engine metadata, never read in the driver
- `seed()` — null means the category has no seed

## SpecModule

Pure metadata, zero container dependencies: `slotSpecType()` / `seedSpecType()` (defaults null),
`connectionType()` — the concrete `ResourceConnection` subclass your category's driver writes back
at acquire (annotated `@JsonTypeName`; the engine, the agent and the slot-row JSON converter all
register from it) — `urlsOf(connection, credentials)`, which computes the `urls` key set shown to
clients at the exit (delegate to your subclass's `deriveUrls`; assembly/encoding/masking goes
through the shared sdk `ConnectionUrls` utility — never your own encoder; plain keys carry no
credentials, `Auth`-suffixed keys carry them), `toShellSpec(SlotSpec)` / `toSeedPayload(SlotSpec)`
translators (reject illegal identifiers here, at
translation time — they never reach the driver), `payloadType()` (default null: the phase-two
payload subclass registered on both JSON mappers), `resourceSlotCount()` (default 0: the
slotted-resource domain size; positive `n` declares positions `[0, n)` and lets the engine pick the
smallest free position), `requiresBareHttpEndpoint()` (default false: override true when the
category accepts only bare `http(s)://host:port` — lowercase scheme, explicit port 1-65535, no
user info, no path/query/fragment beyond a single trailing slash; `agent.register`
then rejects a bad shape for the whole declaration with a structured JSON-RPC
error response carrying `httpStatus`, `messageKey` and `message`. The engine
closes the connection about 5 seconds later; the agent logs the reason at WARN,
stops registering, and keeps running with only `DOWN` on its health endpoint
until restarted after correction — MinIO does this),
and `description()` / `usage()` — these two feed
`GET /api/categories/{cat}` and the `describe_category` MCP tool, so write them for consumers.

The connection subclass is a value object: implement `equals`/`hashCode` over the **full** field
set (`getClass()`-based, comparing the base `scheme`/`host`/`port` trio through the getters — the
base declares neither method), and it must carry `@JsonTypeName("yourcat")` matching the spec's
discriminator.

## SlotDriver — the contract (25 methods, five defaults)

20 abstract methods plus exactly five interface defaults (`supportsAgent()`,
`performsInlineSeedProvision()`, `capabilities()`, `validateInstanceDeclaration()`, `reconcile()`).
The first four declare capability/validation behavior; `reconcile()` refuses by default.
Each default is an explicit answer, never a silent fallback. For the abstract side, "this category has no such step" is an explicit empty body with a
comment, never a silent inherited no-op.
`prepareInstance(InstanceHandle)` (2026-12-23, PG extension-preinstall migration) is abstract:
one-time startup work an instance needs before it carries slots — PG verifies the configured
extension list and installs the missing ones; failure aborts agent startup. Categories without
such work declare an explicit empty body.

Identity & capacity:

- `categoryId()` — must equal the DTO's `@JsonTypeName` (startup reconciliation checks)
- `maxCapacity()` — per-instance ceiling. The agent validates `1 ≤ capacity ≤ maxCapacity` (and the
  same ceiling for `pool.capacity` when declared); the engine has no driver and validates only the
  declaration structure and positive values. The local catalog writes the declared capacity to
  `InstanceHandle.attributes["capacity"]`; a legacy handle without it is treated as unknown, while
  pool structure is still validated. Redis is fixed at 16 (the database count).
- `supportedVersions()` — exact or `N.*` patterns (`"8.*"` matches `"8.4"`, not bare `"8"`); empty list
  = no version concept. The engine validates spec.version and filters placement instances by it.

Capability declarations (all abstract):

- `requiresInstances()` — false only for instanceless categories (demo); then `slot.instance()` is null
  and your `AcquireResult` must self-write the connection (for demo: the all-null-fields subclass)
- `requiresAdminCredentials()` — false only for unauthenticated instances (driver treats null as no auth)
- `pickResourceSlot(Collection<String>)` — pure function, called inside the engine transaction with the
  names already taken on that instance; `OptionalInt` = the free slot to allocate (redis: db index),
  empty = names are derived randomly
- CDP capability is **not** a `SlotDriver` method anymore — relay rewrite hooks are provided by a
  `CdpRelayHooksProvider` registered through `META-INF/services` (ServiceLoader) in the driver jar;
  without a provider the relay websocket endpoint answers 501. The chrome plugin is the only
  first-party implementer
- `probeInstanceHealth(InstanceHandle)` — instance-level probe for the registration chain and the
  instances list (Elasticsearch `GET _cluster/health`, PostgreSQL `SELECT 1`, redis `PING`, or the sdk helper
  `InstanceTcpProbe.probe(endpoint, 2000)` for plain ports). Reuse a per-instance cached connection —
  dialing fresh per probe is how connection leaks happen.

The five interface defaults (explicit answers, never silent fallbacks):

- `capabilities()` — default `Set.of()`; declares optional resource-pool support with
  `DriverCapability.EMPTY_POOL` / `INITIALIZED_POOL`. PostgreSQL currently returns only
  `EMPTY_POOL`. This is unrelated to `performsInlineSeedProvision()` despite the shared
  "capability" wording: that method governs seed call order, not pools.
- `validateInstanceDeclaration(InstanceHandle)` — default only checks that the instance is non-null
  and adds no category-specific rules. The agent calls it locally at startup, before the first
  register; throw `BadRequestException` for an invalid declaration so startup fails fast instead of
  entering the reconnect loop. MinIO overrides it to require a bare `http(s)://host:port` endpoint:
  lowercase scheme, explicit port 1-65535, no user info, empty path or only `/`, no query/fragment. Its driver repeats the check before
  probing.
- `supportsAgent()` — default `true` ("BYOC instances welcome", existing drivers untouched).
  Override to `false` only when slot delivery genuinely cannot work on agent-registered bare
  instances (redis-pinned/redis-ns do — their delivery needs the stack-local proxy and its admin
  plane). The override is declarative only: the registration gate no longer reads it (agent-only
  topology made `agent.register` the only registration channel), so registration still succeeds —
  the misdeclared bare instance fails fast at acquire time, where the driver requires the
  stack-local admin-plane attributes (`CamelliaInstanceAttributes`) a bare agent host cannot
  provide.
- `performsInlineSeedProvision()` — default `false` (the universal first-party form: the engine
  follows the bare acquire with an explicit `provision` call, after persisting the acquired real
  resourceName/credentials/connection onto the ALLOCATING row so a crash during provision still
  leaves a row the sweeper can clean by the real resource name). In-process drivers, the embedded
  kernel shell, and the remote agent dispatcher all run under this default. Override to `true`
  only if your own `acquire` seeds inline — the engine then skips its follow-up provision for
  that acquire, so the seed is not loaded twice.
- `reconcile(InstanceHandle, Collection<Slot>)` — default throws `InternalErrorException`
  (`sys.illegal_state`)
  ("this category cannot reconcile"). Override to implement instance-level reconciliation: the
  engine runs it **once at startup plus periodically**, handing you every non-deleted slot row of
  that instance. You check the infrastructure side and return the facts in a `ReconcileResult`
  (`missingResourceSlotIds` / `deletedRouteSlotIds` / `deletedAclUsernames` /
  `helperUserRestored`). Rules: report-only — the **engine**, never the driver, flips reported
  slots to FAILED via a conditional update (only ALLOCATED/PROVISIONED rows; missing credentials
  are not rebuilt); **idempotent** (the engine loops it); **fail-closed on data sources** (any
  source unreadable → throw and abort the round — a partial survivor list would make the engine
  delete live infrastructure); **single-writer** (the engine guarantees no acquire/release
  interleaves on that instance); orphan-data cleanup must skip resources a live slot still
  occupies.

Lifecycle phase 1 (admin, `ShellRequest`):

- `acquire(ShellRequest)` — drop any stale same-name resource, create the empty shell (index/schema/
  database/bucket/vhost) + the slot's credentials. Return `AcquireResult(credentials, resourceName,
  connection)` — `connection` is your category's full `ResourceConnection` subclass, built by you
  from `req.instance().endpoint()` / `req.instance().managementUrl()` (the engine never parses
  instance addresses or knows any category's connection rules; the record's nullable-connection
  form is for test fixtures only). **Failure self-cleanup**: before
  throwing, tear down every half-built resource — engine rollback only undoes the meta DB row.
- `acquireWithSnapshot(ShellRequest, SeedPayload, snapshotRef)` — template distribution; the standard
  implementation is a one-line delegation to `SlotDrivers.acquireWithSnapshotComposition(...)` (acquire
  shell → cross-namespace restore admin step → cross-namespace restore slot step → provision if seed
  content is present; any failure deprovisions the shell before rethrowing)
- `deprovision(ShellRequest)` — teardown on release / timeout reclaim / sweeper reconciliation /
  provision-failure cleanup. **Idempotent**: a repeat call against an already-removed resource succeeds
  as a no-op.
- `snapshot(ShellRequest)` — admin, pure read; returns the reference string the engine persists and
  hands back on restore. Deliberately unsupported categories throw `UnsupportedOperationException` —
  a legitimate contract form.
- `restoreSameNamespace(ShellRequest, ref)` — rollback admin step: reset the data plane of the slot's
  own resource with hard-coded commands (`TRUNCATE` / `FLUSHDB` / ...). No admin step in your category →
  explicit empty body with a comment.

Lifecycle phase 2 (slot credentials, `SeedRequest`):

- `provision(SeedRequest, SeedPayload)` — create structures (idempotent) + load the seed; `payload ==
  null` is a no-op. Engine-guaranteed **at most once per slot**, reachable only via: the engine's
  separate provision after a bare acquire (after the real write-back is persisted; skipped when the
  driver declares `performsInlineSeedProvision() == true`), the provision endpoint while the slot is
  ALLOCATED (a repeat is rejected 409 engine-side and never reaches you), or the
  `acquireWithSnapshot` composition after snapshot restore.
- `restoreSameNamespace(SeedRequest, ref)` — rollback slot step: rebuild structures + reload data from
  the self-contained snapshot payload. No slot step → explicit empty body with a comment. The engine
  always calls the admin step first, then the slot step.
- `restoreCrossNamespace(ShellRequest, ref)` / `restoreCrossNamespace(SeedRequest, ref)` — distribution
  steps, called only from `acquireWithSnapshot` to fill a freshly created empty resource. Unsupported →
  `UnsupportedOperationException`, which the engine translates into a clear 501 `SLOT-1020` — never
  disguised as an internal error.

Probes (read-only, on demand):

- `probeHealth(Slot)` — infrastructure-side failure (unreachable, command error) → an **unhealthy
  result, do not throw**; a slot whose instance cannot be resolved → let the
  `InstanceCatalog` `BadRequestException` propagate (swallowing it disguises operational damage as
  a normal health state)
- `probeLogs(ShellRequest, page, size, query)` — paged, filterable; most first-party drivers return
  empty or bounded pages; a category without logs (chrome) throws `UnsupportedOperationException`
- `probeStats(Slot)` — docCount/size etc.; sentinel style (`docCount = -1`) or throwing style;
  exception-resolution failures propagate in both

## Consuming registered instances

Instances are stood up and registered by the deployment side; drivers only consume them — a plugin jar
contains no container lifecycle code at all.

- Every `ShellRequest` arrives with `req.instance()` — the full `InstanceHandle` (name/category/version/
  endpoint/managementUrl/adminCredentials/attributes). Build your client from endpoint +
  adminCredentials; the handle never enters outbound payloads.
- `slot.instance()` is the sanitized `InstanceDescriptor` (no credentials; `healthy`/`activeSlots` are
  fixed placeholders in the outbound view) — names and display only.
- Slot-level probes resolve the real handle themselves: `catalog.require(category,
  slot.instance().name())`. No fallback — an unregistered instance throws `BadRequestException` and
  the engine marks the slot FAILED for manual retry. `find` is the `Optional` variant; `list(category)`
  enumerates a category's registrations.
- Placement (engine-side, before your `acquire` runs): snapshot-source pinning → credential-group
  affinity → healthy filter → version filter → fewest active slots. No healthy eligible instance → 503
  `NO_AVAILABLE_INSTANCE`, no slot row left behind.
- Credential groups key on `(category, instanceName, tenantId, username)` — the same group name on a different
  instance or tenant is a *different* group. Inject `CredentialGroupMembership`; do not keep a driver-side
  registry. Shared groups call `join(credentialGroupId, slotId, requestedPassword)`, `confirm(...)` only for
  `CREATE`, and `leave(credentialGroupId, slotId, accountCreated)` after deleting the slot's own resources.
  `IN_PROGRESS` becomes `ConflictException(SLOT_TRANSITIONAL)`. Derived groups (`credentialGroupId == null`)
  make none of these calls.
- Cache clients by the `InstanceHandle` record itself (a value type over all fields — re-registration
  with a new endpoint/credential produces a new handle → the cache rebuilds). Caching by name keeps a
  stale client serving after re-registration: health probes lie and live slots hit the old connection
  until restart. Size pools with `minimumIdle = 0` and a short `idleTimeout` (60s in first-party
  plugins) so rotated-out entries release connections.

## Spring wiring

```java
@AutoConfiguration
@ConditionalOnClass(name = "com.wxcount.kailash.engine.KailashEngineAutoConfiguration")
public class YourPluginAutoConfiguration {
  @Bean
  YourSlotDriver yourSlotDriver(InstanceCatalog catalog) {
    return new YourSlotDriver(catalog);
  }
}
```

`@ConditionalOnClass` uses the engine class **name string** (no compile-time engine dependency;
consumers that only pull your sdk jar skip the auto-configuration naturally). Expose the driver as a
`@Bean`, never `@Component`. The `InstanceCatalog` / `CredentialGroupMembership` beans are provided by the
engine when it is present — no extra wiring.

## Packaging & loading

- **Manifest**: every plugin jar declares `Kailash-Sdk-Version` (maven-jar-plugin `manifestEntries`,
  injected once in the root pom's `pluginManagement`); the engine refuses to start on a different
  **major** version. Surfaced as `sdkVersion` on `GET /api/categories`.
- **Thin jars**: libraries shared with kailash (spring/jackson/wxcount/...) are `provided` scope or
  transitive via `kailash-sdk` — the image already provides them and dedups by file name, so do not
  package them again. Plugin-specific third-party libs ship as runtime jars in the mounted plugin
  directory (the whole directory lands on the classpath). A private dependency conflicting with an
  image library at a different version is refused at startup (phase 3) — the escape hatch is
  maven-shade-plugin **relocation** (keep the manifest entry and merge `META-INF/services` via
  transformers).
- **Deploy**: build the jars → drop them (plus private runtime deps) into a plugin directory next to
  the compose file → uncomment `#- ./plugins:/plugins:ro` on the kailash service → restart the stack
  (down + up). Restart-only: no hot reload, no hot unload. Never mount anything over
  `/plugins-builtin` — a docker mount would shadow the built-in plugins.
- **After restart**: new categories start disabled — set the `kailash.plugin.<cat>.enabled` env
  baseline or flip the enable endpoint (ROOT); verify the plugin loaded via `GET /api/categories`
  (presence = startup reconciliation passed); register instances
  (`PUT /api/categories/{cat}/instances/{name}`, ROOT: endpoint/managementUrl/adminCredentials/
  capacity/version/attributes) unless the category is instanceless.

## Startup reconciliation (fail-fast, three phases)

| Phase | Rule | Outcome |
|---|---|---|
| 1 contract | duplicate category id (two drivers, or two SpecModules, same id) / driver without a SpecModule report / `categoryId()` ≠ `@JsonTypeName` | refuses to start |
| 1 degraded | a SpecModule registered without a driver bean (e.g. only the sdk jar was mounted) | warn — category stays visible but acquire fails |
| 2 manifest | driver jar `Kailash-Sdk-Version` major ≠ engine's sdk major | refuses to start |
| 3 classpath | the same artifact at multiple versions on one classpath | refuses to start |

Treat "green at startup" as the delivery gate; a refusal to boot names the exact rule that caught the
problem.

## Testing (four levels)

**Level 1 — driver unit tests.** A driver is a plain class: `new YourSlotDriver(...)` with a Mockito
`InstanceCatalog` (or a tiny fixed-handle implementation) + `new InMemoryCredentialGroupMembership()` from
`kailash-test`. Copy
`DemoSlotDriverTest` and the sdk-module `DemoSlotSpecJsonTest` (the `@JsonTypeName` round-trip through
the mapper).

**Level 2 — driver contract ITs with the sdk harness.** Plain JUnit 5 + real Testcontainers, zero
Spring annotations: `DriverContractHarness.builder()...build().run()` drives your driver through the
engine's exact two-phase call sequence (11 steps: metadata → acquire → provision → probes → snapshot
→ restore pair → distribution → idempotent deprovision → poison-seed abort leg) with a generic
contract assertion after each step; category-specific data-plane checks go in the `onProvisioned` /
`onRestored` / `onDeprovisioned` hooks (signature `(slotId, AcquireResult)` — the data-plane
connection is yours to open). The harness ships in `kailash-sdk`'s test jar (`<classifier>tests</classifier>`,
package `com.wxcount.kailash.sdk.test.harness`); full usage is on the docs-site testing page;
the pg plugin's `PgDriverContractIT` is the reference implementation. No engine, no Spring context,
no meta DB, no REST — this is the driver author's fast feedback loop.

**Level 3 — engine integration smoke.** Exactly one smoke class per driver: `<Cat>SlotLifecycleIT`
extends `AbstractKailashRestIT` — full engine on a random port with your plugin auto-discovered (same
classpath auto-configuration as production), a `rest` `TestRestTemplate` authenticated as a per-suite
user (`rootRest()` for ROOT-only endpoints), `enableAllCategories()` in `@BeforeEach`, `resetMetaDb()`
in `@AfterEach`, and a real SQLite meta DB (Flyway + JPA — the full persistence path, not a fake). It
pins only what Level 2 cannot see: wiring/discovery, engine handling of driver return values
(resource-name write-back, connection persistence + `urls` computation at the exit, state machine,
REST status codes), the acquire-abort
failure leg (zero meta rows + zero infrastructure residue), sweeper/timeout cleanup timing,
engine-side persistence and log redaction. Pin the engine's call order with
`@Import(RecordingDriverConfiguration.class)` (wraps every driver bean in a recording proxy — inject
the driver **by interface**, the proxy only implements `SlotDriver`), filter the recording by slot id,
and compare against the same `TwoPhaseSequence` constants the harness uses. Pool-backed categories
register instances via `KailashInstanceFixtures.register(rootRest(), cat, name, registration(version,
endpoint, credentials, capacity))` (idempotent upsert; registrations survive `resetMetaDb`); the real
infrastructure is an IT-fixture concern — first-party plugins start throwaway Testcontainers in
`src/it`. For a zero-container first cut, demo's instance-mode flips an instanceless driver into
pool-backed mode in tests to exercise placement, capacity and health gating.

**Level 4 — black-box e2e** (optional): every first-party plugin ships one driving a containerized
stack over plain HTTP.

```bash
# unit tests (driver + sdk modules) — :artifactId coordinate form works regardless of directory layout
./mvnw test -pl :kailash-plugin-yourcat-driver,:kailash-plugin-yourcat-sdk

# driver contract IT (Level 2 — direct driver calls through the harness, no engine)
./mvnw test-compile failsafe:integration-test -pl :kailash-plugin-yourcat-driver \
  -Dit.test=YourCatDriverContractIT failsafe:verify

# engine integration smoke (Level 3 — always test-compile first; failsafe does not recompile, stale classes give false green)
./mvnw test-compile failsafe:integration-test -pl :kailash-plugin-yourcat-driver \
  -Dit.test=YourSlotLifecycleIT failsafe:verify
```

ITs need `kailash-app` / `kailash-test` (and `kailash-sdk`'s test jar for the harness) in the local
Maven repository: run `./mvnw install -DskipTests` for those modules once after cloning.

## Boundaries

- Drivers never start or manage containers in production code — the test layer does.
- No hot reload: jar changes need a stack restart.
- Unsupported operations throw `UnsupportedOperationException` (engine → 501 `SLOT-1020`); never fake
  success or silently no-op.
- Unsupported non-null spec values fail fast with 400 — never silently ignore.
- Admin operations (instance registration, enable/disable, user management) are ROOT REST endpoints —
  a plugin never performs them on the deployment's behalf.
