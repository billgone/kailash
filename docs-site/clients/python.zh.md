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

`SlotSpec(...)` 包一个具体 spec（多态 oneOf）；每个 category 有自己的 pydantic model——`PgSlotSpec`、`EsSlotSpec`、`RedisSlotSpec`、`RedisPinnedSlotSpec`、`RedisNsSlotSpec` 等——从包顶层或 `kailash_client.generated.models` 导入均可（新 category 的 model 会随对应服务器版本的 client 一起发布）。各 category 的字段形态见 [Categories 章](../categories/redis.zh.md)。

`AcquireRequest` 还接受可选的 `idempotency_key`。Python 和 Rust 的本地字段均使用这个名称，JSON 字段名为 `idempotencyKey`。键绑定的 slot 仍有效时，用同一个键和未修改的 spec 重发会返回既有 slot，不会再创建一个。每次独立获取使用一个键；语义与用法见[幂等 acquire](../concepts/slots-lifecycle.zh.md#idempotent-acquire)。

## `KailashClient` 门面 { #the-kailashclient-facade }

门面组装生成层的 `Configuration` / `ApiClient`，并把每个生成 api 挂成属性：`client.slots`、`client.snapshots`、`client.categories`、`client.instances`、`client.users`、`client.auth`、`client.slot_list`、`client.probes`、`client.audit`、`client.cdp`。不传 `base_url` 时缺省 `http://localhost:18080`。

## 认证 { #authentication }

除登录端点外，`/api/*` 请求需要认证。可用以下两种方式：

- `KailashClient(base_url, auth=(username, password))` 每请求带 HTTP Basic。
- `client.login(username, password)` 用凭证换 Bearer token（服务端 TTL 12h）并用于后续请求；`client.logout()` 吊销并回落 Basic（构造时没给 Basic 凭证则清掉认证头）。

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

如果要限制请求耗时，每次调用传 `_request_timeout=...`，或调整生成层 `Configuration`
中的 urllib3 连接池。client 本身不设置超时，也不会替你重试。
