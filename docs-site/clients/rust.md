---
tags: [client]
---

# Rust

Start Rust tests with `KailashClient` rather than managing authentication
headers on every call. Underneath, openapi-generator produces API functions
using reqwest for HTTP and serde for models. TLS defaults to rustls, without
system OpenSSL; enable `native-tls` if you need the platform TLS stack.

## Installation

```toml
[dependencies]
kailash-client = "X.Y.Z"
tokio = { version = "1", features = ["macros", "rt-multi-thread"] }
```

The client version tracks the kailash release version — use the release that
matches your server. See the client README for where the current release is
published.

## Minimal example

Acquire a Redis slot, print its URL, then release it. This example releases
at the end of `main`. Rust has no `finally`, so handle other exit paths when
adapting it to your tests as well.

```rust
use kailash_client::apis::slot_controller_api;
use kailash_client::models::{AcquireRequest, RedisSlotSpec, SlotSpec};
use kailash_client::Credentials;

#[tokio::main]
async fn main() -> Result<(), Box<dyn std::error::Error>> {
    let client = kailash_client::KailashClient::builder(
        "http://<your-host>:48080",
        Credentials::Password {
            username: "<user>".to_string(),
            password: "<password>".to_string(),
        },
    )
    .build()
    .await?;

    let mut request = AcquireRequest::new(SlotSpec::Redis(Box::new(RedisSlotSpec::new(
        "my-app".to_string(),
        "run-1".to_string(),
        600,
    ))));
    request.idempotency_key = Some("run-1:redis-main".to_string());
    let slot = slot_controller_api::acquire(&client.configuration, request).await?;
    println!("{:?} {:?}", slot.slot_id, slot.urls);

    let slot_id = slot.slot_id.clone().unwrap_or_default();
    slot_controller_api::release(&client.configuration, &slot_id).await?;
    Ok(())
}
```

`SlotSpec` is a tagged enum (`SlotSpec::Demo`, `SlotSpec::Postgresql`,
`SlotSpec::Redis`, …) — every category has its own spec struct. The
per-category field shapes are documented under
[Categories](../categories/redis.md).

`AcquireRequest` also carries the optional `idempotency_key`. Rust and Python
both use this local field name; the JSON field is `idempotencyKey`. While the
slot bound to your key is alive, resending the same key with an unchanged spec
returns the existing slot instead of creating a second one. Use one key per
logical acquisition; semantics and examples:
[Idempotent acquire](../concepts/slots-lifecycle.md#idempotent-acquire).

## The `KailashClient` facade

The facade holds a generated `Configuration` (`client.configuration`) that
every generated api function takes as its first argument —
`slot_controller_api::acquire(&client.configuration, request)`,
`snapshot_controller_api::restore(&client.configuration, ...)` — and manages
the `Authorization` header on the underlying reqwest client.

## Authentication

Except for login, `/api/*` requests require authentication. Construct the
client with `KailashClient::builder(base_url, credentials).build().await?`:

- `Credentials::Password { username, password }` logs in once during `build()`;
  every later request carries the returned `Bearer` token. The server token
  lifetime is 12 hours.
- `Credentials::Token(token)` skips login and sends the supplied token.
- `Credentials::None` skips login and sends no authentication header.

Configure options such as `.timeout(Duration::from_secs(30))` between
`builder(...)` and `build()`. After `client.logout().await?` revokes the token,
the client sends no authentication header; call
`client.login(username, password).await?` to authenticate again. A `401`
response does not trigger an automatic login.

The full model — ROOT/USER/AGENT roles and slot ownership — is in
[Auth & Ownership](../concepts/auth-ownership.md).

## Errors and timeouts

Server errors normalize to the `status` / `message` / `message_key` triple;
network-layer failures (reqwest/serde/io) return `None` and remain the
caller's business:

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

Set a request timeout with `.timeout(Duration::from_secs(30))` between
`builder(...)` and `build()`. It applies to the login request and every later
request. The Kailash client adds no timeout by default and does not retry
automatically.
