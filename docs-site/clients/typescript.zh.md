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

用 bundler 时，生成的 `dist` 可以正常解析。Node 原生 ESM 加载器不解析
`dist/index.js` 及其依赖中不带扩展名的相对 import；不注册钩子就直接运行，
会在申请 slot 之前报 `ERR_MODULE_NOT_FOUND`。可以用 bundler，也可以把下面内容
原样存成脚本旁的 `extensionless-loader.mjs`。这与真实栈实测用的是同一个 resolve
钩子：先让 Node 正常解析，失败后只对相对 import 补 `.js` 或解析 `/index.js`。

```js
import { existsSync } from "node:fs";
import { fileURLToPath } from "node:url";

export async function resolve(specifier, context, nextResolve) {
  if (specifier.startsWith(".") || specifier.startsWith("/")) {
    try {
      return await nextResolve(specifier, context);
    } catch (err) {
      const candidates = [`${specifier}.js`, `${specifier}/index.js`];
      for (const candidate of candidates) {
        const url = new URL(candidate, context.parentURL).href;
        if (existsSync(fileURLToPath(url))) {
          return { url, shortCircuit: true, format: "module" };
        }
      }
      throw err;
    }
  }
  return nextResolve(specifier, context);
}
```

把下面内容存成 `register-loader.mjs`，再用
`node --import ./register-loader.mjs your-script.mjs` 运行脚本：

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
  console.log(slot.slotId, slot.urls?.redis);
} finally {
  await client.slots.release({ slotId: slot.slotId });
}
```

`spec` 字段是以 `category` 为鉴别键的 tagged union——每个 category 有自己的形态，如 `category: "postgresql"`、`category: "redis"`。各 category 的字段见 [Categories 章](../categories/redis.zh.md)。

`AcquireRequest` 还收可选的 `idempotencyKey`：你的键绑定的 slot 还活着时，同键 + 原样 spec 重发返回既有 slot，不会建第二个。一次获取一个键；语义与用法见[幂等 acquire](../concepts/slots-lifecycle.zh.md#idempotent-acquire)。

## `KailashSlot`

`KailashSlot.acquire(client, request)` 返回已申请的 slot，并提供 `release()` 方法。
可以直接读 `slotId` 和 `resourceName`，也可以用 `slot` 取原始生成层 DTO：

```ts
import { Credentials, KailashClient, KailashSlot } from "kailash-client-ts";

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

这些是客户端本地状态错误，不是 `KailashApiError`。`ACTIVE` 只表示客户端允许再次
发起请求，不保证服务端还留着该 slot；client 不自动查询对账，也不把 `404` 当成功。
`console.log(resource)` 使用脱敏后的调试输出：密码和带凭证的 `Auth` URL 显示 `***`，
原始 DTO 不变。

调用 `release()` 前先关闭所有使用该 slot 的连接；`credentials` 和 `urls` 可能缺失，
按你的 category 检查需要的字段。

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
