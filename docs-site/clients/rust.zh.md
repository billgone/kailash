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

    let slot_id = slot.slot_id.clone().unwrap_or_default();
    slot_controller_api::release(&client.configuration, &slot_id).await?;
    Ok(())
}
```

`SlotSpec` 是 tagged enum（`SlotSpec::Demo`、`SlotSpec::Postgresql`、`SlotSpec::Redis` 等）——每个 category 有自己的 spec 结构体。各 category 的字段形态见 [Categories 章](../categories/redis.zh.md)。

`AcquireRequest` 还带可选的 `idempotency_key`。Rust 和 Python 的本地字段均使用这个名称，JSON 字段名为 `idempotencyKey`。键绑定的 slot 仍有效时，用同一个键和未修改的 spec 重发会返回既有 slot，不会再创建一个。每次独立获取使用一个键；语义与用法见[幂等 acquire](../concepts/slots-lifecycle.zh.md#idempotent-acquire)。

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
