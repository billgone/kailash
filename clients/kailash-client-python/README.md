# kailash-client (Python)

Python client for [kailash](https://github.com/qiangyt/kailash) — a test-resource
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
from kailash_client import AcquireRequest, KailashClient, Slot, SlotSpec
from kailash_client.generated.models import DemoSlotSpec

client = KailashClient("http://localhost:18080", auth=("user", "password"))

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

`SlotSpec(...)` wraps one concrete spec (polymorphic oneOf); every category has
its own spec model, e.g. `PgSlotSpec`, `RedisSlotSpec`, `EsSlotSpec`.

## Authentication

kailash requires authentication on all `/api/*` endpoints (Basic or Bearer):

- `KailashClient(base_url, auth=(username, password))` sends HTTP Basic on
  every request.
- `client.login(username, password)` exchanges the credentials for a Bearer
  token (TTL 12h on the server) and uses it for subsequent requests;
  `client.logout()` revokes it and falls back to Basic (or clears the header
  if no Basic credentials were given).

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

## Timeouts and retries

The client does not impose its own request timeouts or automatic retries —
pass `_request_timeout=...` per call (otherwise requests run without an
explicit timeout). Connection-pool tuning (`connection_pool_maxsize`,
`retries`, `socket_options`, `proxy`) belongs on the generated `Configuration`
and is baked into the urllib3 pool when the `ApiClient` is constructed, so
pool options require building the generated `ApiClient` yourself instead of
the facade (`retries` controls urllib3's transport retries; set 0 to disable
them). See the
[main README](https://github.com/qiangyt/kailash) for the full auth model,
error contract, and plugin/category documentation.

## Other clients

The same API is available as
[Java](https://github.com/qiangyt/kailash/tree/main/clients/kailash-client-java),
[TypeScript](https://github.com/qiangyt/kailash/tree/main/clients/kailash-client-typescript),
[JavaScript](https://github.com/qiangyt/kailash/tree/main/clients/kailash-client-javascript),
[Rust](https://github.com/qiangyt/kailash/tree/main/clients/kailash-client-rust), and
[Go](https://github.com/qiangyt/kailash/tree/main/clients/kailash-client-go) clients.
