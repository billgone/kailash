# kailash-client-java

Java client for [kailash](https://github.com/qiangyt/kailash) — a
test-resource control plane that hands out isolated, short-lived
infrastructure resources (PostgreSQL schemas, Elasticsearch indices, Redis
databases, MinIO buckets, Hatchet tenants, MySQL databases, RabbitMQ vhosts,
Chrome contexts) as *slots* acquired from a pool of registered instances.

The artifact contains generated api classes (openapi-generator with a custom
template: the slot-domain controllers implement the matching
`com.wxcount.kailash.sdk.api.*` interface while the Auth/User/Tenant/SlotList
invokers are plain delegating classes — all delegate to the
`com.wxcount.common.rest.ApiClient` transport)
plus JUnit 5 test facilities (`KailashSlot` / `KailashSlotExtension`) for
integration tests that consume shared slots.

Models are not generated — the api classes reuse the DTOs from
`com.wxcount:kailash-sdk`, and concrete slot specs (e.g. the demo spec used
below) live in the per-category plugin sdk artifacts
(`com.wxcount:kailash-plugin-demo-sdk`, ...).

## Installation

```xml
<dependency>
    <groupId>com.wxcount</groupId>
    <artifactId>kailash-client-java</artifactId>
    <version>0.10.5</version>
</dependency>

<dependency>
    <groupId>com.wxcount</groupId>
    <artifactId>kailash-plugin-demo-sdk</artifactId>
    <version>0.10.5</version>
</dependency>
```

The client version tracks the kailash release version.

## Quickstart

Point the client at a running kailash server (`http://localhost:18080` is the
default) and acquire a slot from the zero-dependency in-memory `demo` category
(note: `demo` is disabled by default on a stock deployment — a ROOT user can
enable it via `POST /api/categories/demo/enable`):

```java
import com.wxcount.common.rest.ApiClient;
import com.wxcount.kailash.client.KailashApiClient;
import com.wxcount.kailash.client.api.SlotControllerApi;
import com.wxcount.kailash.plugin.demo.DemoSlotSpec;
import com.wxcount.kailash.sdk.dto.AcquireRequest;
import com.wxcount.kailash.sdk.dto.Slot;

ApiClient apiClient = KailashApiClient.builder()
    .baseUrl("http://localhost:18080")
    .basicAuth("user", "password")
    .build();
SlotControllerApi slots = new SlotControllerApi(apiClient);

DemoSlotSpec spec = new DemoSlotSpec("smoke-label", null);
spec.setCallerApp("my-app");
spec.setCallerRun("run-1");
spec.setTimeoutSeconds(600);

Slot slot = slots.acquire(new AcquireRequest(spec));
System.out.println(slot.slotId() + " -> " + slot.urls());

// Release as soon as you are done — the TTL is only a safety net.
slots.release(slot.slotId());
```

`KailashApiClient.builder()` is the default entry point for the transport: it
pre-mounts the serializer that registers the `Slot.connection` polymorphic
subclasses (each category's connection class lives in its plugin sdk). A bare
`ApiClient.builder()` — the generic wxcount-common transport — does not know
those subclasses and throws `InvalidTypeIdException` on any payload carrying
`connection`, so do not construct the client that way. With no plugin sdk on
the classpath the mounted serializer degrades gracefully: `connection` reads
back as `null` (the pre-connection-redesign shape) instead of throwing.

## Authentication

kailash requires authentication on all `/api/*` endpoints (Basic or Bearer):

- `KailashApiClient.builder().basicAuth(username, password)` sends HTTP Basic on
  every request.
- `new AuthControllerApi(apiClient).login(new LoginRequest(username, password))`
  returns a `LoginResult` with a Bearer token (TTL 12h on the server) — apply
  it with `KailashApiClient.builder().bearerToken(token)`; `logout(...)` revokes it.
## Error handling

- 4xx/5xx responses are mapped to `com.wxcount.common.exception` types
  (`UnauthorizedException`, `ForbiddenException`, ...) carrying
  `RemoteErrorCode` (code, messageKey, httpStatus) — catch `BaseException` and
  read `getErrorCode().messageKey()` for i18n/branching.

## JUnit 5 integration-test facilities

For integration tests, `KailashSlot` (manual, `AutoCloseable`) and
`KailashSlotExtension` (declarative `@RegisterExtension`) manage the
acquire / per-test restore / release lifecycle for you:

```java
@RegisterExtension
static KailashSlotExtension kailash =
    KailashSlotExtension.forSpec("http://localhost:18080", spec, "user", "password");
```

## Other clients

The same API is available as
[Python](https://github.com/qiangyt/kailash/tree/main/clients/kailash-client-python),
[TypeScript](https://github.com/qiangyt/kailash/tree/main/clients/kailash-client-typescript),
[JavaScript](https://github.com/qiangyt/kailash/tree/main/clients/kailash-client-javascript),
[Rust](https://github.com/qiangyt/kailash/tree/main/clients/kailash-client-rust), and
[Go](https://github.com/qiangyt/kailash/tree/main/clients/kailash-client-go) clients.
See the [main README](https://github.com/qiangyt/kailash) for the full auth
model, error contract, and plugin/category documentation.
