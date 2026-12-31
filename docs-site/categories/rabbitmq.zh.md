---
tags: [category]
---

# RabbitMQ

测试消息生产和消费时，让每个测试使用自己的 vhost，队列名就不用人为错开。
`rabbitmq` slot 会创建 `kg-<8hex>[-<后缀>]` vhost，八位 hex 随机生成，并创建或复用
凭证组的 AMQP 用户。本次申请给这个 vhost 授予 `.*` 权限；同组用户仍能访问组内
其他已授权 vhost。下面的 seed 可以一次准备好 exchange、queue 和 binding。

## spec 字段

`RabbitmqSlotSpec` 的 category 专属字段（字段名即 acquire `spec` 对象里的 JSON 名）：

| 字段 | 类型 | 必填 | 默认 | 含义 |
| --- | --- | --- | --- | --- |
| `vhostName` | string | 否 | `null` | vhost 名后缀；全名是 `kg-<8hex>-<后缀>`。**`null`/空 = 纯随机名** `kg-<8hex>`——driver 替你派生。非空值按白名单校验（`^[a-z][a-z0-9_-]{0,50}$`：小写开头，之后小写/数字/`_`/`-`，≤51 字符——`kg-<8hex>-` 前缀已占 12 个字符）；非法后缀被 `400` 拒掉。 |
| `seed` | object | 否 | 空 | provision 时声明的拓扑（exchange/queue/binding），见下方 [seed 字段](#seed-fields)。 |

基类 spec 字段同样适用：`callerApp`、`callerRun`、`timeoutSeconds` 是所有 category 必填；可选的引擎级字段 `requestedCredentials`、`precreateResource`、`version` 的通用语义见 [spec 与凭证](../concepts/specs-credentials.zh.md)。这三个字段在 RabbitMQ 下的具体行为：

- `requestedCredentials`——支持。同一凭证组的 slot 共享一个 AMQP 用户（你指定的组 username，或新组的 `ku_<8hex>`），且全部钉在一台实例上。组用户对组内**每个** vhost 授满 `.*`——权限边界 = vhost 边界，凭证边界 = 组边界。
- `precreateResource`——`null` 和 `true` 都会创建空 vhost；`false` 不支持，返回 `400`。
- `version`——driver 没有声明任何版本模式（单实例 4.x 一条线，无版本路由），所以 `version` 必须是 `null`；传任何值都是 `400`。

## seed 字段 { #seed-fields }

把要创建的 exchange、queue 和 binding 放进 `RabbitmqSeedSpec`。它只准备拓扑，
不会预先发送消息；测试中的发送和接收仍由你的 AMQP client 完成。

| 字段 | 类型 | 必填 | 默认 | 含义 |
| --- | --- | --- | --- | --- |
| `exchanges` | object[] | 否 | `[]` | exchange 声明清单——最先声明。 |
| `queues` | object[] | 否 | `[]` | queue 声明清单——第二批声明。 |
| `bindings` | object[] | 否 | `[]` | binding 声明清单（仅 queue 目的地）——最后声明，排在其引用的 exchange 和 queue 之后。 |

条目形态：

`ExchangeDecl`：

| 字段 | 类型 | 必填 | 默认 | 含义 |
| --- | --- | --- | --- | --- |
| `name` | string | 是 | — | exchange 名；空白被 `400` 拒掉。 |
| `type` | string | 是 | — | exchange 类型：`direct`、`topic`、`fanout`、`headers`。空白被 `400` 拒掉。 |
| `durable` | boolean | JSON 必填（当前 DTO 是 primitive boolean，省略返回 400） | — | broker 重启后存活。 |
| `arguments` | object | 否 | `{}` | 扩展参数（如 `alternate-exchange` 等 `x-` 参数）。`null` 值被拒，报错带键名。 |

`QueueDecl`：

| 字段 | 类型 | 必填 | 默认 | 含义 |
| --- | --- | --- | --- | --- |
| `name` | string | 是 | — | queue 名；空白被 `400` 拒掉。 |
| `durable` | boolean | JSON 必填（当前 DTO 是 primitive boolean，省略返回 400） | — | broker 重启后存活。 |
| `exclusive` | boolean | JSON 必填（当前 DTO 是 primitive boolean，省略返回 400） | — | 仅限声明它的连接使用。 |
| `autoDelete` | boolean | JSON 必填（当前 DTO 是 primitive boolean，省略返回 400） | — | 最后一个消费者退订后自动删除。 |
| `arguments` | object | 否 | `{}` | 扩展参数（如 `x-max-length`、`x-message-ttl`）。`null` 值被拒，报错带键名。 |

`BindingDecl`：

| 字段 | 类型 | 必填 | 默认 | 含义 |
| --- | --- | --- | --- | --- |
| `source` | string | 是 | — | 源 exchange 名；空白被 `400` 拒掉。 |
| `destination` | string | 是 | — | 目的 **queue** 名；空白被 `400` 拒掉。exchange 到 exchange 的 binding 不支持。 |
| `routingKey` | string | 否 | `""` | 路由键；`null` 归一为空串（fanout/headers 的语义）。 |
| `arguments` | object | 否 | `{}` | 扩展参数（如 headers exchange 的 `x-match`）。`null` 值被拒，报错带键名。 |

两条行为须知：

- 声明是**幂等**的——同参重复声明在 RabbitMQ 里本就是 no-op（参数不一致 broker 才报错），所以 driver 不自造判重逻辑。
- 声明按 `exchanges → queues → bindings` 顺序执行。第一方 driver 的裸 acquire 只创建 vhost
  并准备用户授权；引擎写回并持久化真实的 `resourceName`、凭证和连接信息后，才单独调用
  provision 声明拓扑，最后将 slot 置为 `PROVISIONED`。
- 独立 provision 失败时，引擎先尝试 deprovision 删除 vhost 及其中拓扑：清理成功则资源拆净，
  清理失败可能留下残骸；两种情况都会把 slot 标为 `FAILED`。之后用 release 幂等重试资源清理
  并删除记录。如果是 acquire 请求中的 seed 导致失败，引擎先在事务外 deprovision；清理成功后
  才用短事务删除 slot 行并清空凭证组，deprovision 失败则保留 slot 行与组行给 sweeper。

## 凭证与连接

acquire 响应里有：

- `resourceName`——实际建好的 vhost 名，如 `kg-a1b2c3d4-demo`。
- `connection`——结构化连接字段：`scheme: amqp`、`host`/`port`、`vhost`（你的 vhost）、`managementUrl`（该实例的管理 API/UI 基址，如 `http://<your-host>:49672`）。客户端用不了现成 URL 时从这里取字段。
- `urls`——拿来即用的 AMQP 连接串，每次响应现算，你的 vhost 已作为路径段带上：无密键 `amqp`、带密键 `amqpAuth`（凭证在 URL userinfo 里）：

  ```text
  amqp://ku_a1b2c3d4:<password>@<your-host>:45672/kg-a1b2c3d4-demo
  ```
- `credentials`——组 AMQP 用户的 `username` + `password`（独立 slot 是 `ku_<8hex>`，组内 slot 是你的组 username）。绝不是实例管理员账号，且**不带任何 user tag**——登不了管理界面；`connection.managementUrl` 是给管理员看拓扑用的。
- `status`、`expiresAt`——常规的 slot 账目字段。

## 最小例子

这个例子同时申请 vhost 和准备消息拓扑，成功后可直接开始发送消息：

调用 Kailash API 的 curl 示例需要 `curl` 和 `jq`。把 `<user>` 和 `<password>` 换成你的 Kailash 账号信息。token 有效 12 小时；到期后重新登录。

```bash
TOKEN=$(curl -sS -X POST http://<your-host>:48080/api/auth/login \
  -H 'Content-Type: application/json' \
  -d '{"username":"<user>","password":"<password>"}' | jq -r .token)

curl -sS -H "Authorization: Bearer $TOKEN" -X POST http://<your-host>:48080/api/slots \
  -H 'Content-Type: application/json' \
  --data @- <<'JSON'
{"spec":{"category":"rabbitmq","vhostName":"demo","callerApp":"my-suite","callerRun":"run-001","timeoutSeconds":900,
 "seed":{
   "exchanges":[{"name":"orders","type":"topic","durable":true}],
   "queues":[{"name":"orders-q","durable":true,"exclusive":false,"autoDelete":false}],
   "bindings":[{"source":"orders","destination":"orders-q","routingKey":"orders.#"}]}}}
JSON
```

响应 `200`（值有省略）：

```json
{
  "slotId": "slot-V1StGXR8-Z5jdHi6B-myT",
  "category": "rabbitmq",
  "resourceName": "kg-a1b2c3d4-demo",
  "connection": {
    "category": "rabbitmq", "scheme": "amqp",
    "host": "<your-host>", "port": 45672,
    "vhost": "kg-a1b2c3d4-demo", "managementUrl": "http://<your-host>:49672"
  },
  "urls": {
    "amqp": "amqp://<your-host>:45672/kg-a1b2c3d4-demo",
    "amqpAuth": "amqp://ku_a1b2c3d4:<password>@<your-host>:45672/kg-a1b2c3d4-demo"
  },
  "credentials": { "username": "ku_a1b2c3d4", "password": "..." },
  "status": "PROVISIONED",
  "expiresAt": "2027-01-01T12:15:00Z"
}
```

把任意 AMQP 0-9-1 客户端指向 `urls.amqpAuth`——向 `orders` exchange 按 `orders.#` 下的路由键发消息，就落进 `orders-q`。

用完释放——vhost（连同其中的拓扑和消息）被删除；组的最后一个 slot 释放时连组用户一起删：

```bash
curl -sS -H "Authorization: Bearer $TOKEN" -X DELETE \
  'http://<your-host>:48080/api/slots/slot-V1StGXR8-Z5jdHi6B-myT'
```

## 注意事项 { #notes }

- **快照抓的是结构，不是数据**：vhost 里的自定义 exchange/queue/binding 及其 arguments（内建的 `amq.*` 和默认 exchange 被排除）——不含消息体、不含用户、不含权限。restore 先清掉 slot 当前的自定义拓扑（先删 queue 再删 exchange——binding 随删消失，queue 里的消息随之清除），再按快照回放。模板分发（acquire 带 snapshotId）把同一份拓扑回放进一个全新的 vhost。payload 落盘持久化，kailash 重启不丢。见[快照](../concepts/snapshots.zh.md)。
- **凭证组钉实例**：组物理上只建在一台实例上，组内 slot 全落在那台；组的容量上限 = 一台实例的容量。授权按 (vhost, user) 逐条存，所以复用组会把每个成员的 vhost 累积进共享用户的权限并集。
- **日志探针返回空页**——RabbitMQ Management API 没有日志端点；排查看容器日志。统计探针报 vhost 内的 queue 数和消息总数。
- **容量**：单实例 vhost 上限缺省 50（driver 护栏 `kailash.plugin.rabbitmq.max-capacity`）。
