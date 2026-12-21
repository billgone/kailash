# kailash-client-js

JavaScript (ESM) client for [kailash](https://github.com/qiangyt/kailash) — a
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

The generated api methods are callback-style. `KailashClient.builder()` is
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
See the [main README](https://github.com/qiangyt/kailash) for the full auth model,
error contract, and plugin/category documentation.

## Other clients

The same API is available as
[Java](https://github.com/qiangyt/kailash/tree/main/clients/kailash-client-java),
[Python](https://github.com/qiangyt/kailash/tree/main/clients/kailash-client-python),
[TypeScript](https://github.com/qiangyt/kailash/tree/main/clients/kailash-client-typescript),
[Rust](https://github.com/qiangyt/kailash/tree/main/clients/kailash-client-rust), and
[Go](https://github.com/qiangyt/kailash/tree/main/clients/kailash-client-go) clients.
