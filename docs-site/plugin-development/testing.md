---
tags: [plugin-dev]
---

# Testing Your Plugin

When writing a plugin, get quick feedback on the driver before checking it
through REST. You needn't start the whole stack for every edit. Use four levels:
unit tests, direct driver contract integration tests (ITs), a full REST smoke
test, and optional black-box e2e tests. Level 2 suits repeated implementation
checks; Level 3 checks integration with the engine.

The demo reference suite is in
`plugins/kailash-plugin-demo/kailash-plugin-demo-driver/src/it/java`, with spec
and mapper tests in its sibling sdk module.

## The test dependency set

The driver pom carries the test dependencies (same set as every first-party
plugin):

```xml
<dependency>
  <groupId>com.wxcount</groupId>
  <artifactId>kailash-app</artifactId>
  <scope>test</scope>
</dependency>
<dependency>
  <groupId>com.wxcount</groupId>
  <artifactId>kailash-test</artifactId>
  <scope>test</scope>
</dependency>
<dependency>
  <groupId>com.wxcount</groupId>
  <artifactId>kailash-sdk</artifactId>
  <version>${kailash.version}</version>
  <classifier>tests</classifier>
  <scope>test</scope>
</dependency>
<dependency>
  <groupId>org.springframework.boot</groupId>
  <artifactId>spring-boot-starter-test</artifactId>
  <scope>test</scope>
</dependency>
<dependency>
  <groupId>org.testcontainers</groupId>
  <artifactId>testcontainers-junit-jupiter</artifactId>
  <scope>test</scope>
</dependency>
```

