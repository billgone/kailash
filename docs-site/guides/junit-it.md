---
tags: [guide]
---

# JUnit Integration Tests

If each JUnit test class repeats acquisition, data setup, and cleanup, let the
fixtures in `kailash-client-java` handle that work. Choose
`KailashSlotExtension` for JUnit callbacks, or the `AutoCloseable` `KailashSlot`
when you need to control the timing yourself. Install the client first using
the [Java guide](../clients/java.md).

## The declarative way: `KailashSlotExtension`

Declare an `@RegisterExtension` field with your spec and connection settings.
Creating the extension does not make network requests. With password
credentials it logs in when `beforeAll` runs, or when you call `acquireNow()`;
`Credentials.token(...)` and `Credentials.none()` do not log in. The extension
acquires, restores, and releases through JUnit's callbacks:

```java
import com.wxcount.kailash.client.Credentials;
import com.wxcount.kailash.client.test.KailashSlotExtension;
import com.wxcount.kailash.plugin.pg.PgSeedSpec;
import com.wxcount.kailash.plugin.pg.PgSlotSpec;
import java.util.List;
import org.junit.jupiter.api.extension.RegisterExtension;

class OrdersRepositoryIT {

  static PgSlotSpec spec() {
    PgSlotSpec spec = new PgSlotSpec(
        "orders",
        new PgSeedSpec(List.of(
            "CREATE TABLE orders (id INT PRIMARY KEY, status VARCHAR(20))",
            "INSERT INTO orders VALUES (1, 'open')")));
    spec.setCallerApp("orders-it");
    spec.setCallerRun("local");
    spec.setTimeoutSeconds(900);
    return spec;
  }

  @RegisterExtension
  static KailashSlotExtension kailash =
      KailashSlotExtension.forSpec(
          "http://<your-host>:48080", spec(), Credentials.password("<user>", "<password>"));

  // @BeforeAll: build your own JDBC / ES / ... client from kailash.urls(),
  // kailash.credentials() and kailash.resourceName() — the fixtures deliberately
  // do not construct business clients for you.
}
```

What the callbacks do, in order:

- `beforeAll` — acquire the slot (provision included: the seed runs here),
  then immediately snapshot it. That snapshot is the baseline every test
  starts from.
- `beforeEach` — restore the data covered by the baseline snapshot. Limits on
  structural changes and other details depend on the category; see
  [Snapshots](../concepts/snapshots.md).
- `afterAll` — release (the underlying schema/index/… is
  dropped too) and close the HTTP client.

Accessors you use in your own `@BeforeAll`: `urls()` (the ready-made
connection strings, keyed per client), `connection()` (the structured
connection fields), `resourceName()` (schema / index / tenant name), and
`credentials()` (username+password, or token for hatchet). `urls()`,
`connection()` and `credentials()` return `null` before the acquire happens —
which is normally `beforeAll`.

If you don't need restore before every test, choose one of these variants:

- `forSpec(baseUrl, spec, restoreEnabled, credentials)` — still snapshots at
  acquire, but skips the per-test restore. For suites that seed their own
  per-class fixture in `@BeforeAll` and share it across tests.
- `forSpecWithoutSnapshot(baseUrl, spec, credentials)` — no snapshot at
  all. For suites that only need the connection and the lifecycle (e.g. tests of
  the management surface itself). Calling `restore()` on such a slot fails
  fast.

Behavior worth knowing:

- **Failures are loud.** A missing `slotId`/`snapshotId` in the server
  response is an `AssertionError`; a failing release propagates out of
  `afterAll`. Nothing is swallowed or retried behind your back.
- **`@Nested` classes share the outer slot.** A static `@RegisterExtension` is
  inherited by nested test classes, and the extension releases only when the
  outermost container finishes — so inner classes never see a half-closed
  client.
- **Spring `@DynamicPropertySource` runs before `beforeAll`.** If a property
  (say, a datasource URL) needs the slot's connection at context-refresh time,
  call `kailash.acquireNow()` inside the `@DynamicPropertySource` method first
  — it acquires immediately and is idempotent, so `beforeAll` later skips.

## The manual way: `KailashSlot`

Manage `KailashSlot` directly if you don't use JUnit callbacks or want to keep
the fixture in your own static holder:

```java
import com.wxcount.kailash.client.Credentials;
import com.wxcount.kailash.client.test.KailashSlot;

KailashSlot slot = KailashSlot.acquire(
    "http://<your-host>:48080", spec(), Credentials.password("<user>", "<password>"));
try {
  // slot.urls(), slot.resourceName(), slot.credentials() ...
  slot.restore();   // roll back to the acquire-time snapshot
} finally {
  slot.close();     // release + close the HTTP client
}
```

`KailashSlot.acquireWithoutSnapshot(...)` mirrors the extension's
no-snapshot path; its `restore()` fails fast by design.

## Picking the TTL

`timeoutSeconds` is required and must not exceed `kailash.slot.max-timeout`
(default 1h). The example uses **900 seconds**; choose a value for the expected
runtime of the whole test class, not one method. Normally the extension's
`afterAll` (or your `finally`) releases the slot. If the process crashes without
releasing it, a background task reclaims it after expiry.

## What's next

The same lifecycle from pytest is in [pytest Fixtures](pytest-fixtures.md);
what a snapshot captures and how quotas work is in
[Seeds & Snapshots](seeds-and-snapshots.md).
