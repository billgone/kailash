---
tags: [guide]
---

# pytest Fixtures

Put acquire and release in a pytest fixture so test functions receive a
prepared slot. The Python client has no pytest plugin; the two examples below
use `KailashClient` for a slot per test, or a session-wide slot restored before
each test. Install the client with the [Python guide](../clients/python.md).

## A function-scoped slot fixture

This fixture acquires one slot per test and releases its resource in teardown.
A failed assertion still runs the cleanup attempt in `finally`:

```python
import pytest
from kailash_client import AcquireRequest, Credentials, KailashClient, Slot, SlotSpec
from kailash_client.generated.models import PgSeedSpec, PgSlotSpec

@pytest.fixture(scope="session")
def kailash_client() -> KailashClient:
    return KailashClient.builder(
        "http://<your-host>:48080",
        Credentials.password("<user>", "<password>"),
    ).build()

@pytest.fixture
def pg_slot(kailash_client: KailashClient) -> Slot:
    slot: Slot = kailash_client.slots.acquire(
        AcquireRequest(
            spec=SlotSpec(
                PgSlotSpec(
                    schema_suffix="it",
                    caller_app="my-suite",
                    caller_run="local",
                    timeout_seconds=900,
                    seed=PgSeedSpec(
                        seed_sql=[
                            "CREATE TABLE t (id INT PRIMARY KEY, name VARCHAR(50))",
                            "INSERT INTO t VALUES (1, 'alpha')",
                        ]
                    ),
                )
            )
        )
    )
    try:
        yield slot
    finally:
        kailash_client.slots.release(slot.slot_id)
```

A test just asks for it:

```python
def test_lists_seeded_rows(pg_slot: Slot) -> None:
    assert pg_slot.resource_name.startswith("kg_")
    # connect with pg_slot.urls / pg_slot.credentials and assert away
```

Connecting needs nothing extra: pick the `urls` key matching your driver and
hand it over with `pg_slot.credentials` as returned —
`pg_slot.urls["sqlalchemyPsycopg2"]` for SQLAlchemy, `pg_slot.urls["libpqAuth"]`
for psycopg/psql — and every URL has `search_path` injected, so unqualified
SQL lands in the slot's schema. Only if you build the connection from
`pg_slot.connection` fields (host/port/db) do you set `search_path` yourself.

Keep these three details when adapting the fixture:

- the seed rides along in the acquire spec, so the fixture lands at
  `PROVISIONED` in one call — no separate provision step;
- `timeout_seconds` is required (server cap `kailash.slot.max-timeout`,
  default 1h). The example uses 900 seconds; choose it for the expected test
  or shared-fixture lifetime;
- release is in the `finally` after `yield`, so a failed assertion still
  triggers a release attempt.

## A session-scoped shared slot

One slot per test is the clean default, but acquiring per test costs seconds.
Sharing one slot across the session works if you reset it between tests —
that is what snapshots are for: acquire + seed once, snapshot the seeded
state, restore before every test.

```python
import pytest
from kailash_client import AcquireRequest, KailashClient, Slot, SlotSpec
from kailash_client.generated.models import PgSeedSpec, PgSlotSpec

@pytest.fixture(scope="session")
def shared_pg(kailash_client: KailashClient) -> dict:
    slot: Slot = kailash_client.slots.acquire(
        AcquireRequest(
            spec=SlotSpec(
                PgSlotSpec(
                    schema_suffix="shared",
                    caller_app="my-suite",
                    caller_run="local",
                    timeout_seconds=3600,  # must outlive the whole run
                    seed=PgSeedSpec(seed_sql=["CREATE TABLE t (id INT PRIMARY KEY)"]),
                )
            )
        )
    )
    snapshot = kailash_client.slots.snapshot(slot.slot_id)
    try:
        yield {"slot": slot, "snapshot_id": snapshot.snapshot_id}
    finally:
        kailash_client.slots.release(slot.slot_id)

@pytest.fixture
def pg(kailash_client: KailashClient, shared_pg: dict) -> Slot:
    kailash_client.snapshots.restore(shared_pg["snapshot_id"])
    return shared_pg["slot"]
```

A shared slot avoids repeated acquisition, but needs these test-level rules:

- **Set TTL for the whole session.** Once the sweeper reclaims an expired
  slot, later tests cannot keep using it. The example uses 3600 seconds, the
  default server cap; choose it for your session's expected duration.
- **Parallel workers cannot share one slot.** Under `pytest -n` (xdist),
  acquire a separate slot for each worker; the driver generates random resource
  names. Keep shared-slot suites serial.
- **A failed assertion still triggers a release attempt in the fixture's
  `finally`.** A forcibly terminated process may not run teardown; the sweeper
  reclaims unreleased slots after expiry.
- The snapshot here is a rollback target, not an archive — if you want every
  *run* to skip seeding entirely, acquire from a pre-made snapshot instead;
  see [Seeds & Snapshots](seeds-and-snapshots.md).

## What's next

The JUnit 5 counterpart of this lifecycle is in
[JUnit Integration Tests](junit-it.md); sharing one login across several
slots is in [Credential Groups](credential-groups.md).
