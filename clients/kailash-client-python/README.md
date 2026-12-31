# kailash-client (Python)

Python client for [kailash](https://github.com/billgone/kailash) — a test-resource
control plane that hands out isolated, short-lived infrastructure resources
(PostgreSQL schemas, Elasticsearch indices, Redis databases, MinIO buckets,
Hatchet tenants, MySQL databases, RabbitMQ vhosts, Chrome contexts) as *slots*
acquired from a pool of registered instances.

The package ships two layers:

- a fully generated API/client layer (`kailash_client.generated`, pydantic v2
  models plus one typed API class per kailash controller), and
- a thin hand-written facade, `KailashClient`, which is the recommended entry
  point.

## Installation

```bash
pip install kailash-client
```

Requires Python 3.10+.

## Quickstart

Point the client at a running kailash server (`http://localhost:18080` is the
default) and acquire a slot from the zero-dependency in-memory `demo` category
(note: `demo` is disabled by default on a stock deployment — a ROOT user can
enable it via `POST /api/categories/demo/enable`):

```python
from kailash_client import AcquireRequest, Credentials, KailashClient, Slot, SlotSpec
from kailash_client.generated.models import DemoSlotSpec

client = KailashClient.builder(
    "http://localhost:18080", Credentials.password("user", "password")
).build()

slot: Slot = client.slots.acquire(
    AcquireRequest(
        spec=SlotSpec(
            DemoSlotSpec(
                caller_app="my-app",
                caller_run="run-1",
                timeout_seconds=600,
            )
        )
    )
)
print(slot.slot_id, slot.urls)

# Release as soon as you are done — the TTL is only a safety net.
client.slots.release(slot.slot_id)
```

## `KailashSlot`

`KailashSlot.acquire(client, request)` returns an object holding the acquired
`Slot` and exposes `slot_id`, `resource_name`, `expires_at`, and `release()`:

```python
from kailash_client import AcquireRequest, Credentials, KailashClient, KailashSlot, SlotSpec
from kailash_client.generated.models import DemoSlotSpec

client = KailashClient.builder(
    "http://localhost:18080", Credentials.password("user", "password")
).build()
slot = KailashSlot.acquire(
    client,
    AcquireRequest(
        spec=SlotSpec(
            DemoSlotSpec(
                caller_app="my-app",
                caller_run="run-1",
                timeout_seconds=600,
            )
        )
    ),
)
print(slot.slot_id, slot.resource_name, slot.expires_at)

try:
    print(slot)
finally:
    slot.release()
```

Close every connection using the slot before calling `release()`. The
`release()` method has three local states: `ACTIVE` sends the release request and
becomes `RELEASED` on success; on failure it returns to `ACTIVE` and rethrows
the original error, so the same instance can retry. A call while `RELEASING`
or after `RELEASED` raises `SlotStateError` with `.state` set to `"RELEASING"`
or `"RELEASED"`, without sending another request. `ACTIVE` only means the
client allows another request: the server may already have released the slot,
and 404/409 are not treated as success.

`print(slot)` uses redacted debug output: credential values and
credential-bearing `Auth` URLs appear as `***`, while `slot.slot` remains the
unchanged response DTO. `urls` and `credentials` can be absent; validate the
fields your category needs after acquiring, and call `release()` if validation
fails. The generated `client.slots.acquire` / `client.slots.release` APIs
remain available for one-shot acquire/release without local state tracking.

`SlotSpec(...)` wraps one concrete spec (polymorphic oneOf); every category has
its own spec model, e.g. `PgSlotSpec`, `RedisSlotSpec`, `EsSlotSpec`.

## Authentication

kailash `/api/*` endpoints require authentication. This client sends Bearer
tokens; it has no HTTP Basic request mode. Login exchanges the username and
password for a token:

- `KailashClient.builder(base_url, Credentials.password(username, password))`
  returns a builder without making a network request. `build()` logs in once
  (`POST /api/auth/login`) and uses the returned token for every later request.
  A login error propagates from `build()` and no client is returned.
- `Credentials.token(token)` skips login and sends the supplied Bearer token
  on every request (for example, a token issued by an external identity provider).
- `Credentials.none()` skips login and sends no `Authorization` header.

`client.login(username, password)` remains available, including after logout.
`client.logout()` revokes the current token and removes the `Authorization`
header; it does not fall back to Basic or log in again. A later request is sent
without authentication and receives the server's 401. Token expiry or revocation
also returns 401 to the caller: the client does not automatically log in again
or replay the request. Reuse `login(...)` or build a new client explicitly.

## Error handling

Server errors can be normalized to a structured triple (`status`, `message`,
`message_key`) for i18n/branching:

```python
from kailash_client import KailashApiError
from kailash_client.generated.exceptions import ApiException

try:
    client.slots.acquire(request)
except ApiException as e:
    err = KailashApiError.from_api_exception(e)
    print(err.status, err.message, err.message_key)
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

The facade imposes no request timeout by default and performs no automatic
retries. Set a timeout for every request (including the login request made by
`build()`) on the builder:

```python
client = (
    KailashClient.builder(
        "http://localhost:18080", Credentials.password("user", "password")
    )
    .timeout(30)
    .build()
)
```

The timeout is passed through the generated `ApiClient.call_api` as
`_request_timeout`. An explicit per-call `_request_timeout=...` still overrides
the builder value for that request. Connection-pool tuning
(`connection_pool_maxsize`, `retries`, `socket_options`, `proxy`) belongs on
the generated `Configuration` and is baked into the urllib3 pool when the
`ApiClient` is constructed; these options are not exposed by the facade
builder (`retries` controls urllib3's transport retries; set 0 to disable them).
See the [main README](https://github.com/billgone/kailash) for the full auth
model, error contract, and plugin/category documentation.

## Other clients

The same API is available as
[Java](https://github.com/billgone/kailash/tree/main/clients/kailash-client-java),
[TypeScript](https://github.com/billgone/kailash/tree/main/clients/kailash-client-typescript),
[JavaScript](https://github.com/billgone/kailash/tree/main/clients/kailash-client-javascript),
[Rust](https://github.com/billgone/kailash/tree/main/clients/kailash-client-rust), and
[Go](https://github.com/billgone/kailash/tree/main/clients/kailash-client-go) clients.
