---
tags: [client]
---

# Go

在 Go 测试或工具里调用 Kailash，用
`NewKailashClientBuilder(baseURL, credentials)` 创建 builder，再调用 `Build(ctx)`。
`Build(ctx)` 返回 `*KailashClient`，它内嵌生成的 `*APIClient`；类型化 API 和
model 仍可直接访问。

## 安装 { #installation }

```bash
go get github.com/billgone/kailash/clients/kailash-client-go
```

Go client 是 `clients/kailash-client-go` 下的嵌套 module。仓上发的是裸 `vX.Y.Z` tag；形如
`clients/kailash-client-go/vX.Y.Z` 的子模块 tag 并未发布，所以要从克隆的 checkout 消费——例如用 `replace` 指令钉住某个 release tag——并让 checkout 版本与你服务器一致。

## 最小例子 { #minimal-example }

acquire 一个 `redis` slot、打印连接 URL、在 `defer` 里 release（这种形态会把底层资源一起清掉）：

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

`SlotSpec` 使用 oneOf 包装。选好 `PgSlotSpec`、`RedisSlotSpec` 等具体类型后，用对应的
`...AsSlotSpec` helper 包起来即可。换资源类型时，字段清单查[资源页面](../categories/redis.zh.md)。

`AcquireRequest` 还带可选的 `IdempotencyKey`（`*string` 类型——用 `PtrString` 帮手函数赋值）：你的键绑定的 slot 还活着时，同键 + 原样 spec 重发返回既有 slot，不会建第二个。一次获取一个键；语义与用法见[幂等 acquire](../concepts/slots-lifecycle.zh.md#idempotent-acquire)。

## `KailashSlot`

`AcquireSlot(ctx, client, request)` 返回已申请的 slot，并提供 `Release(ctx)` 方法。
可以直接读内嵌 DTO 的 `SlotId` 和 `ResourceName`，也可以用 `Slot` 取原始生成层 DTO：

```go
package main

import (
	"context"
	"log"

	kailashclient "github.com/billgone/kailash/clients/kailash-client-go"
)

func main() {
	ctx := context.Background()
	client, err := kailashclient.NewKailashClientBuilder(
		"http://<your-host>:48080",
		kailashclient.Password("<user>", "<password>"),
	).Build(ctx)
	if err != nil {
		log.Fatal(err)
	}

	request := kailashclient.AcquireRequest{
		Spec: kailashclient.RedisSlotSpecAsSlotSpec(
			kailashclient.NewRedisSlotSpec("my-app", "run-1", 600),
		),
		IdempotencyKey: kailashclient.PtrString("run-1:redis-main"),
	}
	resource, err := kailashclient.AcquireSlot(ctx, client, request)
	if err != nil {
		log.Fatal(err)
	}
	defer func() {
		if err := resource.Release(ctx); err != nil {
			log.Print(err)
		}
	}()
	log.Println(resource.SlotId, resource.ResourceName)
}
```

| 调 `Release(ctx)` 时的状态 | 结果 |
| --- | --- |
| `ACTIVE` | 原子改成 `RELEASING`，再请求服务端；成功改成 `RELEASED`，失败改回 `ACTIVE` 并返回原错误。 |
| `RELEASING` | 立即返回 `ErrSlotReleasing`，不发请求。 |
| `RELEASED` | 立即返回 `ErrSlotReleased`，不发请求。 |

用 `errors.Is(err, ErrSlotReleasing)` 或 `errors.Is(err, ErrSlotReleased)` 判断这些
本地 sentinel 错误。`ACTIVE` 只表示客户端允许再次发起请求，不保证服务端还留着该
slot；client 不自动查询对账，也不把 `404` 当成功。`fmt.Println(resource)` 使用脱敏后
的调试输出：密码和带凭证的 `Auth` URL 显示 `[REDACTED]`，原始 DTO 不变。

调用 `Release(ctx)` 前先关闭所有使用该 slot 的连接；`Credentials` 和 `Urls` 可能为
nil，按你的 category 检查需要的字段。

## `KailashClient` 门面 { #the-kailashclient }

`NewKailashClientBuilder(baseURL, credentials)` 创建 builder，不发送请求。
`Build(ctx)` 返回的 `*KailashClient` 内嵌生成的 `*APIClient`，所以每个生成 api
service 都可直达：`client.SlotControllerAPI`、`client.SnapshotControllerAPI`、
`client.CategoryControllerAPI`、`client.InstanceControllerAPI`、
`client.AuthControllerAPI`、`client.UserControllerAPI` 等。

## 认证 { #authentication }

除登录端点外，`/api/*` 请求需要认证。用
`NewKailashClientBuilder(baseURL, credentials).Build(ctx)` 创建 client：

- `Password(username, password)` 在 `Build(ctx)` 时登录一次，之后每个请求都带
  返回的 `Bearer` token。服务端 token 有效期为 12 小时。
- `Token(token)` 不登录，直接发送给定的 token。
- `NoCredentials()` 不登录，也不发送认证头。

`.Timeout(d)`、`.HTTPClient(hc)` 等配置放在 `NewKailashClientBuilder(...)` 和
`Build(ctx)` 之间。`client.Logout(ctx)` 吊销 token 后，client 不再发送认证头；
要继续使用，调用 `client.Login(ctx, username, password)` 重新登录。收到 `401`
不会自动重新登录。传给 `Build` 的 context 只用于本次登录；之后的 API 调用使用
各自的 context。

完整模型——ROOT/USER/AGENT 三级角色与 slot ownership——见[认证与归属](../concepts/auth-ownership.zh.md)。

## 错误与超时 { #errors-and-timeouts }

生成的 api 调用返回 `(result, *http.Response, error)`。把错误归一成 `Status` / `Message` / `MessageKey` 三个字段：

```go
slot, resp, err := client.SlotControllerAPI.Acquire(ctx).AcquireRequest(request).Execute()
if err != nil {
	if apiErr := kailashclient.AsApiError(resp, err); apiErr != nil {
		log.Fatalf("kailash: HTTP %d: %s (%s)", apiErr.Status, apiErr.Message, apiErr.MessageKey)
	}
	log.Fatal(err)
}
```

给调用设置时限，可以传带 deadline 的 `context.Context`，也可以在 `Build(ctx)` 前
配置 `.Timeout(d)`。需要自定义传输层时用 `.HTTPClient(hc)`；`Build` 会复制它，
副本保留自己的 `Timeout`——除非你也调了 `Timeout(d)`，否则 builder 不会覆盖它。
既不传 `HTTPClient` 也不调 `Timeout` 时 client 不设置超时；两种情况下都不会自动重试。
