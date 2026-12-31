---
tags: [client]
---

# Java

Java tests can call the generated APIs directly or let JUnit 5 fixtures handle
acquisition, restore, and release. The fixtures save repeated lifecycle code
when each test class needs prepared resources.

Requests and responses reuse `kailash-sdk` DTOs rather than generating another
model set. Resource-specific specs come from the corresponding plugin sdk.
Start by adding the Redis dependencies and trying one acquisition.

## Installation

Maven coordinates as stated in the client README:

```xml
<dependency>
    <groupId>com.wxcount</groupId>
    <artifactId>kailash-client-java</artifactId>
    <version>X.Y.Z</version>
</dependency>

<dependency>
    <groupId>com.wxcount</groupId>
    <artifactId>kailash-plugin-redis-sdk</artifactId>
    <version>X.Y.Z</version>
</dependency>
```

The redis family has one sdk artifact per category — `kailash-plugin-redis-sdk`
(`RedisSlotSpec`, `com.wxcount.kailash.plugin.redis`),
`kailash-plugin-redis-pinned-sdk` (`RedisPinnedSlotSpec`,
`com.wxcount.kailash.plugin.redispinned`) and `kailash-plugin-redis-ns-sdk`
(`RedisNsSlotSpec`, `com.wxcount.kailash.plugin.redisns`) — pick the one
matching the category you acquire.

The client version tracks the kailash release version — use the release that
matches your server. Artifacts are published to the public Maven repository:
for the repository configuration your build needs and how Pages differs from
Maven Central, see [Maven Repository](maven-repository.md).

## Minimal example

Acquire a `redis` slot, print its connection URL, release in `finally` (the form that also deprovisions the underlying resource):

```java
import com.wxcount.kailash.client.Credentials;
import com.wxcount.kailash.client.KailashClient;
import com.wxcount.kailash.client.api.SlotControllerApi;
import com.wxcount.kailash.plugin.redis.RedisSlotSpec;
import com.wxcount.kailash.sdk.dto.AcquireRequest;
import com.wxcount.kailash.sdk.dto.Slot;
import com.wxcount.kailash.sdk.dto.WhenFull;

KailashClient client = KailashClient.builder(
    "http://<your-host>:48080", Credentials.password("<user>", "<password>"))
    .build();
SlotControllerApi slots = new SlotControllerApi(client);

RedisSlotSpec spec = new RedisSlotSpec(null);
spec.setCallerApp("my-app");
spec.setCallerRun("run-1");
spec.setTimeoutSeconds(600);

Slot slot = slots.acquire(
    new AcquireRequest(spec, null, WhenFull.FAIL_FAST, null, "run-1:redis-main"));
try {
    System.out.println(slot.slotId() + " -> " + slot.urls().get("redis"));
} finally {
    slots.release(slot.slotId());
}
```

The concrete spec classes are ordinary DTOs with a per-category constructor
plus the base-field setters shown above — e.g. `PgSlotSpec` takes its
`schemaSuffix` in the constructor. Every category's spec shape is documented
under [Categories](../categories/redis.md).

`AcquireRequest` is a record whose fifth component is the optional
`idempotencyKey` (the shorter 1/2/3/4-argument constructors keep it null):
while the slot bound to your key is alive, resending the same key with an
unchanged spec returns the existing slot instead of creating a second one.
One key per logical acquisition; semantics and recipes:
[Idempotent acquire](../concepts/slots-lifecycle.md#idempotent-acquire).

Create the client with `KailashClient.builder(baseUrl, credentials)`. The
builder returns `KailashClient.Builder`, and `build()` returns a
`KailashClient`. `KailashClient` contains the shared `ApiClient`; it is not an
`ApiClient` subclass. Generated API classes accept `KailashClient` directly, so
`new SlotControllerApi(client)` needs no adapter. `build()` always installs the
Kailash serializer, which is why `Slot.connection` can be deserialized.

## Generated apis and the test fixtures

The generated layer is one api class per endpoint group —
`SlotControllerApi`, `SnapshotControllerApi`, `CategoryControllerApi`,
`InstanceControllerApi`, `AuthControllerApi`, `UserControllerApi`, and more —
each constructed over the shared `ApiClient` transport.

To avoid repeating acquire/restore/release in every test class, choose one
of these JUnit 5 fixtures:

- `KailashSlot` (manual, `AutoCloseable`) — one call acquires and snapshots.
  Use `acquire(client, spec)` to reuse a client you already own; `close()` does
  not close that client. `restore()` rolls the slot back to that snapshot before
  each test. `release()` releases only the slot: a server failure returns it to
  `ACTIVE` for retry, while calling it during `RELEASING` or after `RELEASED`
  throws `InternalErrorException` with `SystemErrorCode.ILLEGAL_STATE` without
  sending a request. `close()` calls `release()` and also closes a client created
  by the fixture itself, so a failed `close()` on that self-created-client path
  cannot be retried; use `acquire(client, spec)` and `release()` when retries
  matter. If acquire succeeds but validation or snapshot creation fails, the
  factory releases the slot and preserves the original failure.
- `KailashSlotExtension` (declarative) — the same lifecycle wired into JUnit
  callbacks, so the test class only declares:

```java
@RegisterExtension
static KailashSlotExtension kailash =
    KailashSlotExtension.forSpec(
        "http://<your-host>:48080", spec, Credentials.password("<user>", "<password>"));
```

`beforeAll` acquires and snapshots, `beforeEach` restores, `afterAll`
releases. For suites that only need the endpoint (no snapshot/restore) there
is `forSpecWithoutSnapshot`.

## Authentication

Except for login, `/api/*` requests require authentication. Construct the
client with `KailashClient.builder(baseUrl, credentials).build()`:

- `Credentials.password(username, password)` logs in once during `build()`;
  every later request carries the returned `Bearer` token. The server token
  lifetime is 12 hours.
- `Credentials.token(token)` skips login and sends the supplied token.
- `Credentials.none()` skips login and sends no authentication header.

Configure options such as `.timeout(...)` between `builder(...)` and
`build()`. After `client.logout()` revokes the token, the client sends no
authentication header; call `client.login(username, password)` to authenticate
again. A `401` response does not trigger an automatic login.

The full model — ROOT/USER/AGENT roles and slot ownership — is in
[Auth & Ownership](../concepts/auth-ownership.md).

## Errors and timeouts

4xx/5xx responses are mapped to exception types
(`UnauthorizedException`, `ForbiddenException`, …) carrying a
`RemoteErrorCode` (code, messageKey, httpStatus): catch `BaseException` and
read `getErrorCode().messageKey()` for branching or i18n — the same
`status` / `message` / `messageKey` triple the other clients normalize to.

The client built by `build()` defaults to a 10-second timeout
(`wxcount-common`'s `ApiClient.DEFAULT_TIMEOUT`). Override it before `build()`
with `.timeout(Timeout.ofSeconds(30))`; the same builder also supports
`.defaultHeader(name, value)` and `.errorMapper(mapper)`. The client does not
retry automatically.
