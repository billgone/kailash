---
tags: [client]
---

# Python

在 pytest 或 Python 脚本里管理 slot，从 `KailashClient` 开始即可。它帮你配置生成的
API 类，调用时仍使用 pydantic v2 model。需要更底层的设置时，可以直接用
`kailash_client.generated` 中的 API 和 model。要求 Python 3.10+。

## 安装 { #installation }

```bash
pip install kailash-client
```

client 版本跟随 kailash 发版版本——用与你服务器一致的那个版本。当前版本发布到哪里，见 client README。

## 最小例子 { #minimal-example }

先申请一个 Redis slot，打印 URL，再在 `finally` 中释放。示例连接本机 full 栈的
`48080` 端口；用 standard 或 embedded 时分别改为 `12080`、`14080`。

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

`SlotSpec(...)` 包一个具体 spec（多态 oneOf）；每个 category 有自己的 pydantic model——`PgSlotSpec`、`EsSlotSpec`、`RedisSlotSpec`、`RedisPinnedSlotSpec`、`RedisNsSlotSpec` 等——从包顶层或 `kailash_client.generated.models` 导入均可（新 category 的 model 会随对应服务器版本的 client 一起发布）。各 category 的字段形态见 [Categories 章](../categories/redis.zh.md)。

`AcquireRequest` 还接受可选的 `idempotency_key`。Python 和 Rust 的本地字段均使用这个名称，JSON 字段名为 `idempotencyKey`。键绑定的 slot 仍有效时，用同一个键和未修改的 spec 重发会返回既有 slot，不会再创建一个。每次独立获取使用一个键；语义与用法见[幂等 acquire](../concepts/slots-lifecycle.zh.md#idempotent-acquire)。

## `KailashSlot`

`KailashSlot.acquire(client, acquire_request)` 返回已申请的 slot，并提供 `release()`
方法。可以直接读 `slot_id` 和 `resource_name`，也可以用 `slot` 取原始生成层 DTO：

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

| 调 `release()` 时的状态 | 结果 |
| --- | --- |
| `ACTIVE` | 原子改成 `RELEASING`，再请求服务端；成功改成 `RELEASED`，失败改回 `ACTIVE` 并原样抛出错误。 |
| `RELEASING` | 立即抛 `.state == "RELEASING"` 的 `SlotStateError`，不发请求。 |
| `RELEASED` | 立即抛 `.state == "RELEASED"` 的 `SlotStateError`，不发请求。 |

`SlotStateError` 继承 `RuntimeError`，是本地状态错误，不是 `ApiException`。`ACTIVE`
只表示客户端允许再次发起请求，不保证服务端还留着该 slot；client 不自动查询对账，
也不把 `404` 当成功。`print(resource)` 使用脱敏后的调试输出：密码和带凭证的 `Auth`
URL 显示 `***`，原始 DTO 不变。

调用 `release()` 前先关闭所有使用该 slot 的连接；`credentials` 和 `urls` 可能缺失，
按你的 category 检查需要的字段。

## `KailashClient` 门面 { #the-kailashclient-facade }

门面组装生成层的 `Configuration` / `ApiClient`，并把每个生成 api 挂成属性：`client.slots`、`client.snapshots`、`client.categories`、`client.instances`、`client.users`、`client.auth`、`client.slot_list`、`client.probes`、`client.audit`、`client.cdp`。不传 `base_url` 时缺省 `http://localhost:18080`。

## 认证 { #authentication }

除登录端点外，`/api/*` 请求需要认证。用
`KailashClient.builder(base_url, credentials).build()` 创建 client：

- `Credentials.password(username, password)` 在 `build()` 时登录一次，之后每个
  请求都带返回的 `Bearer` token。服务端 token 有效期为 12 小时。
- `Credentials.token(token)` 不登录，直接发送给定的 token。
- `Credentials.none()` 不登录，也不发送认证头。

`timeout(seconds)` 等配置放在 `builder(...)` 和 `build()` 之间。`client.logout()`
吊销 token 后，client 不再发送认证头；要继续使用，调用
`client.login(username, password)` 重新登录。收到 `401` 不会自动重新登录。

完整模型——ROOT/USER/AGENT 三级角色与 slot ownership——见[认证与归属](../concepts/auth-ownership.zh.md)。

## 错误与超时 { #errors-and-timeouts }

服务端错误归一成 `status` / `message` / `message_key` 三个字段：

```python
from kailash_client import KailashApiError
from kailash_client.generated.exceptions import ApiException

try:
    client.slots.acquire(request)
except ApiException as e:
    err = KailashApiError.from_api_exception(e)
    print(err.status, err.message, err.message_key)
```

在 `builder(...)` 和 `build()` 之间调用 `.timeout(seconds)` 设置请求超时；登录请求
和之后的每个请求都会使用它。client 缺省不设超时，也不会自动重试。
