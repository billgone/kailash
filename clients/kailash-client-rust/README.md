# kailash-client (Rust)

Rust client for [kailash](https://github.com/qiangyt/kailash) — a test-resource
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
kailash-client = "0.10.5"
tokio = { version = "1", features = ["macros", "rt-multi-thread"] }
```

## Quickstart

Point the client at a running kailash server (`http://localhost:18080` is the
default) and acquire a slot from the zero-dependency in-memory `demo` category
(note: `demo` is disabled by default on a stock deployment — a ROOT user can
enable it via `POST /api/categories/demo/enable`):

```rust
use kailash_client::apis::slot_controller_api;
use kailash_client::models::{AcquireRequest, DemoSlotSpec, SlotSpec};

#[tokio::main]
async fn main() -> Result<(), Box<dyn std::error::Error>> {
    let client = kailash_client::KailashClient::new(
        "http://localhost:18080",
        Some(("user", "password")),
    );

    let request = AcquireRequest::new(SlotSpec::Demo(Box::new(DemoSlotSpec::new(
        "my-app".to_string(),
        "run-1".to_string(),
        600,
    ))));
    let slot = slot_controller_api::acquire(&client.configuration, request).await?;
    println!("{:?} {:?}", slot.slot_id, slot.urls);

    // Release as soon as you are done — the TTL is only a safety net.
    let slot_id = slot.slot_id.clone().unwrap_or_default();
    slot_controller_api::release(&client.configuration, &slot_id).await?;
    Ok(())
}
```

`SlotSpec` is a tagged enum (`SlotSpec::Demo`, `SlotSpec::Postgresql`,
`SlotSpec::Redis`, ...) — every category has its own spec struct.

## Authentication

kailash requires authentication on all `/api/*` endpoints (Basic or Bearer):

- `KailashClient::new(base_url, Some((username, password)))` sends HTTP Basic
  on every request.
- `client.login(username, password).await?` exchanges the credentials for a
  Bearer token (TTL 12h on the server) and uses it for subsequent requests;
  `client.logout().await?` revokes it and falls back to Basic (or clears the
  header if no Basic credentials were given).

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

## Timeouts and retries

The client does not impose its own timeouts or automatic retries — build a
reqwest client with your own timeout and assign it to
`configuration.client`. Note that `KailashClient` stores Basic/Bearer
credentials as default headers on the reqwest client it builds — if you
replace `configuration.client`, set the same `Authorization` default header
on your client or every request will 401. See the
[main README](https://github.com/qiangyt/kailash) for the full auth model,
error contract, and plugin/category documentation.

## Other clients

The same API is available as
[Java](https://github.com/qiangyt/kailash/tree/main/clients/kailash-client-java),
[Python](https://github.com/qiangyt/kailash/tree/main/clients/kailash-client-python),
[TypeScript](https://github.com/qiangyt/kailash/tree/main/clients/kailash-client-typescript),
[JavaScript](https://github.com/qiangyt/kailash/tree/main/clients/kailash-client-javascript),
and [Go](https://github.com/qiangyt/kailash/tree/main/clients/kailash-client-go)
clients.