`kailash-app` at test scope puts the engine on the test classpath, which makes
your `@ConditionalOnClass` auto-configuration fire in tests exactly as it does
in production (compile time stays engine-free — the guard uses the class
[name string](spi-contract.md#spring-wiring)). `kailash-test` never depends on
the engine; it only hosts fixtures. The `kailash-sdk` entry with the `tests`
classifier is the **driver contract harness** — `DriverContractHarness`,
`DriverContractProfile`, `SequenceRecorder`, `TwoPhaseSequence`, and
`RecordingDriverConfiguration`, all in `com.wxcount.kailash.sdk.test.harness`
(Level 2 below). Pin it to the same kailash version as your other kailash
artifacts; a test jar's test-scope dependencies do not propagate, but JUnit
and Testcontainers are already covered by the entries above.

Both `kailash-test` and the `kailash-sdk` `tests` jar are published
artifacts, not local-only builds: every kailash release publishes them to
the public Maven repository. If your build cannot resolve them, configure
the repository as described in
[Maven Repository](../clients/maven-repository.md).

## Level 1: driver unit tests

A driver is a plain Java class: instantiate it without starting Spring just
to test a branch. Provide its collaborators like this:

- `InstanceCatalog` — a Mockito mock, or a tiny fixed-handle implementation
  returning the `InstanceHandle` your test built.
- `CredentialGroupMembership` — `new InMemoryCredentialGroupMembership()` from
  `com.wxcount.kailash.test`; this in-memory membership fake is test-only.

The demo plugin's `DemoSlotDriverTest` (driver) and the sdk-module tests
(`DemoSlotSpecJsonTest` — the `@JsonTypeName` round-trip through the mapper —
plus spec/module tests) are the minimal-correct examples of each shape.

## Level 2: driver contract ITs with the sdk harness

Unit tests check branches, but not whether the SQL actually works on a server.
Contract ITs start real services with Testcontainers and call the driver in the
engine's two-phase order. They remain plain JUnit 5 tests, without Spring,
a meta DB, or REST, so you can use them while developing the driver.

### The four layers

| Level | What runs | Has | Does not have | Location |
|---|---|---|---|---|
| 1 driver unit tests | the driver's pure logic branches | Mockito catalog, in-memory membership fake | containers, Spring, network | `src/test` (surefire) |
| 2 driver contract ITs | direct `SlotDriver` calls through the engine's two-phase sequence + data-plane assertions | real containers (Testcontainers), real credentials and permissions | engine, Spring context, meta DB, REST | `src/it` (failsafe) |
| 3 engine smoke | one class per driver through the real full chain | full chain: Spring context + meta DB + REST + real containers | — | `src/it` (failsafe) |
| 4 black-box e2e | a containerized whole stack over plain HTTP | the compose stack | — | optional, outside the Maven build |

To decide where an assertion belongs, replace the engine with request objects
your test builds. If you can still verify the behavior, put it in a contract IT.
If it needs request handling, persistence, or REST, put it in the smoke test.
Failures are then easier to trace to the driver or its integration.

### What `run()` executes

`DriverContractHarness.run()` replays the engine's real call order (the three
engine call sites it mirrors are cited step by step in the harness javadoc) as
an eleven-step sequence, asserting the generic contract shape after every
step:

1. metadata — `categoryId` / `supportedVersions` / `requiresInstances` /
   `requiresAdminCredentials` / `maxCapacity` shape and profile consistency;
2. `pickResourceSlot` — idempotent pure function; never returns an occupied
   index;
3. `probeInstanceHealth` — up while the container is healthy (instanceless
   categories skip);
4. `acquire` — non-blank **final** `resourceName`, credential shape (the
   connection's field shape is category-owned; assert it in your
   `onProvisioned` hook against your connection subclass);
5. `provision` — a seed round (the `onProvisioned` hook fires) plus a
   null-payload round that must be a no-op;
6. read-only probes — `probeHealth` / `probeStats` / `probeLogs` per the
   profile;
7. `snapshot` — a non-blank ref, or `UnsupportedOperationException` when the
   profile declares it unsupported;
8. a post-snapshot data change (your `mutationSeed`) → the
   `restoreSameNamespace` admin/slot pair — call order pinned against
   `TwoPhaseSequence.RESTORE_SAME_PAIR`, then the `onRestored` hook (data
   really reset);
9. `acquireWithSnapshot` distribution — the four-step order pinned against
   `TwoPhaseSequence.ACQUIRE_WITH_SNAPSHOT_COMPOSITION`, then the
   `onProvisioned` hook (the new resource really contains the snapshot);
10. `deprovision` → the `onDeprovisioned` hook (resource really gone) → a
    second `deprovision` that must not throw (idempotence);
11. execute the expected-to-fail `poisonSeed` — see *Cleanup after acquire
    failure* below.

A failed assertion does not abort the run: every failure is recorded with its
step name and root cause, and the acceptance check is simply:

```java
assertThat(report.failures()).as(report.toString()).isEmpty();
```

### Declaring capabilities: `DriverContractProfile`

The profile tells the harness which capabilities to check. Unsupported ones
must throw `UnsupportedOperationException`, and dependent steps are omitted;
the engine translates that explicit unsupported result to 501. Set the profile
to match your implementation, not simply to run more steps:

| Declaration | Default | Meaning |
|---|---|---|
| `snapshot(boolean)` | `false` | snapshot + restore support; `false` asserts `snapshot` throws UOE and trims the steps that consume a ref |
| `templateDistribution(boolean)` | `false` | cross-namespace template distribution (`acquireWithSnapshot`); `false` asserts it throws UOE (requires `snapshot = true`) |
| `logs(LogsSupport)` | `UNSUPPORTED` | log probe shape: `PAGED` real entries / `EMPTY_PAGE` always-empty page / `UNSUPPORTED` throws UOE |
| `statsFailure(StatsFailureStyle)` | `EITHER` | `probeStats` failure style: `SENTINEL` (docCount −1) / `THROW` / `EITHER` (only the success shape is asserted) |
| `instanceless(boolean)` | `false` | no instance concept (demo shape): pass a `null` handle; `requiresInstances()` must then be false |
| `credentialsNullable(boolean)` | `false` | `acquire` may return null credentials (unauthenticated resource) |

Capabilities left at the default "unsupported" setting trigger UOE assertions.
Update the profile when you implement the capability.

### A full contract IT

Modeled on the pg plugin's `PgDriverContractIT` (the reference
implementation), written against a fictional `yourcat` category:

