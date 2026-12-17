---
tags: [client]
---

# Go

在 Go 测试或工具里调用 Kailash，用 `NewKailashClient` 创建 client，再调用对应的
API service。它返回的 `KailashFacade` 包含 openapi-generator 生成的类型化 API 和 model，
你仍可直接访问这些生成接口。

## 安装 { #installation }

```bash
go get github.com/qiangyt/kailash/clients/kailash-client-go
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

`SlotSpec` 使用 oneOf 包装。选好 `PgSlotSpec`、`RedisSlotSpec` 等具体类型后，用对应的
`...AsSlotSpec` helper 包起来即可。换资源类型时，字段清单查[资源页面](../categories/redis.zh.md)。

`AcquireRequest` 还带可选的 `IdempotencyKey`（`*string` 类型——用 `PtrString` 帮手函数赋值）：你的键绑定的 slot 还活着时，同键 + 原样 spec 重发返回既有 slot，不会建第二个。一次获取一个键；语义与用法见[幂等 acquire](../concepts/slots-lifecycle.zh.md#idempotent-acquire)。

## `KailashFacade` 门面 { #the-kailashfacade }

`NewKailashClient(baseURL, auth...)` 返回的 `KailashFacade`（凭证是可选变长参数） 内嵌生成的 `*APIClient`，所以每个生成 api service 都可直达：`client.SlotControllerAPI`、`client.SnapshotControllerAPI`、`client.CategoryControllerAPI`、`client.InstanceControllerAPI`、`client.AuthControllerAPI`、`client.UserControllerAPI` 等。

## 认证 { #authentication }

除登录端点外，`/api/*` 请求需要认证。可用以下两种方式：

- `NewKailashClient(baseURL, auth...)` 每请求带 HTTP Basic。
- `client.Login(ctx, username, password)` 用凭证换 Bearer token（服务端 TTL 12h）并用于后续请求；`client.Logout(ctx)` 吊销并回落 Basic（构造时没给 Basic 凭证则清掉认证头）。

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

给调用设置时限，可以传带 deadline 的 `context.Context`，也可以配置
`kailashclient.NewConfiguration().HTTPClient`。client 本身不设置超时，也不会自动重试。
