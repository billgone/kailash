---
tags: [client]
---

# JavaScript

只写 JavaScript，不需要 TypeScript 类型时，用这个 ESM client。它用 superagent
发送请求，API 和 model 由 openapi-generator 生成；`KailashClient` 帮你配置认证和入口。
Node 直跑与 bundler 的加载方式有一点差别，安装后先看下面的说明。

## 安装 { #installation }

```bash
npm install kailash-client-js
```

client 版本跟随 kailash 发版版本——用与你服务器一致的那个版本。当前版本发布到哪里，见 client README。

**Node 与 bundler 的消费差别**：生成的 api 层用的是不带扩展名的 ESM import（为 bundler 解析而设计）。从 bundler（webpack/vite 等）消费，主入口开箱即用；纯 Node 直跑请用深层 wrapper 入口 `kailash-client-js/wrapper`（如下例），并为不带扩展名的 import 注册一个 resolve hook（Node 的 module customization hooks），把这些 import 映射到对应 `.js` 文件。仓内 `clients/kailash-client-javascript/test/extensionless-loader.mjs` 是一份最小实现。要在脚本运行前注册它，建一个 `register-loader.mjs`，内容为：

```js
import { register } from "node:module";
register("./extensionless-loader.mjs", import.meta.url);
```

然后运行 `node --import ./register-loader.mjs your-script.mjs`。

## 最小例子 { #minimal-example }

下面申请 Redis slot、打印 URL，并在 `finally` 中释放。地址是本机 full 栈的 `48080`；
standard 和 embedded 分别用 `12080`、`14080`。生成 API 使用回调，想写 `await` 时，
像这里一样用 Promise 包装调用：

```js
import { Credentials, KailashClient } from "kailash-client-js/wrapper";

const client = await KailashClient.builder(
  "http://localhost:48080",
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

`spec` 对象是以 `category` 为鉴别键的多态负载——每个 category 有自己的形态，见 [Categories 章](../categories/redis.zh.md)。

acquire 请求还收可选的 `idempotencyKey`：你的键绑定的 slot 还活着时，同键 + 原样 spec 重发返回既有 slot，不会建第二个。一次获取一个键；语义与用法见[幂等 acquire](../concepts/slots-lifecycle.zh.md#idempotent-acquire)。

## `KailashSlot`

`KailashSlot.acquire(client, request)` 返回已申请的 slot，并提供 `release()` 方法。
可以直接读 `slotId` 和 `resourceName`，也可以用 `slot` 取原始生成层 DTO：

```js
import { Credentials, KailashClient } from "kailash-client-js/wrapper";
import { KailashSlot } from "kailash-client-js/slot";

const client = await KailashClient.builder(
  "http://localhost:48080",
  Credentials.password("<user>", "<password>"),
).build();

const resource = await KailashSlot.acquire(client, {
  spec: { category: "redis", callerApp: "my-app", callerRun: "run-1", timeoutSeconds: 600 },
  idempotencyKey: "run-1:redis-main",
});
try {
  console.log(resource.slotId, resource.resourceName);
} finally {
  await resource.release();
}
```

| 调 `release()` 时的状态 | 结果 |
| --- | --- |
| `ACTIVE` | 原子改成 `RELEASING`，再请求服务端；成功改成 `RELEASED`，失败改回 `ACTIVE` 并原样抛出错误。 |
| `RELEASING` | 立即抛 `state: "RELEASING"` 的 `SlotStateError`，不发请求。 |
| `RELEASED` | 立即抛 `state: "RELEASED"` 的 `SlotStateError`，不发请求。 |

这些是客户端本地状态错误，不是服务端 API 错误。`ACTIVE` 只表示客户端允许再次发起
请求，不保证服务端还留着该 slot；client 不自动查询对账，也不把 `404` 当成功。
`console.log(resource)` 使用脱敏后的调试输出：密码和带凭证的 `Auth` URL 显示 `***`，
原始 DTO 不变。

调用 `release()` 前先关闭所有使用该 slot 的连接；`credentials` 和 `urls` 可能缺失，
按你的 category 检查需要的字段。

## `KailashClient` 门面 { #the-kailashclient-facade }

门面构造一个生成层 `ApiClient`、设好 `basePath`，并把每个生成 api 挂成属性：`client.slots`、`client.snapshots`、`client.categories`、`client.instances`、`client.users`、`client.auth`、`client.slotList`、`client.probe`、`client.audit`、`client.cdp`。不传 `baseUrl` 时缺省 `http://localhost:18080`。`login` / `logout` 已由门面包成 Promise。

## 认证 { #authentication }

除登录端点外，`/api/*` 请求需要认证。用
`await KailashClient.builder(baseUrl, credentials).build()` 创建 client：

- `Credentials.password(username, password)` 在 `build()` 时登录一次，之后每个
  请求都带返回的 `Bearer` token。服务端 token 有效期为 12 小时。
- `Credentials.token(token)` 不登录，直接发送给定的 token。
- `Credentials.none()` 不登录，也不发送认证头。

`timeout(ms)`、`apiClient(client)` 等配置放在 `builder(...)` 和 `build()` 之间。
`await client.logout()` 吊销 token 后，client 不再发送认证头；要继续使用，调用
`await client.login(username, password)` 重新登录。收到 `401` 不会自动重新登录。

完整模型——ROOT/USER/AGENT 三级角色与 slot ownership——见[认证与归属](../concepts/auth-ownership.zh.md)。

## 错误与超时 { #errors-and-timeouts }

服务端错误归一成 `status` / `message` / `messageKey` 三个字段：

```js
import { KailashApiError } from "kailash-client-js/wrapper";

try {
  await client.login("<user>", "<wrong-password>");
} catch (e) {
  const err = KailashApiError.fromUnknown(e);
  console.log(err.status, err.message, err.messageKey);
}
```

请求默认使用 superagent 的 60 秒超时。要调整，在 `builder(...)` 和 `build()` 之间
调用 `.timeout(ms)`；需要自定义生成层 `ApiClient` 时，在同一处调用
`.apiClient(client)`。失败后是否重试由你的代码决定，client 不自动重试。
