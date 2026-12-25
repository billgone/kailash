---
tags: [plugin-dev]
---

# Anatomy

To let Kailash manage a new resource type, write a plugin rather than changing
core. Provide a contract jar describing requests and a driver jar executing
resource operations. Start with the module layout below, implement the
[SPI Contract](spi-contract.md), then use [Packaging & Loading](packaging-loading.md)
to install it.

Plugins are **jars loaded inside a JVM**, not separate processes. In a split
deployment, the control plane needs the sdk jar for spec parsing and category
discovery; the agent needs both sdk and driver jars to execute resource
operations. Embedded deployments share one JVM and classpath. Mount third-party
jars at `/plugins` on the appropriate hosts; see
[Packaging & Loading](packaging-loading.md) for loader configuration. The control
plane image contains no drivers; agents execute slot operations.

!!! note "Start from an example"

    If you're unsure how a method should work, start with
    [`kailash-plugin-demo`](https://github.com/billgone/kailash/tree/master/plugins/kailash-plugin-demo).
    It needs no containers and forms the basis of these code examples. Other
    first-party plugins provide full resource-specific implementations.

## The deliverable: two jars

Put sdk and driver submodules under one Maven aggregator, producing a jar
from each. You can follow the same layout as the first-party plugins:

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

**sdk jar — the contract.** It contains `SlotSpec`/`SeedSpec` subclasses with
`@JsonTypeName`, a `SpecModule` object declaring types and translation entry
points, and the spec translators. The ServiceLoader registration file lists
the `SpecModule` implementation class for host discovery. It depends only on
`kailash-sdk`. Consumers outside the server —
generated clients, integration tests — depend on the sdk jar to write a correct
`spec.category`; see [Specs & Credentials](../concepts/specs-credentials.md).

**driver jar — the runtime.** The `SlotDriver` implementation plus the Spring
auto-configuration that exposes it as a bean. It depends on the sdk jar, your
infrastructure client library, and the engine — the engine dependency is a
name-string guard at compile time and `test` scope in practice (see
[Spring wiring](spi-contract.md#spring-wiring)).

Place each host's required jars in its `/plugins` directory. Drivers never start or manage containers: infrastructure instances
are declared by the deployment side (the owning agent's `agent.yml`) and
resolved by name at runtime
([Instances & Placement](../concepts/instances-placement.md)).

## Why zero core diff works

Core doesn't need to name your plugin because hosts discover it through two
standard mechanisms:

1. **`SpecModule` metadata object** — discovered via `java.util.ServiceLoader` from the
   `META-INF/services/...` file in the sdk jar. The **engine** reads it (spec
   deserialization, category existence, field introspection) — that is how a
   category stays visible to the control plane even though the engine image
   carries no drivers.
2. **Driver bean** — wired via Spring Boot auto-configuration from the
   `AutoConfiguration.imports` file in the driver jar. The **agent's** registry
   injects `List<SlotDriver>` and gathers every driver bean on its classpath.

Each host also checks duplicate category ids and other consistency rules;
see [Startup reconciliation](packaging-loading.md#startup-reconciliation).
A category appearing in the control plane confirms sdk discovery, not that the
agent loaded its driver. Check instance health and exercise acquire/use/release.

First-party sdk jars ship with the control-plane image; sdk and driver jars
ship with the agent image. Third-party deployments mount jars according to the
same host roles. Embedded deployments provide both jars in one `/plugins`
directory.

## Package and naming conventions

Keeping these names makes examples and sdk/driver code easier to navigate:

- Aggregator artifact `kailash-plugin-<cat>`, submodules
  `kailash-plugin-<cat>-sdk` and `kailash-plugin-<cat>-driver`.
- sdk classes in package `com.wxcount.kailash.plugin.<cat>`; driver classes in
  `com.wxcount.kailash.plugin.<cat>.driver`.
- `categoryId()` (driver) and `@JsonTypeName` (DTOs) all carry the same category
  string, e.g. `"postgresql"`, `"yourcat"`.
- The sdk and driver submodules share the reactor version, which doubles as the
  declared `kailash-sdk` contract version in the jar manifest
  ([manifest](packaging-loading.md#the-manifest-kailash-sdk-version)).

## Reference implementations

- **`kailash-plugin-demo`** — minimal template: in-memory state machine, zero
  containers, connection self-written. The driver keeps an instanceless shape
  behind its `kailash.plugin.demo.instance-mode` switch (default off), but
  under the agent-only topology the engine always places acquires on a
  registered instance — deployments run it in instance mode and declare one
  demo instance in the agent's `agent.yml` (the full reference stack declares
  `demo-1`; [Demo](../categories/demo.md)).
- **`kailash-plugin-pg` / `kailash-plugin-es`** — full instance-pool pattern:
  `InstanceHandle`-keyed client caching, credential groups, permission-scoped
  isolation, `supportedVersions()` and protocol-level health probes
  ([PostgreSQL](../categories/postgresql.md),
  [Elasticsearch](../categories/elasticsearch.md)).
