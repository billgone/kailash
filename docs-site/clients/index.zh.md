---
tags: [client]
---

# 客户端

把资源申请和清理放进测试代码，就不用每次手动准备环境。先选你使用的语言：下面六个
例子做同一件事——申请 Redis slot、读取连接信息，再释放。client 从 OpenAPI 生成，
另有手写入口帮你配置连接和认证。没有合适的语言？可以直接调 [REST API](rest-api.zh.md)，
也可以用 OpenAPI spec 生成自己的 client。

先把示例里的 `http://<your-host>:48080` 和账号替换成你的配置。示例打印 Redis URL，
最后释放 slot 和底层资源。请求也带了 `idempotencyKey`（Python、Rust 用
`idempotency_key`）：调用超时后，同键、同 spec 重发可取回仍有效的 slot，避免重复创建。
完整重试规则见[幂等 acquire](../concepts/slots-lifecycle.zh.md#idempotent-acquire)。

## 同一个调用，六门语言 { #the-same-call-in-six-languages }

=== "Java"

    ```java
    import com.wxcount.common.rest.ApiClient;
    import com.wxcount.kailash.client.KailashApiClient;
    import com.wxcount.kailash.client.api.SlotControllerApi;
    import com.wxcount.kailash.plugin.redis.RedisSlotSpec;
    import com.wxcount.kailash.sdk.dto.AcquireRequest;
    import com.wxcount.kailash.sdk.dto.Slot;
    import com.wxcount.kailash.sdk.dto.WhenFull;

    ApiClient apiClient = KailashApiClient.builder()
        .baseUrl("http://<your-host>:48080")
        .basicAuth("<user>", "<password>")
        .build();
    SlotControllerApi slots = new SlotControllerApi(apiClient);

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
    from kailash_client import AcquireRequest, KailashClient, RedisSlotSpec, Slot, SlotSpec

    client = KailashClient("http://<your-host>:48080", auth=("<user>", "<password>"))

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
    import { KailashClient } from "kailash-client-ts";

    const client = new KailashClient("http://<your-host>:48080", ["<user>", "<password>"]);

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
    import { KailashClient } from "kailash-client-js/wrapper";

    const client = new KailashClient("http://<your-host>:48080", ["<user>", "<password>"]);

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

        kailashclient "github.com/qiangyt/kailash/clients/kailash-client-go"
    )

    func main() {
        ctx := context.Background()
        client := kailashclient.NewKailashClient("http://<your-host>:48080", "<user>", "<password>")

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

    #[tokio::main]
    async fn main() -> Result<(), Box<dyn std::error::Error>> {
        let client = kailash_client::KailashClient::new(
            "http://<your-host>:48080",
            Some(("<user>", "<password>")),
        );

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

## 选你的 client { #pick-your-client }

| 语言 | 包 | 门面入口 | 专页 |
| --- | --- | --- | --- |
| Java | `com.wxcount:kailash-client-java`（Maven） | 生成的 `SlotControllerApi` + `KailashSlot` / `KailashSlotExtension` 测试设施 | [Java](java.zh.md) |
| Python | `kailash-client`（pip） | `KailashClient` | [Python](python.zh.md) |
| TypeScript | `kailash-client-ts`（npm） | `KailashClient` | [TypeScript](typescript.zh.md) |
| JavaScript | `kailash-client-js`（npm） | `KailashClient` | [JavaScript](javascript.zh.md) |
| Go | `github.com/qiangyt/kailash/clients/kailash-client-go`（go get） | `NewKailashClient` / `KailashFacade` | [Go](go.zh.md) |
| Rust | `kailash-client`（cargo） | `KailashClient` | [Rust](rust.zh.md) |

client 版本跟随 kailash 发版版本——用与你服务器一致的那个版本；已发布的 client 包全部随服务端发版同步定版（Go module 从仓 checkout 消费）。上表坐标以各 client README 的表述为准；当前版本发布到哪里，见各 README。

## 每个 client 都一样的地方 { #what-every-client-shares }

- **全量生成 + 门面**：api、model、runtime 全部从 OpenAPI spec 生成入库；手写门面只负责把生成件组装起来、管好 `Authorization` 头。（Java 例外：api 类为生成物，DTO 直接复用 `kailash-sdk`，见 Java 页。）
- **同一认证模型**：local 模式可用用户名、密码发送 HTTP Basic，或通过 `login()` 换取 Bearer token（服务端默认有效时长 12h），通过 `logout()` 吊销。见[认证与归属](../concepts/auth-ownership.zh.md)。
- **同一错误形态**：服务端错误统一归一成 `status` / `message` / `messageKey` 三个字段——按 `messageKey` 选择错误处理方式或生成本地化提示。
- **不自动重试；超时缺省各有不同**：Java 默认 10 秒（`ApiClient.DEFAULT_TIMEOUT`），可用
  `KailashApiClient.builder().timeout(...)` 覆盖。其它 client 的超时配置见各语言专页。所有 client 都不会自动重试。
- **同一多态 spec**：acquire 的 `spec` 以 `category` 为鉴别字段——各 category 的字段形态见 [Categories 章](../categories/redis.zh.md)。
