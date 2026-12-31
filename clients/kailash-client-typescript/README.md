# kailash-client-ts

TypeScript client for [kailash](https://github.com/billgone/kailash) — a
test-resource control plane that hands out isolated, short-lived infrastructure
resources (PostgreSQL schemas, Elasticsearch indices, Redis databases, MinIO
buckets, Hatchet tenants, MySQL databases, RabbitMQ vhosts, Chrome contexts)
as *slots* acquired from a pool of registered instances.

The package contains a fully generated API layer (typescript-fetch: apis +
models + runtime) plus a thin hand-written facade, `KailashClient`, which is
the recommended entry point.

## Installation

```bash
npm install kailash-client-ts
```

## Quickstart

Point the client at a running kailash server (`http://localhost:18080` is the
default) and acquire a slot from the zero-dependency in-memory `demo` category
(note: `demo` is disabled by default on a stock deployment — a ROOT user can
enable it via `POST /api/categories/demo/enable`):

```ts
import { Credentials, KailashClient } from "kailash-client-ts";

const client = await KailashClient.builder(
  "http://localhost:18080",
  Credentials.password("user", "password"),
).build();

const slot = await client.slots.acquire({
  acquireRequest: {
    spec: {
      category: "demo",
      callerApp: "my-app",
      callerRun: "run-1",
      timeoutSeconds: 600,
    },
  },
});
console.log(slot.slotId, slot.urls);

// Release as soon as you are done — the TTL is only a safety net.
await client.slots.release({ slotId: slot.slotId });
```

## `KailashSlot`

`KailashSlot.acquire(client, request)` returns an object holding the acquired
`Slot` and exposes `slotId`, `resourceName`, `expiresAt`, and `release()`:

```ts
import { Credentials, KailashClient, KailashSlot } from "kailash-client-ts";

const client = await KailashClient.builder(
  "http://localhost:18080",
  Credentials.password("user", "password"),
).build();
const slot = await KailashSlot.acquire(client, {
  spec: {
    category: "demo",
    callerApp: "my-app",
    callerRun: "run-1",
    timeoutSeconds: 600,
  },
});
console.log(slot.slotId, slot.resourceName, slot.expiresAt);

try {
  console.log(slot);
} finally {
  await slot.release();
}
```

Close every connection using the slot before calling `release()`. The
`release()` method has three local states: `ACTIVE` sends the release request and
becomes `RELEASED` on success; on failure it returns to `ACTIVE` and rethrows
the original error, so the same instance can retry. A call while `RELEASING`
or after `RELEASED` throws `SlotStateError` with `state` set to `"RELEASING"`
or `"RELEASED"`, without sending another request. `ACTIVE` only means the
client allows another request: the server may already have released the slot,
and 404/409 are not treated as success.

`console.log(slot)` uses redacted debug output: credential values and
credential-bearing `Auth` URLs appear as `***`, while `slot.slot` remains the
unchanged response DTO. `urls` and `credentials` can be absent; validate the
fields your category needs after acquiring, and call `release()` if validation
fails. The generated `client.slots.acquire` / `client.slots.release` APIs
remain available for one-shot acquire/release without local state tracking.

**Running directly in Node**: the generated `dist/index.js` uses extensionless
relative ESM imports. Node does not resolve these without a resolve hook that
adds `.js` or resolves `/index.js`; use a bundler, or register the minimal
hook from `clients/kailash-client-javascript/test/extensionless-loader.mjs`
before running the script, as described in the
[docs-site TypeScript guide](https://billgone.github.io/kailash/clients/typescript/).

The `spec` field is a tagged union keyed by `category` — every category has its
own shape, e.g. `category: "postgresql"`, `category: "redis"`.

For advanced wiring, configure a custom `fetch` and middleware on the builder
before calling `build()`:

```ts
const client = await KailashClient.builder(baseUrl, Credentials.token(bearerToken))
  .fetchApi(customFetch)
  .middleware(requestLogger)
  .build();
```

## Authentication

kailash requires authentication on all `/api/*` endpoints. The client supports
three credential kinds:

- `Credentials.password(username, password)` logs in once during `build()` and
  sends `Authorization: Bearer <token>` on every later request.
- `Credentials.token(token)` skips login and sends the supplied Bearer token on
  every request.
- `Credentials.none()` skips login and sends no `Authorization` header.

The client does not send HTTP Basic credentials. `await client.login(username,
password)` remains available for an explicit re-login, for example after
`await client.logout()`. Logout clears the current token without falling back to
Basic or logging in again. A business-request 401 is returned to the caller; the
client does not automatically re-login or replay the request.

## Error handling

Server errors can be normalized to a structured triple (`status`, `message`,
`messageKey`) for i18n/branching:

```ts
import { KailashApiError } from "kailash-client-ts";

try {
  await client.slots.acquire(request);
} catch (e) {
  const err = await KailashApiError.fromUnknown(e);
  console.log(err.status, err.message, err.messageKey);
}
```

In split deployments, the control-plane ↔ agent channel caps each text message
at 8 MiB (UTF-8). An oversized acquire/provision is rejected with `422
AGENT-1004` (`kailash.agent.message_too_large`); `args` carries `[bytes, limit,
target]`, where `target` names the operation type
(`ACQUIRE`, `PROVISION`, ...) and `bytes` is normally a worst-case shell
estimate (upper bound) for acquire; if the seed alone exceeds the limit, the
early rejection reports the seed's exact serialized size (a lower bound on the
complete message). For provision it is the real size. The request is not sent and the agent connection stays online.
Surface the code/messageKey/args and ask the caller to reduce the seed/spec;
do not retry the unchanged request. An oversized agent response returns `502
AGENT-1005` (`kailash.agent.response_too_large`); the instruction may already
have executed, so check the slot/resource state before retrying.

## Timeouts and retries

The client does not impose a default timeout or automatic retries. Set a
per-request timeout on the builder when needed:

```ts
const client = await KailashClient.builder(baseUrl, Credentials.password("user", "password"))
  .timeout(30_000)
  .build();
```

`timeout(ms)` applies to both the login request made by `build()` and later
business requests. It wraps the configured `fetchApi` with an `AbortController`
and clears the timer as soon as response headers arrive, so reading a streaming
response body is not cut off. If a request already provides its own
`init.signal`, the client leaves that signal unchanged. See the
[main README](https://github.com/billgone/kailash) for the full auth model,
error contract, and plugin/category documentation.

## Other clients

The same API is available as
[Java](https://github.com/billgone/kailash/tree/main/clients/kailash-client-java),
[Python](https://github.com/billgone/kailash/tree/main/clients/kailash-client-python),
[JavaScript](https://github.com/billgone/kailash/tree/main/clients/kailash-client-javascript),
[Rust](https://github.com/billgone/kailash/tree/main/clients/kailash-client-rust), and
[Go](https://github.com/billgone/kailash/tree/main/clients/kailash-client-go) clients.
