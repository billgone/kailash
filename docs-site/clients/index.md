---
tags: [client]
---

# Clients

Put acquisition and cleanup in your tests instead of preparing resources by
hand. Pick your language below: all six examples acquire a Redis slot, read its
connection details, and release it. The clients are generated from OpenAPI,
with hand-written entry points for connection and auth configuration. If your
language isn't listed, call the [REST API](rest-api.md) or generate a client
from the spec.

Replace `http://<your-host>:48080` and the account placeholders with your
configuration. Each example prints the Redis URL and releases the slot and
resource afterwards. It also sends `idempotencyKey` (`idempotency_key` in Python
and Rust): after a timeout, the same key and unchanged spec can retrieve the
still-valid slot rather than create another. See
[Idempotent acquire](../concepts/slots-lifecycle.md#idempotent-acquire) for the
full retry rules.

## The same call in six languages

=== "Java"

    ```java
    import com.wxcount.kailash.client.Credentials;
    import com.wxcount.kailash.client.KailashClient;
    import com.wxcount.kailash.client.api.SlotControllerApi;
    import com.wxcount.kailash.plugin.redis.RedisSlotSpec;
    import com.wxcount.kailash.sdk.dto.AcquireRequest;
    import com.wxcount.kailash.sdk.dto.Slot;
    import com.wxcount.kailash.sdk.dto.WhenFull;

    KailashClient client = KailashClient.builder(
        "http://<your-host>:48080", Credentials.password("<user>", "<password>"))
        .build();
    SlotControllerApi slots = new SlotControllerApi(client);

    RedisSlotSpec spec = new RedisSlotSpec(null);
    spec.setCallerApp("my-app");
    spec.setCallerRun("run-1");
    spec.setTimeoutSeconds(600);

    Slot slot = slots.acquire(
        new AcquireRequest(spec, null, WhenFull.FAIL_FAST, null, "run-1:redis-main"));
    try {
        System.out.println(slot.slotId() + " -> " + slot.urls().get("redis"));
    } finally {
        slots.release(slot.slotId());
    }
    ```

=== "Python"

    ```python
    from kailash_client import AcquireRequest, Credentials, KailashClient, RedisSlotSpec, Slot, SlotSpec

    client = KailashClient.builder(
        "http://<your-host>:48080",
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

=== "TypeScript"

    ```ts
    import { Credentials, KailashClient } from "kailash-client-ts";

    const client = await KailashClient.builder(
      "http://<your-host>:48080",
      Credentials.password("<user>", "<password>"),
    ).build();

    const slot = await client.slots.acquire({
      acquireRequest: {
        spec: { category: "redis", callerApp: "my-app", callerRun: "run-1", timeoutSeconds: 600 },
        idempotencyKey: "run-1:redis-main",
      },
    });
    try {
      console.log(slot.slotId, slot.urls.redis);
    } finally {
      await client.slots.release({ slotId: slot.slotId! });
    }
    ```

=== "JavaScript"

    ```js
    import { Credentials, KailashClient } from "kailash-client-js/wrapper";

    const client = await KailashClient.builder(
      "http://<your-host>:48080",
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

=== "Go"

    ```go
    package main

    import (
        "context"
        "fmt"
        "log"

        kailashclient "github.com/billgone/kailash/clients/kailash-client-go"
    )

    func main() {
        ctx := context.Background()
        b := kailashclient.NewKailashClientBuilder(
            "http://<your-host>:48080",
            kailashclient.Password("<user>", "<password>"),
        )
        client, err := b.Build(ctx)
        if err != nil {
            log.Fatal(err)
        }

        request := kailashclient.AcquireRequest{
            Spec: kailashclient.RedisSlotSpecAsSlotSpec(
                kailashclient.NewRedisSlotSpec("my-app", "run-1", 600),
            ),
            IdempotencyKey: kailashclient.PtrString("run-1:redis-main"),
        }
        slot, _, err := client.SlotControllerAPI.Acquire(ctx).AcquireRequest(request).Execute()
        if err != nil {
            log.Fatal(err)
        }
        defer func() {
            if _, err := client.SlotControllerAPI.Release(ctx, slot.GetSlotId()).
                Execute(); err != nil {
                log.Print(err)
            }
        }()
        fmt.Println(slot.GetSlotId(), slot.GetUrls()["redis"])
    }
    ```

=== "Rust"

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

        slot_controller_api::release(&client.configuration, &slot.slot_id).await?;
        Ok(())
    }
    ```

## Pick your client

| Language | Package | Facade entry | Details |
| --- | --- | --- | --- |
| Java | `com.wxcount:kailash-client-java` (Maven) | generated `SlotControllerApi` + `KailashSlot` / `KailashSlotExtension` test fixtures | [Java](java.md) |
| Python | `kailash-client` (pip) | `KailashClient` / `KailashSlot` | [Python](python.md) |
| TypeScript | `kailash-client-ts` (npm) | `KailashClient` / `KailashSlot` | [TypeScript](typescript.md) |
| JavaScript | `kailash-client-js` (npm) | `KailashClient` / `KailashSlot` | [JavaScript](javascript.md) |
| Go | `github.com/billgone/kailash/clients/kailash-client-go` (go get) | `NewKailashClientBuilder` / `KailashClient` / `KailashSlot` | [Go](go.md) |
| Rust | `kailash-client` (cargo) | `KailashClient` / `KailashSlot` | [Rust](rust.md) |

The client version tracks the kailash release version — use the release that
matches your server; every published client is released in lockstep with the
server (the Go module is consumed from a repository checkout). Package
coordinates above are the ones stated in each client's README; see those
READMEs for where the current release is published.

## What every client shares

- **Full codegen plus a facade**: apis, models and runtime are generated from
  the OpenAPI spec and checked in; the hand-written facade only assembles the
  generated pieces and manages the `Authorization` header. (Java excepted: its
  api classes are generated, but the DTOs are reused from `kailash-sdk`
  instead of generated — see the Java page.)
- **The same auth model**: `Credentials.password(...)` (or the language's
  equivalent) logs in once during `build()`; later requests carry a `Bearer`
  token with a default server lifetime of 12h. `logout()` revokes it and clears
  the local authentication header; call `login()` to authenticate again. A
  `401` does not trigger automatic login. HTTP Basic is disabled by default.
  See [Auth & Ownership](../concepts/auth-ownership.md).
- **The same error shape**: server errors normalize to a
  `status` / `message` / `messageKey` triple, so you can branch on
  `messageKey` for error handling or localized messages.
- **No automatic retries; timeout defaults differ**: Java defaults to 10 seconds
  (`ApiClient.DEFAULT_TIMEOUT`), configurable with
  `KailashClient.builder(...).timeout(...)` before `build()`. The other client
  pages document their own builder timeout configuration. None of the clients
  retries automatically.
- **Slot lifecycle**: `KailashSlot` holds the acquired slot and exposes a
  three-state `release()` (`ACTIVE` → `RELEASING` → `RELEASED`) with redacted
  debug output. Server failures return it to `ACTIVE`; repeated calls during
  releasing or after release fail locally without another server request.
- **The same polymorphic spec**: the acquire `spec` is keyed by `category` —
  the per-category field shapes are documented under
  [Categories](../categories/redis.md).
