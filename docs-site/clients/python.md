---
tags: [client]
---

# Python

Start with `KailashClient` to manage slots from pytest or a Python script.
It configures the generated API classes for you; requests still use pydantic
v2 models. For lower-level configuration, use the APIs and models in
`kailash_client.generated` directly. Python 3.10+ is required.

## Installation

```bash
pip install kailash-client
```

The client version tracks the kailash release version — use the release that
matches your server. See the client README for where the current release is
published.

## Minimal example

Try acquiring a Redis slot, printing its URL, and releasing it in `finally`.
The example connects to the local full stack on `48080`; use `12080` for
standard or `14080` for embedded.

```python
from kailash_client import AcquireRequest, Credentials, KailashClient, RedisSlotSpec, Slot, SlotSpec

client = KailashClient.builder(
    "http://localhost:48080",
    Credentials.password("<user>", "<password>"),
).build()

slot: Slot = client.slots.acquire(
    AcquireRequest(
        spec=SlotSpec(
            RedisSlotSpec(caller_app="my-app", caller_run="run-1", timeout_seconds=600)
        ),
        idempotency_key="run-1:redis-main",
    )
)
try:
    print(slot.slot_id, slot.urls["redis"])
finally:
    client.slots.release(slot.slot_id)
```

`SlotSpec(...)` wraps one concrete spec (a polymorphic oneOf); every category
has its own pydantic model — `PgSlotSpec`, `EsSlotSpec`, `RedisSlotSpec`,
`RedisPinnedSlotSpec`, `RedisNsSlotSpec`, … — importable from the package top
or from `kailash_client.generated.models` (models for newer categories land
with the client release that matches the server). The
per-category field shapes are documented under
[Categories](../categories/redis.md).

`AcquireRequest` also takes the optional `idempotency_key`. Python and Rust
both use this local field name; the JSON field is `idempotencyKey`. While the
slot bound to your key is alive, resending the same key with an unchanged spec
returns the existing slot instead of creating a second one. Use one key per
logical acquisition; semantics and examples:
[Idempotent acquire](../concepts/slots-lifecycle.md#idempotent-acquire).

## `KailashSlot`

`KailashSlot.acquire(client, acquire_request)` returns the acquired slot and
its `release()` method. Read `slot_id` and `resource_name` directly, or use
`slot` for the original generated DTO:

```python
from kailash_client import AcquireRequest, Credentials, KailashClient, KailashSlot, RedisSlotSpec, SlotSpec

client = KailashClient.builder(
    "http://localhost:48080",
    Credentials.password("<user>", "<password>"),
).build()

resource = KailashSlot.acquire(
    client,
    AcquireRequest(
        spec=SlotSpec(
            RedisSlotSpec(caller_app="my-app", caller_run="run-1", timeout_seconds=600)
        ),
        idempotency_key="run-1:redis-main",
    ),
)
try:
    print(resource.slot_id, resource.resource_name)
finally:
    resource.release()
```

| State when `release()` is called | Result |
| --- | --- |
| `ACTIVE` | Atomically change to `RELEASING`, then call the server. Success changes the state to `RELEASED`; failure changes it back to `ACTIVE` and rethrows the original error. |
| `RELEASING` | Immediately raise `SlotStateError` with `.state == "RELEASING"`, without sending a request. |
| `RELEASED` | Immediately raise `SlotStateError` with `.state == "RELEASED"`, without sending a request. |

`SlotStateError` subclasses `RuntimeError`; it is a local state error, not an
`ApiException`. `ACTIVE` only means the client permits another request; it does
not guarantee the server still has the slot. The client neither reconciles
automatically nor treats `404` as success. `print(resource)` uses the redacted
debug output: passwords and credentialed `Auth` URLs show `***`, while the
original DTO is unchanged.

Close every connection using the slot before calling `release()`;
`credentials` and `urls` may be absent, so check the fields your category needs.

## The `KailashClient` facade

The facade assembles the generated `Configuration` / `ApiClient` and exposes
every generated api as an attribute: `client.slots`, `client.snapshots`,
`client.categories`, `client.instances`, `client.users`, `client.auth`,
`client.slot_list`, `client.probes`, `client.audit`, `client.cdp`.
Pass no `base_url` and it defaults to `http://localhost:18080`.

## Authentication

Except for login, `/api/*` requests require authentication. Construct the
client with `KailashClient.builder(base_url, credentials).build()`:

- `Credentials.password(username, password)` logs in once during `build()`;
  every later request carries the returned `Bearer` token. The server token
  lifetime is 12 hours.
- `Credentials.token(token)` skips login and sends the supplied token.
- `Credentials.none()` skips login and sends no authentication header.

Configure options such as `timeout(seconds)` between `builder(...)` and
`build()`. After `client.logout()` revokes the token, the client sends no
authentication header; call `client.login(username, password)` to authenticate
again. A `401` response does not trigger an automatic login.

The full model — ROOT/USER/AGENT roles and slot ownership — is in
[Auth & Ownership](../concepts/auth-ownership.md).

## Errors and timeouts

Server errors normalize to the `status` / `message` / `message_key` triple:

```python
from kailash_client import KailashApiError
from kailash_client.generated.exceptions import ApiException

try:
    client.slots.acquire(request)
except ApiException as e:
    err = KailashApiError.from_api_exception(e)
    print(err.status, err.message, err.message_key)
```

Set a request timeout with `.timeout(seconds)` between `builder(...)` and
`build()`. It applies to the login request and every later request. The client
sets no timeout by default and does not retry automatically.
