---
tags: [client]
---

# JavaScript

Choose this ESM client for JavaScript scripts or apps that don't need
TypeScript types. It uses superagent for requests and openapi-generator for
APIs and models, with `KailashClient` handling setup and authentication.
Direct Node execution needs a little more setup than a bundler; check the
loading instructions after installing.

## Installation

```bash
npm install kailash-client-js
```

The client version tracks the kailash release version — use the release that
matches your server. See the client README for where the current release is
published.

**Consuming from Node vs a bundler**: the generated api layer uses
extensionless ESM imports (designed for bundler resolution). From a bundler
(webpack/vite/…) the main entry works out of the box; from plain Node use the
deep wrapper import `kailash-client-js/wrapper` (shown below) and
register a resolve hook (Node module customization hooks) that maps the
extensionless imports to the corresponding `.js` files. A minimal hook is in
`clients/kailash-client-javascript/test/extensionless-loader.mjs` in this
repository. To register it before your script, create `register-loader.mjs`
with:

```js
import { register } from "node:module";
register("./extensionless-loader.mjs", import.meta.url);
```

Then run `node --import ./register-loader.mjs your-script.mjs`.

## Minimal example

The example acquires Redis, prints its URL, and releases in `finally`. It uses
the local full stack's `48080` port; standard uses `12080`, embedded `14080`.
The generated APIs use callbacks. For `await`, wrap calls in Promises as shown:

```js
import { Credentials, KailashClient } from "kailash-client-js/wrapper";

const client = await KailashClient.builder(
  "http://localhost:48080",
  Credentials.password("<user>", "<password>"),
).build();

const slot = await new Promise((resolve, reject) => {
  client.slots.acquire(
    {
      spec: { category: "redis", callerApp: "my-app", callerRun: "run-1", timeoutSeconds: 600 },
      idempotencyKey: "run-1:redis-main",
    },
    (err, data) => (err ? reject(err) : resolve(data)),
  );
});
try {
  console.log(slot.slotId, slot.urls.redis);
} finally {
  await new Promise((resolve, reject) => {
    client.slots.release(slot.slotId, (err) => (err ? reject(err) : resolve()));
  });
}
```

The `spec` object is a polymorphic payload keyed by `category` — every
category has its own shape, documented under
[Categories](../categories/redis.md).

The acquire request also takes the optional `idempotencyKey`: while the slot
bound to your key is alive, resending the same key with an unchanged spec
returns the existing slot instead of creating a second one. One key per
logical acquisition; semantics and recipes:
[Idempotent acquire](../concepts/slots-lifecycle.md#idempotent-acquire).

## `KailashSlot`

`KailashSlot.acquire(client, request)` returns the acquired slot and its
`release()` method. Read `slotId` and `resourceName` directly, or use `slot` for
the original generated DTO:

```js
import { Credentials, KailashClient } from "kailash-client-js/wrapper";
import { KailashSlot } from "kailash-client-js/slot";

const client = await KailashClient.builder(
  "http://localhost:48080",
  Credentials.password("<user>", "<password>"),
).build();

const resource = await KailashSlot.acquire(client, {
  spec: { category: "redis", callerApp: "my-app", callerRun: "run-1", timeoutSeconds: 600 },
  idempotencyKey: "run-1:redis-main",
});
try {
  console.log(resource.slotId, resource.resourceName);
} finally {
  await resource.release();
}
```

| State when `release()` is called | Result |
| --- | --- |
| `ACTIVE` | Atomically change to `RELEASING`, then call the server. Success changes the state to `RELEASED`; failure changes it back to `ACTIVE` and rethrows the original error. |
| `RELEASING` | Immediately throw `SlotStateError` with `state: "RELEASING"`, without sending a request. |
| `RELEASED` | Immediately throw `SlotStateError` with `state: "RELEASED"`, without sending a request. |

These are local state errors, not server API errors. `ACTIVE` only means the
client permits another request; it does not guarantee the server still has the
slot. The client neither reconciles automatically nor treats `404` as success.
`console.log(resource)` uses the redacted debug output: passwords and credentialed
`Auth` URLs show `***`, while the original DTO is unchanged.

Close every connection using the slot before calling `release()`;
`credentials` and `urls` may be absent, so check the fields your category needs.

## The `KailashClient` facade

The facade builds a generated `ApiClient`, sets its `basePath`, and exposes
every generated api as a property: `client.slots`, `client.snapshots`,
`client.categories`, `client.instances`, `client.users`, `client.auth`,
`client.slotList`, `client.probe`, `client.audit`, `client.cdp`.
Omitting `baseUrl` defaults to `http://localhost:18080`. `login` / `logout` are
wrapped in Promises by the facade.

## Authentication

Except for login, `/api/*` requests require authentication. Construct the
client with `await KailashClient.builder(baseUrl, credentials).build()`:

- `Credentials.password(username, password)` logs in once during `build()`;
  every later request carries the returned `Bearer` token. The server token
  lifetime is 12 hours.
- `Credentials.token(token)` skips login and sends the supplied token.
- `Credentials.none()` skips login and sends no authentication header.

Configure options such as `timeout(ms)` or `apiClient(client)` between
`builder(...)` and `build()`. After `await client.logout()` revokes the token,
the client sends no authentication header; call
`await client.login(username, password)` to authenticate again. A `401`
response does not trigger an automatic login.

The full model — ROOT/USER/AGENT roles and slot ownership — is in
[Auth & Ownership](../concepts/auth-ownership.md).

## Errors and timeouts

Server errors normalize to the `status` / `message` / `messageKey` triple:

```js
import { KailashApiError } from "kailash-client-js/wrapper";

try {
  await client.login("<user>", "<wrong-password>");
} catch (e) {
  const err = KailashApiError.fromUnknown(e);
  console.log(err.status, err.message, err.messageKey);
}
```

Requests use superagent's 60-second timeout by default. Change it with
`.timeout(ms)` between `builder(...)` and `build()`; use `.apiClient(client)`
there when you need to supply a custom generated `ApiClient`. Your code
decides whether to retry; the client doesn't retry automatically.
