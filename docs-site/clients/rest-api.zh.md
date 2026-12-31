---
tags: [client]
---

# REST API

临时脚本、排障，或者你的语言还没有 client，直接用 HTTP 就行。六种语言的 client
调用的也是这些资源管理接口。下面先用 curl 登录、申请和释放一个 slot，再介绍怎么
从运行实例拿 OpenAPI spec，生成你自己的 client。

## 认证 { #authentication }

除登录端点外，`/api/*` 请求需要认证。先登录拿一次 token，之后每个请求带
`Authorization: Bearer <token>`。服务端 token 有效期为 12 小时。HTTP Basic
缺省关闭。

```bash
TOKEN=$(curl -sS -X POST http://<your-host>:48080/api/auth/login \
  -H 'Content-Type: application/json' \
  -d '{"username":"<user>","password":"<password>"}' | jq -r .token)

curl -sS -H "Authorization: Bearer $TOKEN" http://<your-host>:48080/api/categories
```

吊销用 `POST /api/auth/logout`（带同一个 `Authorization` 头）。

完整模型——ROOT/USER/AGENT 三级角色与 slot ownership——见[认证与归属](../concepts/auth-ownership.zh.md)。

带请求体的请求必须带 `Content-Length` 头。`curl -d`、`curl --data-binary @file.json`
会带；流式上传（`curl -T -`）是 chunked 发的，会被拒绝，返回 `411`。请求体上限 69 MiB
（超出返回 `413`）。

## 先试申请和释放 { #the-two-calls-every-workflow-needs }

**acquire**——`POST /api/slots`。一个 `redis` slot，带上所有 category 都必填的基类字段（`callerApp`、`callerRun`、`timeoutSeconds`）：

```bash
curl -sS -H "Authorization: Bearer $TOKEN" -X POST http://<your-host>:48080/api/slots \
  -H 'Content-Type: application/json' \
  -d '{"spec":{"category":"redis","callerApp":"my-app","callerRun":"run-1","timeoutSeconds":600}}'
```

响应 `200`（值有省略）：

```json
{
  "slotId": "slot-V1StGXR8-Z5jdHi6B-myT",
  "category": "redis",
  "resourceName": "3",
  "connection": {
    "category": "redis", "scheme": "redis",
    "host": "<your-host>", "port": 46379, "db": 3, "channelPrefix": "kg_a1b2c3d4"
  },
  "urls": {
    "redis": "redis://<your-host>:46379/3",
    "redisAuth": "redis://slot-slot-V1StGXR8-Z5jdHi6B-myT:<password>@<your-host>:46379/3"
  },
  "credentials": { "username": "slot-slot-V1StGXR8-Z5jdHi6B-myT", "password": "..." },
  "status": "ALLOCATED",
  "expiresAt": "2027-01-01T12:10:00Z"
}
```

`slotId`、`resourceName`、`expiresAt` 总是存在；`credentials` 和 `urls` 按 category
可能缺失。

`spec` 对象是以 `category` 为鉴别键的多态结构——各 category 的字段见 [Categories 章](../categories/redis.zh.md)；acquire 的完整生命周期（seed、快照、过渡态）见[第一个 slot](../getting-started/first-slot.zh.md) 和 [slot 与生命周期](../concepts/slots-lifecycle.zh.md)。本例没带 seed，所以 slot 停在 `ALLOCATED`；在 `spec` 中带上 `seed` 对象，引擎写回真实资源信息后独立 provision，同一次调用返回 `PROVISIONED`。

`spec` 之外，请求体还可以带可选的顶层字段——`snapshotId`、`whenFull`、`clientId` 与 `idempotencyKey`。最后这个让重试变安全：一个 1–128 个 ASCII 可打印字符的字符串，标识一次逻辑获取；键绑定的 slot 还活着时，同键 + 原样 `spec` 重发返回既有 slot 而不是建第二个（[幂等 acquire](../concepts/slots-lifecycle.zh.md#idempotent-acquire)）。

**release**——`DELETE /api/slots/{slotId}`，把底层资源连同 slot 记录一起清掉：

```bash
curl -sS -H "Authorization: Bearer $TOKEN" -X DELETE \
  'http://<your-host>:48080/api/slots/slot-V1StGXR8-Z5jdHi6B-myT'
```

## 拿 OpenAPI spec { #getting-the-openapi-spec }

生成 client 时，直接取你正在连接的服务实例的 OpenAPI，才能包含那台实例上注册的插件：

- `GET /v3/api-docs`——该端点不需要凭证；文档覆盖该实例上注册的全部 category——第一方第三方都在，disabled 的也在：

  ```bash
  curl -sS http://<your-host>:48080/v3/api-docs -o kailash-api.json
  ```

## 自己生成 client { #generating-your-own-client }

仓里的 `client-codegen/` 目录就是干这个的 stub Maven 工程：clone 本仓、`cd client-codegen`，对着你实例的 spec 跑 openapi-generator（前置：JDK 17+ 与 Maven——生成器插件从 Maven Central 拉）：

```bash
# python（pydantic v2）
mvn org.openapitools:openapi-generator-maven-plugin:7.23.0:generate \
  -Dopenapi.generator.maven.plugin.inputSpec=http://<your-host>:48080/v3/api-docs \
  -Dopenapi.generator.maven.plugin.generatorName=python \
  -Dopenapi.generator.maven.plugin.output=<output-dir> \
  -Dopenapi.generator.maven.plugin.packageName=kailash_client \
  -Dopenapi.generator.maven.plugin.generateApis=true \
  -Dopenapi.generator.maven.plugin.generateSupportingFiles=true \
  -Dopenapi.generator.maven.plugin.generateApiTests=false \
  -Dopenapi.generator.maven.plugin.generateModelTests=false \
  -Dopenapi.generator.maven.plugin.generateApiDocumentation=false \
  -Dopenapi.generator.maven.plugin.generateModelDocumentation=false
```

把 `generatorName` 换成你的目标（`rust`、`go`、`typescript-fetch`、`javascript`，或任意其他 openapi-generator 生成器）——产物自包含。因为 spec 来自你的实例，生成的 model 覆盖那台实例上注册的全部 category，包括第三方插件。
