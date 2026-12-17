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
from kailash_client import AcquireRequest, KailashClient, RedisSlotSpec, Slot, SlotSpec

client = KailashClient("http://localhost:48080", auth=("<user>", "<password>"))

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

## The `KailashClient` facade

The facade assembles the generated `Configuration` / `ApiClient` and exposes
every generated api as an attribute: `client.slots`, `client.snapshots`,
`client.categories`, `client.instances`, `client.users`, `client.auth`,
`client.slot_list`, `client.probes`, `client.audit`, `client.cdp`.
Pass no `base_url` and it defaults to `http://localhost:18080`.

## Authentication

Except for login, `/api/*` requests require authentication. Use one of the
following methods:

- `KailashClient(base_url, auth=(username, password))` sends HTTP Basic on
  every request.
- `client.login(username, password)` exchanges the credentials for a Bearer
  token (12h TTL on the server) and uses it for subsequent requests;
  `client.logout()` revokes it and falls back to Basic (or clears the header
  if no Basic credentials were given).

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

To bound a call's duration, pass `_request_timeout=...` or configure the
urllib3 pool on the generated `Configuration`. The client sets no timeout
and does not retry for you.
