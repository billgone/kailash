---
tags: [client]
---

# Rust

Rust 测试可以从 `KailashClient` 开始，不必自己处理每次请求的认证头。底层 API 函数由
openapi-generator 生成，使用 reqwest 发送 HTTP 请求，数据模型使用 serde。
默认 TLS 是 rustls，不依赖系统 OpenSSL；需要平台 TLS 栈时启用 `native-tls` feature。

## 安装 { #installation }

```toml
[dependencies]
kailash-client = "X.Y.Z"
tokio = { version = "1", features = ["macros", "rt-multi-thread"] }
```

client 版本跟随 kailash 发版版本——用与你服务器一致的那个版本。当前版本发布到哪里，见 client README。

## 最小例子 { #minimal-example }

先申请 Redis slot，打印 URL，再释放。这里在 `main` 末尾调用 release；Rust 没有
`finally`，接入自己的测试时也要处理其他退出路径，避免遗漏清理。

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

`SlotSpec` 是 tagged enum（`SlotSpec::Demo`、`SlotSpec::Postgresql`、`SlotSpec::Redis` 等）——每个 category 有自己的 spec 结构体。各 category 的字段形态见 [Categories 章](../categories/redis.zh.md)。

`AcquireRequest` 还带可选的 `idempotency_key`。Rust 和 Python 的本地字段均使用这个名称，JSON 字段名为 `idempotencyKey`。键绑定的 slot 仍有效时，用同一个键和未修改的 spec 重发会返回既有 slot，不会再创建一个。每次独立获取使用一个键；语义与用法见[幂等 acquire](../concepts/slots-lifecycle.zh.md#idempotent-acquire)。

## `KailashSlot`

`KailashSlot::acquire(&client, request).await` 返回已申请的 slot，并提供 `release()`
方法。可以读 `slot.slot_id` 和 `slot.resource_name`，也可以用公开的 `slot` 字段取
原始生成层 DTO：

```rust
use kailash_client::models::{AcquireRequest, RedisSlotSpec, SlotSpec};
use kailash_client::{Credentials, KailashClient, KailashSlot};

#[tokio::main]
async fn main() -> Result<(), Box<dyn std::error::Error>> {
    let client = KailashClient::builder(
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
    let resource = KailashSlot::acquire(&client, request).await?;
    println!("{:?} {:?}", resource.slot.slot_id, resource.slot.resource_name);

    resource.release().await?;
    Ok(())
}
```

| 调 `release()` 时的状态 | 结果 |
| --- | --- |
| `ACTIVE` | 原子改成 `RELEASING`，再请求服务端；成功改成 `RELEASED`，失败改回 `ACTIVE` 并返回装有原错误的 `SlotReleaseError::Api`。 |
| `RELEASING` | 立即返回 `SlotReleaseError::State(SlotStateError::Releasing)`，不发请求。 |
| `RELEASED` | 立即返回 `SlotReleaseError::State(SlotStateError::Released)`，不发请求。 |

`SlotStateError` 是本地状态错误，不是服务端 API 错误。释放 future 被取消时，状态会
回到 `ACTIVE`，但已经发出的请求仍可能在服务端执行完。`ACTIVE` 只表示客户端允许
再次发起请求，不保证服务端还留着该 slot；client 不自动查询对账，也不把 `404`
当成功。`println!("{:?}", resource)` 使用脱敏后的调试输出：密码和带凭证的 `Auth`
URL 显示 `***`，原始 DTO 不变。

调用 `release()` 前先关闭所有使用该 slot 的连接；`slot.credentials` 和 `slot.urls`
可能是 `None`，按你的 category 检查需要的字段。

## `KailashClient` 门面 { #the-kailashclient-facade }

门面持有一个生成层 `Configuration`（`client.configuration`）——每个生成 api 函数的第一个参数都是它（`slot_controller_api::acquire(&client.configuration, request)`、`snapshot_controller_api::restore(&client.configuration, ...)`）——并管好底层 reqwest client 的 `Authorization` 头。

## 认证 { #authentication }

除登录端点外，`/api/*` 请求需要认证。用
`KailashClient::builder(base_url, credentials).build().await?` 创建 client：

- `Credentials::Password { username, password }` 在 `build()` 时登录一次，之后每个
  请求都带返回的 `Bearer` token。服务端 token 有效期为 12 小时。
- `Credentials::Token(token)` 不登录，直接发送给定的 token。
- `Credentials::None` 不登录，也不发送认证头。

`.timeout(Duration::from_secs(30))` 等配置放在 `builder(...)` 和 `build()` 之间。
`client.logout().await?` 吊销 token 后，client 不再发送认证头；要继续使用，调用
`client.login(username, password).await?` 重新登录。收到 `401` 不会自动重新登录。

完整模型——ROOT/USER/AGENT 三级角色与 slot ownership——见[认证与归属](../concepts/auth-ownership.zh.md)。

## 错误与超时 { #errors-and-timeouts }

服务端错误归一成 `status` / `message` / `message_key` 三个字段；网络层失败（reqwest/serde/io）返回 `None`，归调用方处理：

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

在 `builder(...)` 和 `build()` 之间调用 `.timeout(Duration::from_secs(30))` 设置
请求超时；登录请求和之后的每个请求都会使用它。Kailash client 缺省不额外设置超时，
也不会自动重试。
