# kailash-client-java

Java client for [kailash](https://github.com/billgone/kailash) — a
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
    <version>0.11.7</version>
</dependency>

<dependency>
    <groupId>com.wxcount</groupId>
    <artifactId>kailash-plugin-demo-sdk</artifactId>
    <version>0.11.7</version>
</dependency>
```

The client version tracks the kailash release version.

## Quickstart

Point the client at a running kailash server (`http://localhost:18080` is the
default) and acquire a slot from the zero-dependency in-memory `demo` category
(note: `demo` is disabled by default on a stock deployment — a ROOT user can
enable it via `POST /api/categories/demo/enable`):

```java
import com.wxcount.kailash.client.Credentials;
import com.wxcount.kailash.client.KailashClient;
import com.wxcount.kailash.client.api.SlotControllerApi;
import com.wxcount.kailash.plugin.demo.DemoSlotSpec;
import com.wxcount.kailash.sdk.dto.AcquireRequest;
import com.wxcount.kailash.sdk.dto.Slot;

KailashClient client = KailashClient.builder(
        "http://localhost:18080", Credentials.password("user", "password"))
    .timeout(org.apache.hc.core5.util.Timeout.ofSeconds(30))
    .build();
SlotControllerApi slots = new SlotControllerApi(client);

DemoSlotSpec spec = new DemoSlotSpec("smoke-label", null);
spec.setCallerApp("my-app");
spec.setCallerRun("run-1");
spec.setTimeoutSeconds(600);

Slot slot = slots.acquire(new AcquireRequest(spec));
System.out.println(slot.slotId() + " -> " + slot.urls());

// Release as soon as you are done — the TTL is only a safety net.
slots.release(slot.slotId());
```

## `KailashSlot`

`KailashSlot.acquire(client, spec)` acquires a slot and an initial snapshot
while leaving the supplied `KailashClient` under the caller's control:

```java
import com.wxcount.kailash.client.test.KailashSlot;

KailashSlot slot = KailashSlot.acquire(client, spec);
System.out.println(slot.slotId() + " -> " + slot.resourceName());

try {
    System.out.println(slot);
} finally {
    slot.release();
}
```

Close every connection using the slot before calling `release()`. The
`release()` method has three local states: `ACTIVE` sends the release request and
becomes `RELEASED` on success; on failure it returns to `ACTIVE` and rethrows
the original exception, so the same instance can retry. A call while
`RELEASING` or after `RELEASED` throws
`InternalErrorException(SystemErrorCode.ILLEGAL_STATE)` without sending another
request. `ACTIVE` only means the client allows another request: the server may
already have released the slot, and 404/409 are not treated as success.

`toString()` uses redacted debug output: credential values and
credential-bearing `Auth` URLs appear as `***`, while `slot()` remains the
unchanged response DTO. `urls()` and `credentials()` can be absent; validate
the fields your category needs after acquiring, and call `release()` if
validation fails. If connection validation or the initial snapshot fails
after acquire, the fixture releases the slot before rethrowing the original
error.

`release()` only releases the slot. `close()` calls `release()` and also closes
the HTTP client when the fixture created it. After a failed `close()` on that
self-owned-client path, retrying is not possible; use
`acquire(client, spec)` and call `release()` separately when retryable cleanup
is required. The generated `SlotControllerApi.acquire` / `release` APIs remain
available for one-shot acquire/release without local state tracking.

`KailashClient.builder(url, credentials)` is the only public entry point. It
does not make network calls; `build()` logs in once for `Credentials.password`,
then sends `Authorization: Bearer <token>` on every later request. `build()`
returns `KailashClient` so callers can use the public `login(...)` / `logout()`
methods. The facade uses composition rather than extending `ApiClient`, so it
does not inherit the generic no-arg `builder()` or a Basic-auth path. Generated
APIs accept `KailashClient` directly; callers that need the generic transport
can use `client.apiClient()`. The builder also accepts `timeout(...)`,
`defaultHeader(...)`, and `errorMapper(...)`.
A bare `ApiClient.builder()` — the generic wxcount-common transport — does not
know the `Slot.connection` subclasses and throws `InvalidTypeIdException` on any
payload carrying `connection`, so do not construct the client that way. With no
plugin sdk on the classpath the mounted serializer degrades gracefully:
`connection` reads back as `null` (the pre-connection-redesign shape) instead of
throwing.

