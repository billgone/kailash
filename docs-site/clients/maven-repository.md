---
tags: [client]
---

# Maven Repository

If Maven can't find a Kailash artifact, check the repository configuration and
version first. The public Pages repository below needs no account or token.
It provides parent POMs, `kailash-sdk`, `kailash-client-java`, `kailash-test`,
every plugin's sdk/driver pair except demo, and the `kailash-cdp-relay` and
`kailash-redis-common` libraries:

```text
https://billgone.github.io/maven/
```

It is anonymous: no account, no token — an ordinary Maven directory tree
served over plain HTTPS.

## Pages vs Maven Central

Every kailash release is published to the Pages repository. A curated subset
of releases is later republished to Maven Central. The Central upload never
rebuilds from source: it re-downloads the files recorded in the Pages release
manifest, verifies each file's SHA-256, and repacks the same bytes — a
version that exists in both places is byte-identical.

In practice:

- **Pages always has the newest release** — use it as the primary repository.
- **Central receives selected versions on a slower cadence** — if your build
  is pinned to one of those versions, Central works too.
- Configure both and your build resolves whichever carries the version you
  ask for.

## Repository configuration

Add the repository explicitly to your build. Dependency POMs don't include
`<repositories>` and won't add it for you. For just this project, put the
following in `pom.xml`:

```xml
<repositories>
    <repository>
        <id>wxcount-maven</id>
        <url>https://billgone.github.io/maven/</url>
    </repository>
</repositories>
```

User level — in `~/.m2/settings.xml`, for every build on the machine:

```xml
<settings xmlns="http://maven.apache.org/SETTINGS/1.0.0">
  <profiles>
    <profile>
      <id>wxcount-maven</id>
      <repositories>
        <repository>
          <id>wxcount-maven</id>
          <url>https://billgone.github.io/maven/</url>
        </repository>
      </repositories>
    </profile>
  </profiles>
  <activeProfiles>
    <activeProfile>wxcount-maven</activeProfile>
  </activeProfiles>
</settings>
```

Gradle (Kotlin DSL):

```kotlin
repositories {
    mavenCentral()
    maven { url = uri("https://billgone.github.io/maven/") }
}
```

## Fixed vs dynamic versions

Fixed versions (`X.Y.Z`) resolve straight from the directory tree — no
metadata involved. Dynamic versions (`[1.0,2.0)`, `1.+`, Gradle's
`latest.release`) read `maven-metadata.xml`, which the repository serves per
artifact and regenerates on every release. Gradle caches dynamic-version
resolution: when validating a freshly published release, run with
`--refresh-dependencies` or the cache may keep answering with the previous
version. `-SNAPSHOT` versions are not published at all.

## Verifying signatures

Each published POM or JAR—including sources, javadoc, and tests—has a detached
ASCII-armored `<file>.asc` signature. Maven and Gradle don't verify it
automatically; follow the steps below if your build requires signature checks.
The per-artifact `maven-metadata.xml` and checksums are regenerated on release
and are not signed.

The signing public key is published with the repository tools:

```bash
curl -fsSLO https://raw.githubusercontent.com/billgone/maven/master/tools/keys/wxcount-release.asc
gpg --show-keys --with-fingerprint wxcount-release.asc
```

The fingerprint must be:

```text
6C1F 74FA 8C76 8886 1CFD 653F F1D7 6E03 9925 D973
```

Import the key once, then verify a downloaded artifact pair:

```bash
gpg --import wxcount-release.asc
gpg --verify kailash-sdk-X.Y.Z.jar.asc kailash-sdk-X.Y.Z.jar
```

The publishing pipeline verifies every artifact signature before any file
lands in the repository — a `.asc` missing next to its artifact file would
be a publishing bug, not an optimization.

## The URL is not a permanent contract

`https://billgone.github.io/maven/` is the consumer URL for now. If the
repository ever migrates off GitHub Pages — the planned fallback is
Cloudflare R2 for capacity and bandwidth headroom — and no custom domain is
put in front, the base URL may change and builds must update their repository
configuration. A migration should preserve published versions and their contents.
Artifacts already cached locally usually do not need to be downloaded again.

## What is published

The group is `com.wxcount`. The Pages repository mirrors the release bundle:
`kailash-sdk` (including its `tests` classifier jar used by the
[plugin testing harness](../plugin-development/testing.md)),
`kailash-client-java`, `kailash-test`, the parent POMs, the
`kailash-cdp-relay` / `kailash-redis-common` shared libraries, and the
category plugin sdk/driver pairs of **every plugin except the demo plugin**
(the demo's source ships with the repository as the third-party plugin
template; its sdk/driver are deliberately excluded from publishing). Not
published here: the runtime/application modules (`kailash-app`,
`kailash-agent`, `kailash-agent-core`, `kailash-cdp-relay-app`, `kailash-web`,
`kailash-camellia`) and the Maven modules of the non-Java clients — those
modules are delivered through their own channels (Docker images, PyPI, npm,
crates.io, the Go module path), not through this Maven repository.
