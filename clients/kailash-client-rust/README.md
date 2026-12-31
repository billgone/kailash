# kailash-client (Rust)

Rust client for [kailash](https://github.com/billgone/kailash) — a test-resource
control plane that hands out isolated, short-lived infrastructure resources
(PostgreSQL schemas, Elasticsearch indices, Redis databases, MinIO buckets,
Hatchet tenants, MySQL databases, RabbitMQ vhosts, Chrome contexts) as *slots*
acquired from a pool of registered instances.

The crate contains a fully generated API layer (openapi-generator `rust`
generator: reqwest-backed free functions + serde models) plus a thin
hand-written facade, `KailashClient`, which is the recommended entry point.
TLS defaults to rustls (no system OpenSSL dependency); the `native-tls`
feature flips back to the platform TLS stack.

## Installation

```toml
[dependencies]
kailash-client = "0.11.7"
tokio = { version = "1", features = ["macros", "rt-multi-thread"] }
```

## Quickstart

Point the client at a running kailash server (for example,
`http://localhost:18080`) and acquire a slot from the zero-dependency in-memory
`demo` category
(note: `demo` is disabled by default on a stock deployment — a ROOT user can
enable it via `POST /api/categories/demo/enable`):

```rust
use kailash_client::apis::slot_controller_api;
use kailash_client::models::{AcquireRequest, DemoSlotSpec, SlotSpec};
use kailash_client::Credentials;

#[tokio::main]
async fn main() -> Result<(), Box<dyn std::error::Error>> {
    let client = kailash_client::KailashClient::builder(
        "http://localhost:18080",
        Credentials::Password {
            username: "user".to_string(),
            password: "password".to_string(),
        },
    )
    .build()
    .await?;

    let request = AcquireRequest::new(SlotSpec::Demo(Box::new(DemoSlotSpec::new(
        "my-app".to_string(),
        "run-1".to_string(),
        600,
    ))));
    let slot = slot_controller_api::acquire(&client.configuration, request).await?;
    println!("{:?} {:?}", slot.slot_id, slot.urls);

    // Release as soon as you are done — the TTL is only a safety net.
    slot_controller_api::release(&client.configuration, &slot.slot_id).await?;
    Ok(())
}
```

## `KailashSlot`

`KailashSlot::acquire(&client, request).await` returns an object holding the
acquired `Slot` in `slot.slot` and adding `release()`:

```rust
use kailash_client::KailashSlot;

let slot = KailashSlot::acquire(&client, request).await?;
println!("{:?} {:?} {:?}", slot.slot.slot_id, slot.slot.resource_name, slot.slot.expires_at);

slot.release().await?;
```

Close every connection using the slot before calling `release()`. The
`release()` method has three local states: `ACTIVE` sends the release request and
becomes `RELEASED` on success; on failure it returns to `ACTIVE` and returns
`SlotReleaseError::Api` containing the original error, so the same instance can
retry. A call while `RELEASING` or after `RELEASED` returns
`SlotReleaseError::State(SlotStateError::Releasing)` or
`SlotReleaseError::State(SlotStateError::Released)`, without sending another
request. Cancelling the release future also restores `ACTIVE`, but cannot
undo a request already received by the server. `ACTIVE` only means the client
allows another request: the server may already have released the slot, and
404/409 are not treated as success.

`println!("{:?}", slot)` uses redacted debug output: credential values and
credential-bearing `Auth` URLs appear as `***`, while `slot.slot` remains the
unchanged response DTO. `slot.urls` and `slot.credentials` can be `None`;
validate the fields your category needs after acquiring, and call `release()`
if validation fails. The generated `slot_controller_api::acquire` / `release`
functions remain available for one-shot acquire/release without local state
tracking.

`SlotSpec` is a tagged enum (`SlotSpec::Demo`, `SlotSpec::Postgresql`,
`SlotSpec::Redis`, ...) — every category has its own spec struct.

## Authentication

kailash requires authentication on all `/api/*` endpoints. The facade sends
Bearer tokens and has no HTTP Basic path:

- `Credentials::Password { username, password }` logs in once during
  `KailashClient::builder(...).build().await` and sends the returned Bearer
  token on subsequent requests. Login failure fails `build()` and returns no
  client. Tokens expire after 12 hours on the server.
- `Credentials::Token(token)` does not log in; every request sends
  `Authorization: Bearer <token>`.
- `Credentials::None` does not log in and sends no `Authorization` header;
  it is only useful against endpoints or deployments that allow anonymous
  access.

`client.logout().await?` revokes the current token and clears the
`Authorization` header. It never falls back to Basic or logs in again. Call
`client.login(username, password).await?` explicitly to authenticate again.

## Error handling

Server errors can be normalized to a structured triple (`status`, `message`,
`message_key`) for i18n/branching; network-layer failures (reqwest/serde/io)
return `None` and remain the caller's business:

```rust
use kailash_client::KailashApiError;

match slot_controller_api::acquire(&client.configuration, request).await {
    Err(err) => {
        if let Some(api_err) = KailashApiError::of(&err) {
            eprintln!("{} {} {:?}", api_err.status, api_err.message, api_err.message_key);
        } else {
            return Err(err.into());
        }
    }
    Ok(slot) => println!("{:?}", slot.slot_id),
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

The client imposes no total timeout by default and performs no automatic
retries. To set a timeout for both login and business requests, configure the
builder before calling `build()`:

```rust
use std::time::Duration;

let client = kailash_client::KailashClient::builder(
    "http://localhost:18080",
    kailash_client::Credentials::Token("existing-token".to_string()),
)
.timeout(Duration::from_secs(30))
.build()
.await?;
```

`KailashClient` stores the Bearer token as a default header on the reqwest
client it builds. If you replace `configuration.client`, you also replace that
header and the configured timeout, so set both on your replacement client.
See the [main README](https://github.com/billgone/kailash) for the full auth
model, error contract, and plugin/category documentation.

## Other clients

The same API is available as
[Java](https://github.com/billgone/kailash/tree/main/clients/kailash-client-java),
[Python](https://github.com/billgone/kailash/tree/main/clients/kailash-client-python),
[TypeScript](https://github.com/billgone/kailash/tree/main/clients/kailash-client-typescript),
[JavaScript](https://github.com/billgone/kailash/tree/main/clients/kailash-client-javascript),
and [Go](https://github.com/billgone/kailash/tree/main/clients/kailash-client-go)
clients.
