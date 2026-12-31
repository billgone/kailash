# kailash-client-js

JavaScript (ESM) client for [kailash](https://github.com/billgone/kailash) — a
test-resource control plane that hands out isolated, short-lived infrastructure
resources (PostgreSQL schemas, Elasticsearch indices, Redis databases, MinIO
buckets, Hatchet tenants, MySQL databases, RabbitMQ vhosts, Chrome contexts)
as *slots* acquired from a pool of registered instances.

The package contains a fully generated API layer (openapi-generator
`javascript` generator: superagent-based api classes + models) plus a thin
hand-written facade, `KailashClient`, which is the recommended entry point.

## Installation

```bash
npm install kailash-client-js
```

## Quickstart

Point the client at a running kailash server (`http://localhost:18080` is the
default) and acquire a slot from the zero-dependency in-memory `demo` category
(note: `demo` is disabled by default on a stock deployment — a ROOT user can
enable it via `POST /api/categories/demo/enable`):

```js
import { KailashClient, Credentials } from "kailash-client-js/wrapper";

const client = await KailashClient.builder(
  "http://localhost:18080",
  Credentials.password("user", "password"),
).build();

const slot = await new Promise((resolve, reject) => {
  client.slots.acquire(
    {
      spec: {
        category: "demo",
        callerApp: "my-app",
        callerRun: "run-1",
        timeoutSeconds: 600,
      },
    },
    (err, data) => (err ? reject(err) : resolve(data)),
  );
});
console.log(slot.slotId, slot.urls);

// Release as soon as you are done — the TTL is only a safety net.
await new Promise((resolve, reject) => {
  client.slots.release(slot.slotId, (err) => (err ? reject(err) : resolve()));
});
```

## `KailashSlot`

`KailashSlot.acquire(client, request)` returns an object holding the acquired
`Slot` and exposes `slotId`, `resourceName`, `expiresAt`, and `release()`:

```js
import { KailashClient, Credentials } from "kailash-client-js/wrapper";
import { KailashSlot } from "kailash-client-js/slot";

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

The generated api methods are callback-style. `KailashSlot` wraps them in
promises, so acquisition and release use `await`. `KailashClient.builder()` is
synchronous and sends no requests; `await builder.build()` logs in when password
credentials are supplied and returns the facade. The `spec` object is a
polymorphic payload keyed by `category` — every category has its own shape.

**Consuming from Node vs a bundler**: the generated api layer uses
extensionless ESM imports (designed for bundler resolution). From a bundler
(webpack/vite/...) the main entry works out of the box; from plain Node use
the deep wrapper import `kailash-client-js/wrapper` and register a
resolve hook for extensionless imports (see the repository's
`test/extensionless-loader.mjs` for a minimal example).

## Authentication

kailash requires authentication on `/api/*` endpoints through Bearer tokens.
Construct every client through `KailashClient.builder(baseUrl, credentials)`.
Before applying credentials, `build()` removes every default header whose name
becomes `authorization` after lowercasing (for example `Authorization` or
`authorization`), including headers pre-set on an injected `ApiClient`:

- `Credentials.password(username, password)` sends one login request during
  `await build()` without any injected authentication header, then uses the
  returned Bearer token for subsequent requests. The client never sends HTTP Basic.
- `Credentials.token(token)` uses an existing Bearer token and does not log in.
- `Credentials.none()` clears every injected authentication header regardless of
  casing, leaves the client without authentication, and does not log in.
- Missing credentials throw `Error("kailash client: credentials is required")`
  from the synchronous `builder()` call.

`await client.logout()` revokes the current token and removes every client-managed
default header whose name is `authorization` regardless of casing; it never
restores Basic credentials. An explicit `await client.login(username, password)`
replaces the header with a new Bearer token.

## Error handling

Server errors can be normalized to a structured triple (`status`, `message`,
`messageKey`) for i18n/branching:

```js
import { KailashApiError, Credentials } from "kailash-client-js/wrapper";

try {
  await KailashClient.builder(
    "http://localhost:18080",
    Credentials.password("user", "wrong-password"),
  ).build();
} catch (e) {
  const err = KailashApiError.fromUnknown(e);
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

Set `builder.timeout(ms)` to change the generated `ApiClient` timeout in
milliseconds. It applies to the login request and generated business requests;
when omitted, the generated default remains 60000 ms (60 seconds). A custom
generated client can be supplied with `builder.apiClient(client)`.

```js
const client = await KailashClient.builder(
  "http://localhost:18080",
  Credentials.password("user", "password"),
)
  .timeout(30000)
  .build();
```

The client does not retry automatically. The fetch-based
`auditEventsExportStream()` has no total timeout and is not governed by
`ApiClient.timeout`; its caller owns reading or cancelling the returned stream.
See the [main README](https://github.com/billgone/kailash) for the full auth model,
error contract, and plugin/category documentation.

## Other clients

The same API is available as
[Java](https://github.com/billgone/kailash/tree/main/clients/kailash-client-java),
[Python](https://github.com/billgone/kailash/tree/main/clients/kailash-client-python),
[TypeScript](https://github.com/billgone/kailash/tree/main/clients/kailash-client-typescript),
[Rust](https://github.com/billgone/kailash/tree/main/clients/kailash-client-rust), and
[Go](https://github.com/billgone/kailash/tree/main/clients/kailash-client-go) clients.
