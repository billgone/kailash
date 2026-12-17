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
import { KailashClient } from "kailash-client-js/wrapper";

const client = new KailashClient("http://localhost:18080", ["user", "password"]);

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

The generated api methods are callback-style; the facade wraps `login`/`logout`
in Promises. The `spec` object is a polymorphic payload keyed by `category` —
every category has its own shape.

**Consuming from Node vs a bundler**: the generated api layer uses
extensionless ESM imports (designed for bundler resolution). From a bundler
(webpack/vite/...) the main entry works out of the box; from plain Node use
the deep wrapper import `kailash-client-js/wrapper` and register a
resolve hook for extensionless imports (see the repository's
`test/extensionless-loader.mjs` for a minimal example).

## Authentication

kailash requires authentication on all `/api/*` endpoints (Basic or Bearer):

- `new KailashClient(baseUrl, [username, password])` sends HTTP Basic on every
  request.
- `await client.login(username, password)` exchanges the credentials for a
  Bearer token (TTL 12h on the server) and uses it for subsequent requests;
  `await client.logout()` revokes it and falls back to Basic (or clears the
  header if no Basic credentials were given).

## Error handling

Server errors can be normalized to a structured triple (`status`, `message`,
`messageKey`) for i18n/branching:

```js
import { KailashApiError } from "kailash-client-js/wrapper";

try {
  await client.login("user", "wrong-password");
} catch (e) {
  const err = KailashApiError.fromUnknown(e);
  console.log(err.status, err.message, err.messageKey);
}
```

## Timeouts and retries

The client does not impose its own timeouts or automatic retries — set
`apiClient.timeout` (superagent, default 60s) on the generated `ApiClient` you
pass to the facade. See the
[main README](https://github.com/qiangyt/kailash) for the full auth model,
error contract, and plugin/category documentation.

## Other clients

The same API is available as
[Java](https://github.com/qiangyt/kailash/tree/main/clients/kailash-client-java),
[Python](https://github.com/qiangyt/kailash/tree/main/clients/kailash-client-python),
[TypeScript](https://github.com/qiangyt/kailash/tree/main/clients/kailash-client-typescript),
[Rust](https://github.com/qiangyt/kailash/tree/main/clients/kailash-client-rust), and
[Go](https://github.com/qiangyt/kailash/tree/main/clients/kailash-client-go) clients.
