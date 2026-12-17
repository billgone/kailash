---
tags: [plugin-dev]
---

# Packaging & Loading

Building the jars is only part of installation: the correct processes need
to load them. Check the SDK-version manifest and dependencies, mount sdk and
driver jars on their respective hosts, restart, and try an acquisition.
See [Anatomy](anatomy.md) for the two-module layout and
[SPI Contract](spi-contract.md) for implementation details.

## The manifest: `Kailash-Sdk-Version`

Put the **kailash-sdk version used to compile your plugin** in
`META-INF/MANIFEST.MF`. The engine reads it at startup and rejects a different
major version rather than running, for example, a plugin built against 1.x on 2.x.

The first-party repository injects it once, in the root pom's
`pluginManagement`:

```xml
<plugin>
  <groupId>org.apache.maven.plugins</groupId>
  <artifactId>maven-jar-plugin</artifactId>
  <configuration>
    <archive>
      <manifestEntries>
        <Kailash-Sdk-Version>${project.version}</Kailash-Sdk-Version>
      </manifestEntries>
    </archive>
  </configuration>
</plugin>
```

In the first-party reactor, project and SDK versions match, so it uses
`${project.version}`. Your plugin likely has its own version; that doesn't tell
the host which SDK you compiled against. Declare that dependency version
separately and use it in the manifest:

```xml
<properties>
  <kailash.sdk.version>X.Y.Z</kailash.sdk.version>
</properties>

<Kailash-Sdk-Version>${kailash.sdk.version}</Kailash-Sdk-Version>
```

The categories endpoint surfaces this manifest value as the
`sdkVersion` field.

## Thin jars and dependency rules

A plugin jar is a **thin jar** — its third-party runtime dependencies reach the
classpath through the plugin directory (`LOADER_PATH` loads the whole
directory). Jars already present in the agent image (`BOOT-INF/lib`:
sdk/wxcount/spring/jackson, ...) are deduplicated by
file name — **do not package them again**.

- **Dependencies shared with kailash** (spring/jackson/wxcount/...): use
  `provided` scope, or get them transitively from `kailash-sdk` — the image
  already provides them.
- **Plugin-specific third-party libraries** (e.g. your private SDK client):
  make them runtime dependencies and place their jars into the mounted plugin
  directory next to your sdk/driver jars — the whole directory lands on the
  classpath.

### Version conflicts: shade relocation

A private dependency using the same artifact at a different version can
conflict with a library already on the classpath. Use `maven-shade-plugin`
**relocation** to move its Java packages into your plugin's namespace and
avoid class-name conflicts. Relocating Java packages does not change Maven
artifact coordinates:

```xml
<plugin>
  <groupId>org.apache.maven.plugins</groupId>
  <artifactId>maven-shade-plugin</artifactId>
  <executions>
    <execution>
      <phase>package</phase>
      <goals><goal>shade</goal></goals>
      <configuration>
        <relocations>
          <relocation>
            <pattern>com.conflicting.lib</pattern>
            <shadedPattern>com.example.yourplugin.shaded.com.conflicting.lib</shadedPattern>
          </relocation>
        </relocations>

        <transformers>
          <transformer implementation="org.apache.maven.plugins.shade.resource.ManifestResourceTransformer">
            <manifestEntries>
              <Kailash-Sdk-Version>${kailash.sdk.version}</Kailash-Sdk-Version>
            </manifestEntries>
          </transformer>

          <transformer implementation="org.apache.maven.plugins.shade.resource.ServicesResourceTransformer"/>
        </transformers>
      </configuration>
    </execution>
  </executions>
</plugin>
```

A startup gate enforces the rule: an engine-side
classpath scan looks for the same artifact at multiple versions → fail-fast
(`KailashSpecRegistrar.conflictDetect` scans the engine classpath, which
includes the `/plugins` mount).

## Deployment: mounting `/plugins`

Choose mount locations for your deployment. A split deployment has two JVMs
and classpaths; an embedded deployment shares one:

