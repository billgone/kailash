---
tags: [client]
---

# TypeScript

Node 或浏览器测试工具需要类型检查时，用 TypeScript client。`KailashClient` 帮你配置
由 typescript-fetch 生成的 API、model 和 runtime；Kailash 自己的 Web UI 也在用它。
下面先试一次申请，再看认证、错误处理和自定义 `fetch`。

## 安装 { #installation }

```bash
npm install kailash-client-ts
```

client 版本跟随 kailash 发版版本——用与你服务器一致的那个版本。当前版本发布到哪里，见 client README。

用 bundler 时，生成的 `dist` 可以正常解析。直接用 Node 运行则要多一步：它不识别
这些不带扩展名的 ESM import，需要先注册 resolve hook，补 `.js` 或解析 `/index.js`。
仓内 `clients/kailash-client-javascript/test/extensionless-loader.mjs` 有最小实现，
用下面的 `register-loader.mjs` 注册：

```js
import { register } from "node:module";
register("./extensionless-loader.mjs", import.meta.url);
```

然后运行 `node --import ./register-loader.mjs your-script.mjs`。

## 最小例子 { #minimal-example }

acquire 一个 `redis` slot、打印连接 URL、在 `finally` 里 release（这种形态会把底层资源一起清掉）。示例显式传 full 参考栈的本机地址（`48080`；standard 栈是 `12080`，embedded 栈是 `14080`）：

```ts
import { Credentials, KailashClient } from "kailash-client-ts";

const client = await KailashClient.builder(
  "http://localhost:48080",
  Credentials.password("<user>", "<password>"),
).build();

const slot = await client.slots.acquire({
  acquireRequest: {
    spec: { category: "redis", callerApp: "my-app", callerRun: "run-1", timeoutSeconds: 600 },
    idempotencyKey: "run-1:redis-main",
  },
});
try {
  console.log(slot.slotId, slot.urls!.redis);
} finally {
  await client.slots.release({ slotId: slot.slotId! });
}
```

`spec` 字段是以 `category` 为鉴别键的 tagged union——每个 category 有自己的形态，如 `category: "postgresql"`、`category: "redis"`。各 category 的字段见 [Categories 章](../categories/redis.zh.md)。

`AcquireRequest` 还收可选的 `idempotencyKey`：你的键绑定的 slot 还活着时，同键 + 原样 spec 重发返回既有 slot，不会建第二个。一次获取一个键；语义与用法见[幂等 acquire](../concepts/slots-lifecycle.zh.md#idempotent-acquire)。

## `KailashClient` 门面 { #the-kailashclient-facade }

门面组装生成层 `Configuration`，并把每个生成 api 挂成属性：`client.slots`、`client.snapshots`、`client.categories`、`client.instances`、`client.users`、`client.auth`、`client.slotList`、`client.probe`、`client.audit`、`client.cdp`。不传 `baseUrl` 时缺省 `http://localhost:18080`。

需要 middleware 或自定义 `fetch` 时，在 `build()` 前调用 builder 的
`.middleware(...)` 或 `.fetchApi(...)`。

## 认证 { #authentication }

除登录端点外，`/api/*` 请求需要认证。用
`await KailashClient.builder(baseUrl, credentials).build()` 创建 client：

- `Credentials.password(username, password)` 在 `build()` 时登录一次，之后每个
  请求都带返回的 `Bearer` token。服务端 token 有效期为 12 小时。
- `Credentials.token(token)` 不登录，直接发送给定的 token。
- `Credentials.none()` 不登录，也不发送认证头。

`timeout(ms)`、`fetchApi(...)`、`middleware(...)` 等配置放在 `builder(...)` 和
`build()` 之间。`await client.logout()` 吊销 token 后，client 不再发送认证头；
要继续使用，调用 `await client.login(username, password)` 重新登录。收到 `401`
不会自动重新登录。

完整模型——ROOT/USER/AGENT 三级角色与 slot ownership——见[认证与归属](../concepts/auth-ownership.zh.md)。

## 错误与超时 { #errors-and-timeouts }

服务端错误归一成 `status` / `message` / `messageKey` 三个字段：

```ts
import { KailashApiError } from "kailash-client-ts";

try {
  await client.slots.acquire(request);
} catch (e) {
  const err = await KailashApiError.fromUnknown(e);
  console.log(err.status, err.message, err.messageKey);
}
```

在 `builder(...)` 和 `build()` 之间调用 `.timeout(ms)` 设置请求超时；登录请求和
之后的每个请求都会使用它。client 缺省不设超时，也不会自动重试。
