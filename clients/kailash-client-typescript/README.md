# kailash-client-ts

TypeScript client for [kailash](https://github.com/qiangyt/kailash) — a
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
import { KailashClient } from "kailash-client-ts";

const client = new KailashClient("http://localhost:18080", ["user", "password"]);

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
await client.slots.release({ slotId: slot.slotId! });
```

The `spec` field is a tagged union keyed by `category` — every category has its
own shape, e.g. `category: "postgresql"`, `category: "redis"`.

For advanced wiring (middleware chains, a custom `fetch`), build the generated
`Configuration` yourself and pass it to the generated API classes directly —
the kailash web UI consumes the client this way.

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

```ts
import { KailashApiError } from "kailash-client-ts";

try {
  await client.slots.acquire(request);
} catch (e) {
  const err = await KailashApiError.fromUnknown(e);
  console.log(err.status, err.message, err.messageKey);
}
```

## Timeouts and retries

The client does not impose its own timeouts or automatic retries — inject a
custom `fetchApi` (e.g. with `AbortSignal.timeout(...)`) via the third
constructor argument. See the
[main README](https://github.com/qiangyt/kailash) for the full auth model,
error contract, and plugin/category documentation.

## Other clients

The same API is available as
[Java](https://github.com/qiangyt/kailash/tree/main/clients/kailash-client-java),
[Python](https://github.com/qiangyt/kailash/tree/main/clients/kailash-client-python),
[JavaScript](https://github.com/qiangyt/kailash/tree/main/clients/kailash-client-javascript),
[Rust](https://github.com/qiangyt/kailash/tree/main/clients/kailash-client-rust), and
[Go](https://github.com/qiangyt/kailash/tree/main/clients/kailash-client-go) clients.