| Host | Needs | Why |
| --- | --- | --- |
| engine (`kailash` service, kailash-app image) | the **sdk jar** | spec discovery runs in the engine JVM: `SpecModuleRegistry` loads `SpecModule`s via `ServiceLoader` (`META-INF/services/com.wxcount.kailash.sdk.spi.SpecModule`) and `KailashSpecRegistrar` reconciles collisions + registers Jackson subtypes from that report. Without the sdk jar the control plane does not know your category. |
| agent (`kailash-agent` service) | the **driver jar** (+ the sdk jar it depends on) | drivers execute in the agent (`AgentDriverRegistry` collects the driver beans; `AgentSpecModules` runs the same ServiceLoader spec discovery on the agent side for acquire routing). The eleven first-party drivers are compile-time dependencies inside the agent fat jar (`AgentDriverConfiguration` assembles them). |
| embedded (single combined image) | **both jars** | the combined image is built from the app image and hosts the embedded agent in the same JVM — both discovery paths share one classpath and one `/plugins` directory. |

1. **Build the jars** — `mvn package` produces the sdk jar + driver jar (+
   any plugin-specific runtime dependency jars).
2. **Create the plugin directory** — a directory next to the compose file
   (for example `plugins/`), holding the jar(s) your topology needs from the
   table above.
3. **Mount it** — in the stack's `docker-compose.yml`, mount the directory
   read-only at `/plugins` on the services your topology needs (the compose
   files mark the agent-side spot with a commented line):

   ```yaml
   services:
     kailash:                    # engine — spec discovery (sdk jar)
       volumes:
         #- ./plugins:/plugins:ro
     kailash-agent:              # agent — driver execution (driver jar)
       volumes:
         #- ./plugins:/plugins:ro
   ```

   Loader mechanics per image: the **kailash-app image** ships the Spring Boot
   `PropertiesLauncher` with `LOADER_PATH=/plugins` set in its Dockerfile — the
   engine mount works as shipped. The **combined embedded image** is built
   `FROM` the app image, so it inherits the same `/plugins` loader path and
   loads both jars from one mount. The **kailash-agent image** bundles the
   first-party drivers inside its fat jar (`BOOT-INF/lib`); its compose files
   carry the same commented `./plugins` mount as the designated spot for
   third-party driver jars. **Plugins load on restart — no hot reload, no hot
   unload.**
4. **Restart kailash** — restart the compose stack (down + up, see the
   [Compose Stack Reference](../administration/compose-stack.md)).
5. **Enable your category** — new categories start **disabled** (the
   `kailash.plugin.<cat>.enabled` baseline defaults to `false`): set the env
   baseline in your compose file or flip it at runtime via the enable endpoint
   ([Instances & Enablement](../administration/instances-and-enablement.md)).
   While disabled the category is visible but acquire answers 400.
6. **Verify control-plane sdk discovery** — `GET /api/categories` should list
   the category with `supportedVersions`, `sdkVersion`, and `enabled`.
   This does not prove that the agent's driver is usable.
7. **Declare instances** — every category needs at least one healthy
   declared instance before it can serve acquires (there is no instanceless
   path and no registration REST): add the instance to the agent's `agent.yml`
   (name/category/version/endpoint/admin credentials/capacity — the schema in
   [Instances & Enablement](../administration/instances-and-enablement.md)),
   restart the agent, and its register reports it. Ready when the
   instance shows up under `GET /api/categories/<cat>/instances` with
   `healthy=true`.

## Startup reconciliation

Startup checks run separately on each host. Duplicate categories and version
conflicts prevent startup. A missing driver has different outcomes depending
on instance declarations and later operations; it is not one uniform startup
check. The rules are:

| Host | Rule | Outcome |
|---|---|---|
| engine — spec report collision | two spec reports (sdk jars) declaring the same category id | refuses to start |
| engine — classpath version conflict | the same artifact at multiple versions on the engine classpath | refuses to start |
| agent — driver collision | two driver beans registering the same `categoryId()` | refuses to start |
| agent — missing driver | sdk metadata exists but there is no local driver bean | not uniformly a startup failure: the reported version list is `null`, so a declared non-null version may cause registration rejection. With a null version and other checks satisfied, registration can succeed, but heartbeats report unhealthy and category operations fail. |

Engine↔agent sdk consistency is a release discipline, not a runtime check:
both images are built from the same repository revision, so matching releases
is an operations rule (stop the agent before upgrading the control plane,
start the new agent afterwards).

Do not verify a plugin solely by process startup or the category list. Confirm
that the correct hosts load the sdk and driver, that the instance registers and
is healthy, and then exercise acquire/use/release. For startup failures, inspect
the reported duplicate-category or version-conflict rule. For runtime failures,
check the driver and instance configuration.