```java
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class YourCatDriverContractIT {

  private SharedYourCatContainer cat;   // your Testcontainers fixture
  private InstanceHandle instance;
  private YourCatSlotDriver driver;

  @BeforeAll
  void setUp() {
    cat = SharedYourCatContainer.getInstance();
    cat.start();
    instance = new InstanceHandle(
        "it-yourcat", "yourcat", "1",               // name, category, version
        cat.getEndpoint(), null,                    // endpoint, managementUrl
        new SlotCredentials("admin", "admin-password", null), Map.of());
    driver = new YourCatSlotDriver(fixedCatalog(), new InMemoryCredentialGroupMembership());
  }

  @Test
  void fullContractSequence() {
    DriverContractProfile profile = DriverContractProfile.builder()
        .snapshot(true)
        .templateDistribution(true)
        .logs(DriverContractProfile.LogsSupport.EMPTY_PAGE)
        .statsFailure(DriverContractProfile.StatsFailureStyle.THROW)
        .instanceless(false)
        .credentialsNullable(false)
        .build();

    DriverContractReport report = DriverContractHarness.builder()
        .driver(driver)                       // direct call — no engine, no Spring
        .catalog(fixedCatalog())              // fixed-handle catalog (or a Mockito mock)
        .instance(instance)                   // null for instanceless categories
        .profile(profile)
        .specModule(new YourCatSpecModule())  // spec translation, like the engine assembler
        .specFactory(n -> new YourCatSlotSpec(    // n: 1 main, 2 distribution, 3 poison round
            "harness" + n, new YourCatSeedSpec(List.of("CREATE TABLE t (id INT)"))))
        .mutationSeed(n -> new YourCatSeedSpec(List.of("INSERT INTO t VALUES (2)")))
        .poisonSeed(n -> new YourCatSeedSpec(List.of("INSERT INTO missing VALUES (1)")))
        .onProvisioned((slotId, out) ->
            assertThat(rowCount(out.resourceName())).isEqualTo(1))
        .onRestored((slotId, out) ->
            assertThat(rowCount(out.resourceName())).isEqualTo(1))     // mutation rolled back
        .onDeprovisioned((slotId, out) ->
            assertThat(resourceExists(out.resourceName())).isFalse())  // resource really gone
        .build()
        .run();

    assertThat(report.failures()).as(report.toString()).isEmpty();
  }
}
```

Hook signatures are `(slotId, AcquireResult)` — the harness lives in the sdk
and must not depend on any infrastructure client library, so **the data-plane
connection is yours**: open it inside the hook's closure (or the fixture) and
assert what the real server contains. `rowCount` / `resourceExists` above are
plain test-side helpers over your own client.

### Containers come from the test side

The harness never starts or manages containers — it only receives the
`InstanceHandle` your fixture built. Start the container with Testcontainers
yourself, hand the endpoint and admin credentials to the harness, and let
Testcontainers own the lifecycle. First-party plugins reuse `Shared*Container`
fixtures whose image tags come from a shared digest-pinning mechanism rather
than hardcoded registry references — same principle for yours.

### Cleanup after acquire failure { #failure-cleanup-is-the-engines-abort-leg }

When `provision` fails during acquire, the engine calls `deprovision` to clean
up the created resources and deletes the slot metadata. Do not duplicate this
acquire-failure cleanup flow inside the driver's `provision`. Step 11 checks
it using a `poisonSeed` expected to fail: create the resource → execute the
seed → verify provision throws → deprovision → assert in `onDeprovisioned`
that the resource has been deleted. A remaining resource fails the test.