## Authentication

kailash requires authentication on all `/api/*` endpoints. The client supports
three credential values:

- `Credentials.password(username, password)` — `build()` calls
  `POST /api/auth/login` once and keeps the returned Bearer token (12h TTL on
  the server).
- `Credentials.token(token)` — no login; every request carries the given
  Bearer token.
- `Credentials.none()` — no login and no `Authorization` header.

There is no Basic-auth entry point. `login(username, password)` signs in again
after `logout()`; `logout()` revokes the current token and clears the client's
`Authorization` header, even if the logout endpoint returns an error. A 401 is
returned to the caller without an automatic login or replay.

`login(...)` and `logout()` only change authentication headers. They never
replace or close the underlying HTTP client, so an existing `SlotControllerApi`
(or any other generated API) remains usable: after `logout()` its requests are
anonymous, and after `login(...)` they carry the new Bearer token. The same is
true for a retained `client.exchange()` object. Login requests never carry the
previous `Authorization` header, and a failed explicit login leaves the current
authentication state unchanged. `Authorization` is owned by the credential
value; a same-named `defaultHeader(...)` is ignored regardless of letter case.

The transport defaults to a 10-second timeout. Override it before `build()`:

```java
KailashClient client = KailashClient.builder(url, Credentials.password(user, password))
    .timeout(org.apache.hc.core5.util.Timeout.ofSeconds(30))
    .defaultHeader("X-Trace-Id", "trace-1")
    .build();
```
## Error handling

- 4xx/5xx responses are mapped to `com.wxcount.common.exception` types
  (`UnauthorizedException`, `ForbiddenException`, ...) carrying
  `RemoteErrorCode` (code, messageKey, httpStatus) — catch `BaseException` and
  read `getErrorCode().messageKey()` for i18n/branching.

In split deployments, the control-plane ↔ agent channel caps each text message
at 8 MiB (UTF-8). An oversized acquire/provision is rejected with `422
AGENT-1004` (`kailash.agent.message_too_large`); `BaseException.getArgs()`
carries `[bytes, limit, target]`, where `target` names the operation type
(`ACQUIRE`, `PROVISION`, ...) and `bytes` is normally a worst-case shell
estimate (upper bound) for acquire; if the seed alone exceeds the limit, the
early rejection reports the seed's exact serialized size (a lower bound on the
complete message). For provision it is the real size. The request is
not sent and the agent
connection stays online. Surface the code/messageKey/args and ask the caller to
reduce the seed/spec; do not retry the unchanged request. An oversized agent
response returns `502 AGENT-1005` (`kailash.agent.response_too_large`); the
instruction may already have executed, so check the slot/resource state before
retrying.

## JUnit 5 integration-test facilities

For integration tests, `KailashSlot` (manual, `AutoCloseable`) and
`KailashSlotExtension` (declarative `@RegisterExtension`) manage the
acquire / per-test restore / release lifecycle for you:

```java
@RegisterExtension
static KailashSlotExtension kailash =
    KailashSlotExtension.forSpec(
        "http://localhost:18080", spec, Credentials.password("user", "password"));
```

## Other clients

The same API is available as
[Python](https://github.com/billgone/kailash/tree/main/clients/kailash-client-python),
[TypeScript](https://github.com/billgone/kailash/tree/main/clients/kailash-client-typescript),
[JavaScript](https://github.com/billgone/kailash/tree/main/clients/kailash-client-javascript),
[Rust](https://github.com/billgone/kailash/tree/main/clients/kailash-client-rust), and
[Go](https://github.com/billgone/kailash/tree/main/clients/kailash-client-go) clients.
See the [main README](https://github.com/billgone/kailash) for the full auth
model, error contract, and plugin/category documentation.