Run it like any IT (always `test-compile` first — failsafe does not
recompile):

```bash
./mvnw test-compile failsafe:integration-test -pl :kailash-plugin-yourcat-driver \
  -Dit.test=YourCatDriverContractIT failsafe:verify
```

## Level 3: engine integration smoke tests

Keep one `<Cat>SlotLifecycleIT` smoke class per driver to check the integrated
flow. Leave driver details to the contract ITs rather than maintaining the same
assertions twice. The smoke covers what Level 2 cannot see:

- assembly and discovery: the auto-configuration fires, the category survives
  startup reconciliation;
- handling driver results: persist and return the resource name and full
  `connection`, derive `urls` from `connection` and credentials, and check slot
  states and REST status codes;
- failure cleanup: assert that failed acquire removes its slot metadata and
  resources created by that call;
- cleanup timing: sweeper and timeout reclaim;
- persistence: control-plane credential-group counts and snapshot metadata,
  agent snapshot files, and log redaction.

Contract behavior — name shapes, permission boundaries, snapshot fidelity,
deprovision idempotence — lives in
[Level 2](#level-2-driver-contract-its-with-the-sdk-harness); a smoke class
does not retest it.

`AbstractKailashRestIT` starts the **control plane and an embedded agent** in
one JVM, with REST on a random port, classpath plugin discovery, an injected
`TestRestTemplate`, and a SQLite meta DB. The agent kernel still executes the
driver, rather than control-plane business logic calling it directly. See
`DemoSlotLifecycleIT` for a smoke-test example:

```java
class YourCatSlotLifecycleIT extends AbstractKailashRestIT {

  @Test
  void fullLifecycle() {
    YourCatSlotSpec spec = new YourCatSlotSpec(/* ... */);
    spec.setCallerApp("yourplugin-it");
    spec.setCallerRun("lifecycle-" + System.currentTimeMillis());
    spec.setTimeoutSeconds(600);

    ResponseEntity<Slot> resp =
        rest.postForEntity("/api/slots", new AcquireRequest(spec), Slot.class);

    assertThat(resp.getStatusCode()).isEqualTo(HttpStatus.OK);
    Slot slot = resp.getBody();
    assertThat(slot.status()).isEqualTo(SlotStatus.PROVISIONED);
    // ... probe → snapshot → restore → release, all over real HTTP
  }
}
```

What the base class does for you:

- **`rest`** — a `TestRestTemplate` authenticated as the test user.
  Use `rootRest()` for category enable/disable and user management.
  Register instances with `embeddedAgent().register(...)` below, not REST.
- **`enableAllCategories()`** (`@BeforeEach`) — flips every category to enabled
  so lifecycle tests don't fight the disabled-by-default baseline.
- **`resetMetaDb()`** (`@AfterEach`) — clears test slots, snapshots, audit
  events, and related records. It preserves the fixed `root` and `it-runner`
  accounts and infrastructure registrations; it does not clear all metadata.
- Meta DB is a real SQLite file with Flyway + JPA — the full persistence path
  runs, not an in-memory fake.

### Check the engine's call order { #pinning-the-engines-call-order }

`@Import(RecordingDriverConfiguration.class)` wraps every `SlotDriver` bean
in the test context with a recording proxy — a `BeanPostProcessor` wraps the
bean **in place** (the engine collects drivers by list injection, so an extra
or primary bean would break startup). Inject the driver **by interface** —
the proxy only implements `SlotDriver` — then, after a REST lifecycle, filter
the recording by slot id and compare it against the same
`TwoPhaseSequence` constants the harness uses:

```java
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@Import(RecordingDriverConfiguration.class)
class YourCatSlotLifecycleIT extends AbstractKailashRestIT {

  @Autowired private SlotDriver driver;   // by interface: the bean is a proxy
  @Autowired private RecordingDriverConfiguration.RecordingDriverPostProcessor recorders;

  @Test
  void fullChain_callSequenceMatchesHarness() {
    // ... acquire → provision → release over real HTTP ...
    SequenceRecorder recorder = recorders.recorderOf("yourcat").orElseThrow();
    assertThat(recorder.callNamesForSlot(slotId))
        .containsExactlyElementsOf(TwoPhaseSequence.ACQUIRE_PROVISION);
  }
}
```

Background calls without a slot id (instance health probes, sweeper
deprovisions) never survive the filter. If the engine ever changes its call
order, this smoke goes red while the harness still passes — both layers pin
the same constants, so a drift cannot hide.

The demo module additionally carries engine-level regression suites
(concurrency, ownership isolation, TTL cleanup, hot-switch, spec column
flush) on its zero-container driver — engine semantics, not driver contract.
Copy that pattern when you want engine regression without containers, and
keep it out of your driver's smoke class.

## Instance-backed plugins: registering instances in tests

Pool-backed plugins need a registered instance before `acquire`. The REST IT
base boots the engine with the **embedded agent**; register through it — the
`embeddedAgent()` helper on `AbstractKailashRestIT` — in a `@BeforeEach`
(idempotent upsert; `resetMetaDb()` does not clear instance registrations, so
the fixed-name re-registration never trips the active-slots 409):

```java
@BeforeEach
void registerInstance() {
  embeddedAgent().register(
      "yourcat", "yourcat-1",
      KailashInstanceFixtures.registration(
          "16.4",                                         // version (must match the reported supportedVersions list)
          "jdbc:postgresql://localhost:5432/warehouse",   // endpoint
          new SlotCredentials("admin", "<admin-password>", null),
          20));                                           // capacity
}

@AfterAll
void deregisterInstance() {
  embeddedAgent().deregister("yourcat", "yourcat-1");     // teardown; tolerates 404/409
}
```

`registration(...)` covers the common shape; construct an
`InstanceRegistration` directly when you need `managementUrl` or `attributes`.
(The registration REST surface is retired — `KailashInstanceFixtures`'s
direct-JDBC helpers remain for white-box engine ITs that do not boot the
agent.)

The real infrastructure behind the registered endpoint is an IT fixture concern
— first-party plugins start throwaway containers with Testcontainers inside
`src/it` and register their address. That is the intended shape: **drivers
never start containers in production code; the test layer does.**

For a zero-container first cut, demo's `instance-mode` shows the other
direction: flip your instanceless driver into pool-backed mode in tests to
exercise placement, capacity, and health gating without any real infrastructure.

## Level 4: black-box e2e

A black-box e2e suite is optional infrastructure for plugin authors (not part
of the Maven build): every first-party plugin except `hatchet` ships one that
drives a containerized kailash stack over plain HTTP. Copy it when you want a
deployment-shaped check on top of the ITs.

## Command cheat sheet

```bash
# unit tests (driver + sdk modules)
./mvnw test -pl plugins/kailash-plugin-yourcat/kailash-plugin-yourcat-driver,plugins/kailash-plugin-yourcat/kailash-plugin-yourcat-sdk

# driver contract IT (Level 2 — direct driver calls through the harness, no engine)
./mvnw test-compile failsafe:integration-test -pl :kailash-plugin-yourcat-driver \
  -Dit.test=YourCatDriverContractIT failsafe:verify

# engine integration smoke (Level 3 — full chain over REST; test-compile first, failsafe does not recompile)
./mvnw test-compile failsafe:integration-test -pl plugins/kailash-plugin-yourcat/kailash-plugin-yourcat-driver \
  -Dit.test=YourSlotLifecycleIT failsafe:verify
```

ITs need the `kailash-app`/`kailash-test` artifacts (and `kailash-sdk`'s test
jar for the harness) in the local Maven repository — run `./mvnw install
-DskipTests` for those modules once after cloning.
