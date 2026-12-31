> 中文翻译版本，仅供 review 对照；可加载的 skill 真源是同目录的 **SKILL.md（英文）**，两者内容保持一致，改英文时同步本文件。

---
name: kailash
description: "kailash 测试资源管理面——管理测试资源：acquire/使用/释放隔离的 slot（pg/es/redis/hatchet/minio/mysql/chrome/demo/rabbitmq）、seed/快照测试数据、多 slot 共享一套登录、清理残留；用官方 client（java/python/ts/js/go/rust）在代码里驱动 kailash；排查失败（slot 泄露、实例 DOWN、category 被禁用、acquire 报错）；经 MCP 工具或直连 REST 诊断"
---

# kailash

kailash 是一个常驻的测试资源管理面。它以 **slot** 的形式分发隔离的、有时间上限的测试资源（一个 postgresql
schema、一个 elasticsearch index、一个 redis db、一个 hatchet tenant、一个 minio bucket、一个 mysql
数据库、一个 chrome 浏览器上下文、一个 rabbitmq vhost）。架构：控制面（REST API + web UI，零 driver）加
数据面 agent（持有基础设施凭证、执行一切 driver 操作）；实例在各 agent 的 `agent.yml` 里声明、连接时上报。
栈由部署方的运维人员人工启停。

你用干两类核心事：**管理测试资源**（活儿需要真实基础设施时，领一个 slot、用完、还回去——完整循环
见下面的「管理测试资源」），以及**在代码里驱动它**（用你所用语言的官方 client——见下面的「在代码里
用各语言的 kailash client」）。

完整文档（English + 简体中文）：**https://billgone.github.io/kailash/** —— 本 skill 是快速通道，docs
site 才是权威参考。

## 适用场景

- **活儿需要真实测试基础设施**——写或跑 IT/e2e、复现问题、对着真实资源做实验。这是核心场景：领
  slot、用、释放（完整循环见下）。
- **写会自己领 slot 的测试代码或工具**——给你用的语言挑一个 client（见「在代码里用各语言的
  kailash client」）。
- 排查 e2e/IT 失败：列 slot、看 slot 健康/日志/统计、查实例健康、搜审计事件
- 清理残留 slot（被中断的测试运行遗弃的资源）
- 回答"kailash 支持哪些资源、怎么 acquire"
- 理解或改变某个 kailash category 的行为（插件开发——见 kailash-plugin-dev skill）

## 连接并配置你的账号（适用于任何 MCP 客户端）

kailash 内嵌 MCP server（streamable HTTP，随 kailash 服务启动——无需独立进程）：

- **URL**：`http://<kailash-host>:<port>/api/mcp`（例如本地栈用 `http://127.0.0.1:18080/api/mcp`——
  地址以运维人员给你的为准）
- **认证**：`POST /api/auth/login` 换来的 Bearer token——登录用**你自己 kailash 账号**的用户名 + 密码（向管理员/运维人员申请；没有共享账号）。

**你必须配置自己的账号（不是可选项）**：工具以*你*的身份运行，而 kailash 的归属规则是"只有 owner（或
root）能释放 slot"——没有自己的账号，你就会以别人的身份操作，slot 清理和归属查询都会出错。

**任何支持 streamable HTTP 的 MCP 客户端都能连**——ZCode、Claude（Code/Desktop）、Codex、OpenClaw、
Gemini 等。把同样的"URL + `Authorization: Bearer <token>`"写进你客户端的 MCP 配置即可（各客户端的配置文件位置/格式不同——
例如 Claude Code 用 `mcpServers` 块，Codex 用 `[mcp_servers.<name>]` 段；形状是通用的，只是载体不同）。

**无会话设计**：MCP 端点不在服务端保存任何会话状态——不签发 `Mcp-Session-Id`，客户端带旧头也
一律照常处理，kailash 重启对已连接的客户端完全透明（不需要重新握手，也不会出现 Session not
found）。对客户端的唯一要求来自 MCP streamable HTTP 规范：每个请求的 `Accept` 需同时带
`application/json, text/event-stream`（主流 MCP 客户端默认都满足）。

**设置（每用户/每机器一次）**：

1. 拿到你的 kailash 账号（用户名 + 密码）。
2. 登录拿 Bearer token：
   ```bash
   curl -sS -X POST http://<kailash-host>:<port>/api/auth/login \
     -H 'Content-Type: application/json' \
     -d '{"username":"<username>","password":"<password>"}'
   ```
3. 把 URL + `Authorization: Bearer <第 2 步响应里的 token>` 写进客户端的 MCP 配置。
4. 重启客户端会话，确认能看到 kailash 的工具（`list_categories` 等）。

token 在服务端有效 **12 小时**。MCP 调用开始返回 401、说明 token 过期或被吊销时，重新登录并更新 MCP
配置里的 `Authorization`；不要把 token 当长期凭证。

## 管理测试资源——核心工作流

活儿需要真实基础设施时——一个要连 postgres 的 IT、一个需要 redis 的 e2e、一次要真 mysql 的复现——
你从 kailash 领一个隔离的 **slot**，用完还回去。整件事就是一个循环：

```text
需要资源 → describe_category（字段清单 + 可复制示例）→ acquire
         → 用 urls + credentials → 需要已知状态时 snapshot / restore
         → release
```

acquire 的响应带着后续每一步要用的全部东西：`slotId`（之后每次调用的句柄）、`resourceName`
（实际给你建的 schema/index/bucket）、`connection` + `urls` + `credentials`（怎么连——`connection`
是结构化事实，`urls` 是按客户端分键的现成连接串，无密键不含凭证、`Auth` 后缀键已带；`credentials`
是 slot 专属账号，绝不是实例管理员）、`status`（`ALLOCATED` = 只有空壳、`PROVISIONED` = 已灌数据就绪、
`FAILED` = 终态，release 掉）、`expiresAt`（死期）。

> **安全约束：返回含实时凭证。禁止把密码、token、带凭证 URL 输出到用户回答、日志、报告或
> 其他工具消息。只能用它们连接这个 slot，用完释放 slot。**

**选 `urls` 键**——完整键集从 `describe_category` 拿；下面只列猜错就连不上的条目：

- PostgreSQL：两个 SQLAlchemy 键只给 psycopg2/psycopg——asyncpg 方言不接受 URL 里的 `options`，
  改用 `libpqAuth` 或用 `connection.searchPath` 自己设 `search_path`；node-postgres 在无密 URL
  旁边传的 `user`/`password` 可能被忽略——用 `libpqAuth`。
- MySQL：Go 的 `database/sql` 驱动不认 `mysql://` URL——用 `connection.host`/`port`/`database`
  自己拼 DSN。
- MinIO：AWS SDK 系客户端必须设 `forcePathStyle: true`（否则桶名被拼进主机名）；minio-py/minio-js
  不收完整 URL——读 `connection.host`/`port`，桶名单独传。
- Chrome：用 `ws` 键（Playwright/Puppeteer/chromedp）——`http` 键只作调试用；它们的 HTTP 自动发现
  与 relay 的路径不兼容。

每个 acquire spec 必须带三个引擎级字段：`callerApp`（哪个套件）、`callerRun`（哪一轮）、
`timeoutSeconds`（TTL——不传 → 400；上限 `kailash.slot.max-timeout`，默认 1h）。其余都是
category 特有的：字段清单从 `describe_category` 拿，不要靠记忆。两个可选字段决定大多数 acquire：

- **`precreateResource`**（三态）——不传用 driver 默认，或 `true`/`false` 覆盖（minio 桶默认不建；
  redis 根本没有资源实体；driver 兑现不了的覆盖值是 400，绝不静默忽略）。
- **`version`**——选资源版本（如 mysql `8.4`）；对照该 category 的注册版本清单（agent 申报实例时随带上报自己本地 driver 的支持清单）校验，并作为
  放置条件把 slot 落到版本匹配的健康实例上。

种子数据可以搭同一个 spec（`seed` 内联 → 一步落到 `PROVISIONED`），也可以 acquire 后紧接着
`provision_slot`——同一条终点，两条路。

### 四种管理模式

**1——一次性实验或复现问题。** acquire → 用 → release。TTL 按实验实际需要定，别按 1h 上限填。

**2——每个测试都从同一份数据开始。** 灌一次，然后反复 stamp：带内联 `seed` acquire →
`snapshot_slot` 加 `autoDeleteOnRelease: false`（长命模板）→ release 源 slot → 之后每次
`acquire_slot` 带 `snapshotId`，返回的就是已 `PROVISIONED` 的新 slot。一次 acquire 里
`snapshotId` + 内联 `seed` 也允许——快照打底，seed 往上叠。想在测试间把同一个 slot 重置而不是
stamp 新的，把它滚回自己的快照（`restore_snapshot`）。快照没有 TTL、没有任何东西自动删——不再
stamp 的要手动删：MCP `delete_snapshot {snapshotId}` 或 REST `DELETE /api/snapshots/{id}`
（每 owner 配额，默认 20）。

**3——多个资源、一套登录。** 每个 spec 都带 `requestedCredentials {username, password}`：组内所有
slot 在基础设施上共享一个账号——典型场景是被测应用只配一对用户名密码，同时连 postgres + minio。
首次用某个用户名 acquire 会创建组并定下密码（之后必须原样重复）；组按 category *和*实例双键，
并把组内 slot 钉在那个实例上；`redis`、`hatchet`、`chrome`、`demo` 对这个字段直接 400。最后一个
成员 slot 释放时组自动解散。

**4——崩溃后清理。** `list_slots` 按你的 `callerApp` / `callerRun` 过滤 → 逐个 `release_slot`。只清
自己应用的 slot 或确认已死的批次；绝不碰正在运行的测试套件的 slot。

### TTL 纪律

`timeoutSeconds` 是兜底，不是计划。每次 acquire 按那个测试的实际需要定，测试一结束就主动释放——
sweeper 在测试中途回收 slot 就是经典的"一分钟前还好用"事故（见下面的诊断问题）。

### 交付物是测试代码时

把 slot 生命周期放进测试里，而不是你的 shell：Java client 的 `KailashSlotExtension` 在
`beforeAll` acquire + 打基线快照、`beforeEach` 恢复基线、`afterAll` 释放（要手动控制用
`KailashSlot`）；Python client 不带插件，自己把 `KailashClient` 包进 fixture。详见下面的「在代码里
用各语言的 kailash client」。

## 在代码里用各语言的 kailash client

当 slot 生命周期属于某个测试套件或工具、而不是你的 shell 时，用你所用语言的官方 client。六个 client
是同一个往返：调 `builder(服务端 URL, Credentials)` 再 `.build()` → acquire 一个带 `callerApp` /
`callerRun` / `timeoutSeconds` 的 spec → 用返回的 `urls` + `credentials` 连 → 在每条退出路径上 释放。

| 语言 | 安装 | 构造 | 释放 |
|---|---|---|---|
| Java | `com.wxcount:kailash-client-java`（Maven） | `KailashClient.builder(url, Credentials.password(u, p)).build()` | `KailashSlot.acquire(client, spec)`，再 `slot.release()` |
| Python | `pip install kailash-client` | `KailashClient.builder(url, Credentials.password(u, p)).build()` | `KailashSlot.acquire(client, request)`，再 `slot.release()` |
| TypeScript | `npm i kailash-client-ts` | `await KailashClient.builder(url, Credentials.password(u, p)).build()` | `await KailashSlot.acquire(client, request)`，再 `await slot.release()` |
| JavaScript | `npm i kailash-client-js` | `await KailashClient.builder(url, Credentials.password(u, p)).build()`；纯 Node 用深层导入 `kailash-client-js/wrapper` | 从 `kailash-client-js/slot` 导入 `KailashSlot`，`await KailashSlot.acquire(client, request)`，再 `await slot.release()` |
| Go | `go get github.com/billgone/kailash/clients/kailash-client-go` | `NewKailashClientBuilder(url, Password(u, p))`，再 `Build(ctx)` | `AcquireSlot(ctx, client, request)`，再 `slot.Release(ctx)` |
| Rust | `kailash-client = "X.Y.Z"`（cargo） | `KailashClient::builder(url, Credentials::Password { username, password }).build().await?` | `KailashSlot::acquire(&client, request).await?`，再 `slot.release().await?` |

申请后用 `KailashSlot`，不要直接调生成层的 release API。调用 `release()` 前先关闭所有使用该 slot 的连接。
服务端释放失败时原错误返回，同一实例回到 `ACTIVE`，可以重试；`ACTIVE` 不代表服务端一定还保留该 slot。
正在 `RELEASING` 或已经 `RELEASED` 时再调只在本地报错，不发请求。
只需要一次性 acquire/release 时，仍可直接用裸 generated API。

用 `KailashSlot` 跑完整生命周期（以 redis 为例；换成你的 category 的 spec——字段形状以 `describe_category` 为准）：

```java
// Java——model 不生成：DTO 来自 kailash-sdk + 该 category 的 plugin sdk artifact
import com.wxcount.kailash.client.test.KailashSlot;

KailashClient client = KailashClient.builder(url, Credentials.password(u, p)).build();
RedisSlotSpec spec = new RedisSlotSpec(null);   // PgSlotSpec 的 schemaSuffix 走构造函数
spec.setCallerApp("my-app"); spec.setCallerRun("run-1"); spec.setTimeoutSeconds(600);
KailashSlot slot = KailashSlot.acquire(client, spec);
try { System.out.println(slot); }
finally { slot.release(); }
```

```python
# Python——具体 spec model 随 client 包一起发
from kailash_client import AcquireRequest, Credentials, KailashClient, KailashSlot, RedisSlotSpec, SlotSpec

client = KailashClient.builder(url, Credentials.password(u, p)).build()
slot = KailashSlot.acquire(client, AcquireRequest(spec=SlotSpec(RedisSlotSpec(
    caller_app="my-app", caller_run="run-1", timeout_seconds=600))))
try:
    print(slot)
finally:
    slot.release()
```

TypeScript、JavaScript、Go、Rust 是同一个形状——build、acquire、用、释放——builder 形式见上
表；docs site 的 [clients 总览](https://billgone.github.io/kailash/clients/) 有六种语言并排的端到端例子。

**测试套件**：Java client 自带替你把整套生命周期跑起来的 JUnit 5 fixtures——`KailashSlot`（手动式，
`AutoCloseable`：一次调用完成 acquire + 打快照，`restore()` 在每个测试前滚回，`close()` 释放）和
`KailashSlotExtension`（声明式：`forSpec(url, spec, Credentials.password(u, p))` 把 acquire+快照 → restore → 释放接进
`beforeAll`/`beforeEach`/`afterAll`；只要连接信息、不要快照/恢复时用
`forSpecWithoutSnapshot`）。Python 不带插件——自己把 `KailashClient` 包进 fixture（函数级 acquire、
teardown 释放）；docs site 有这个模式。

六个 client 共用的行为：

- **版本跟随发版**——用与你 kailash 服务端匹配的 client 版本。
- **认证**：`Credentials.password(...)`（各语言写法见专页）在 `build()` 时登录一次；之后请求带
  `Bearer` token，服务端默认有效期 12h。`logout()` 吊销 token 并清掉本地认证头；要重新认证就调
  `login()`。收到 `401` 不会自动重新登录，也不会重放原请求。HTTP Basic 缺省关闭。
- **错误**归一化为 `status` / `message` / `messageKey` 三元组（Java：带 `RemoteErrorCode` 的异常）——
  按 `messageKey` 分支，不要按消息文本。
- **没有内置超时和重试**——自己注入（per-call 选项、自定义 HTTP client / `fetch`、或 context
  deadline）。
- **多态 spec** 按 `category` 区分。具体 spec DTO 在哪：Java——复用 `kailash-sdk` DTO + 每个 category
  的 plugin sdk artifact（`PgSlotSpec` 在 `kailash-plugin-pg-sdk`）；
  Python/TypeScript/JavaScript/Go/Rust——client 包内的生成 model。

**没有你的语言？** 直接调 REST API（见下一节），或从服务端的 OpenAPI spec 生成自己的 client——docs
site 的 REST API 页两种都讲。（MCP 工具是同一套 API 的 AI 调用面；工具语义与 REST 一一对应。）

## 直连 REST 驱动 kailash

shell 脚本、CI 里的一句话、没有 client 的语言、以及 MCP 不覆盖的管理操作（category enable/disable）
——直接调 API。除登录端点外，所有 `/api/*` 端点都要带 `POST /api/auth/login` 换来的 Bearer token
（`Authorization: Bearer <token>`）；HTTP Basic 缺省关闭；`/actuator/health` 匿名。

核心端点：

- `POST /api/slots`——acquire（spec JSON 见下；可选顶层 `snapshotId` 从模板 stamp）
- `POST /api/slots/{id}/provision`——给 ALLOCATED 的 slot 灌种子
- `POST /api/slots/{id}/snapshot`——打快照（`{"autoDeleteOnRelease": false}` 留可复用模板）
- `POST /api/snapshots/{snapshotId}/restore`——把 slot 滚回自己的快照
- `DELETE /api/slots/{id}`——release（连底层资源一起删）
- `GET /api/slots?callerApp=...&callerRun=...`——列表/过滤（清理用）
- `GET /api/categories` · `GET /api/categories/{cat}/instances`——发现与实例健康
- ROOT 管理操作：`POST /api/categories/{cat}/enable`（实例清单不是 API——它在归属 agent 的
  `agent.yml` 里，agent（重）连时上报）

唯一猜不出来的是 acquire spec——按 `category` 多态：

```bash
TOKEN=$(curl -sS -X POST http://<host>:18080/api/auth/login \
  -H 'Content-Type: application/json' \
  -d '{"username":"<username>","password":"<password>"}' | jq -r .token)

curl -sS -H "Authorization: Bearer $TOKEN" -X POST http://<host>:18080/api/slots \
  -H 'Content-Type: application/json' \
  -d '{"spec":{"category":"postgresql","schemaSuffix":"demo","callerApp":"my-suite","callerRun":"run-001","timeoutSeconds":900}}'
```

token 有效 12 小时；到期后重新登录并更新 `TOKEN`。

带请求体的请求必须带 Content-Length。chunked 上传（Transfer-Encoding: chunked，例如 curl -T -）在进入处理逻辑之前被拒绝，返回 411；curl -d、curl --data-binary @file.json 没问题。单请求上限 69 MiB（超出返回 413）。明显超过上限的请求体可能表现为连接被重置而非 413 响应。

各 category 的字段从 `describe_category` 或 docs site 的 category 页拿。完整端点参考：
[api-reference](https://billgone.github.io/kailash/api-reference/)。不依赖任何 client 直接驱动 API、
以及从 OpenAPI spec 生成自己的 client：[rest-api](https://billgone.github.io/kailash/clients/rest-api/)。

## MCP 工具——意图到工具的映射

服务端暴露 16 个自描述工具，schema 自带参数说明：发现（`list_categories`、`describe_category`、
`list_instances`）、slot 生命周期（`acquire_slot`、`release_slot`、`provision_slot`、`snapshot_slot`、
`restore_snapshot`、`delete_snapshot`）、查询（`list_slots`、`list_snapshots`、`get_slot_health`、
`get_slot_logs`、`get_slot_stats`）、审计（`get_slot_history`、`search_audit_events`）。
`describe_category` 是单资源的权威文档——带约束的字段清单、可复制的 acquire 示例、凭证用法。

> 客户端注记（2026-11-17，ZCode 修复后移除）：ZCode（0.16.x）注入模型的工具可能少于服务端实际
> 暴露的（实测：16 个中只进 14 个；截至 2026-11-27 缺的是 `delete_snapshot`）；服务端本身始终暴露
> 全部 16 个。工具清单里缺你要用的工具时，改走 REST 调用——例如 `snapshot_slot` 对应
> `POST /api/slots/{id}/snapshot`。

schema 告诉不了你的是：一句话该用哪个工具：

- "清理昨天残留的 postgresql slot" → `list_slots {category: "postgresql", callerRun: "<昨天>"}` → 逐个 `release_slot`
- "给我一个 MySQL 8.4 做实验" → `describe_category {category: "mysql"}` → `acquire_slot {category: "mysql", timeoutSeconds: 900, specJson: "{\"version\": \"8.4\"}"}`
- "acquire 超时了 / 响应丢了——重试但别再建第二个 slot" → `acquire_slot` 带 `idempotencyKey`（1-128 个可打印 ASCII 字符）：同一个键 + 未变的 spec 重发，返回既有 slot 而不是再建一个；slot 释放后键即释放（同键换了 spec 是 `400 SLOT-1025`，消息里点名被绑的 slot）。键是 `acquire_slot` 的顶层参数，不是 `spec`/`specJson` 里的字段——放进去会被 `400 SYS-3007` 拒绝（消息点名未知字段）
- "把这个 slot 重置到刚开好的样子" → `restore_snapshot {snapshotId}`（数据级回滚，只滚它自己的源 slot——快照后新建的表保留，被 ALTER 过的表会因列不匹配而失败）；要从那个快照开一个*新* slot → `acquire_slot` 带 `snapshotId`
- "删掉这个快照 / 回收模板配额" → `delete_snapshot {snapshotId}`（模板快照的唯一回收路径——没有 TTL，没有任何自动淘汰）
- "这个 slot 是谁建的" → `get_slot_history {slotId}` 或 `search_audit_events {slotId}`

经 MCP acquire 的 slot 带 `callerApp=kailash-mcp`（`callerRun` 缺省为当天日期）——清理时按这两个字段
过滤，别碰到正在运行的测试批次的 slot。

## 有哪些资源

开箱自带十一个 category：postgresql、elasticsearch、redis、redis-ns、redis-pinned、hatchet、minio、mysql、
chrome、demo（内存态、
零容器——供集成/学习用）、rabbitmq。不要背它们的 spec 字段：`list_categories` 看运行时启用状态（版本、
实例数、容量），`describe_category {category}` 拿单资源的权威文档——由每个插件的自我描述生成，永不与
代码漂移。长篇细节在 docs site 的各 category 页面。

## Plugin SDK——教 kailash 一个新 category

一个插件用一个**零 core diff**的方式新增一种资源 category：一个 Maven 聚合模块，嵌套两个子模块，产出两个
jar——**sdk jar**（契约：`SlotSpec`/`SeedSpec` DTO + `SpecModule` 报到单）和 **driver jar**（运行时：
`SlotDriver` 实现 + Spring 自动配置）。发现机制只有两个标准通道：`SpecModule` 走 `ServiceLoader`（sdk jar
里的 `META-INF/services/...`），driver bean 走 Spring Boot 自动配置（driver jar 里的
`AutoConfiguration.imports`）。第三方 jar 只读挂载到 agent 的 `/plugins`；十一个第一方插件随
`kailash-agent` 镜像发布（引擎镜像零 driver）。两者都只在重启时加载——没有热加载。

Driver 从不起容器、不管容器：基础设施实例在归属 agent 的 `agent.yml` 里声明、运行时按名解析。新 category 默认 disabled
（`kailash.plugin.<cat>.enabled` 缺省 false）——第一次 acquire 前先 enable。

写插件是独立的工作流：完整 SPI 契约、打包规则和测试搭建用 **`kailash-plugin-dev` skill**；权威参考是
docs site 的 [Plugin Development](https://billgone.github.io/kailash/plugin-development/anatomy/) 章节，
`kailash-plugin-demo`（内存态、零容器）是照抄的模板。

## 诊断问题

两条入口、同一套 API：上面的 MCP 工具，或没有 MCP 客户端时用 curl 直连 REST
（`http://<kailash-host>:<port>`，Bearer 认证）。按顺序问三个问题：

1. **服务活着吗？** `curl -s http://<host>:<port>/actuator/health`（匿名）。Connection refused → 栈没起；
   让运维人员启栈。客户端侧做什么都救不活一个没起的服务。
2. **坏在哪一层？** MCP 连通性（见下）、API 错误码（见表）、还是 slot 背后的资源（slot 健康/日志/统计，
   或它的历史轨迹）。
3. **slot 自己怎么说？** `get_slot_health` / `get_slot_logs` / `get_slot_stats`（MCP）或探测端点（REST）
   告诉你 slot 背后的*资源*是否健康——这与 kailash 本身是否健康是两个问题。
   `get_slot_history` / `GET /api/slots/{id}/history` 重建完整轨迹。

### API 错误签名

| 你看到 | 含义 | 做 |
|---|---|---|
| `400 wxcount.validation.failed` | spec 缺必填字段 / 值非法（`timeoutSeconds` 没传、`callerApp`/`callerRun` 超 64 字符） | 对照 `describe_category` 的字段清单核一遍；消息里点名了被拒的字段 |
| `400 SLOT-1025 kailash.slot.spec_field_invalid` | spec 字段校验失败（TTL 传 0 / 负数 / 超上限、标识符白名单、凭证形状……） | 读消息——它逐字带字段名、被拒值与期望规则（例：`timeoutSeconds must be in [1, 3600], got: 0`）；改值；上限 = `kailash.slot.max-timeout`（默认 1h） |
| `400 SLOT-1008 CATEGORY_DISABLED` | category 存在但被禁用（插件缺省一律 disabled；参考栈起栈即全量启用） | ROOT 用户 enable 它（`POST /api/categories/{cat}/enable`）——不在 MCP 职责内 |
| `409 SLOT-1002` | 不会自愈的状态冲突（例如带着活跃 slot 去 disable） | 解决冲突；别无脑重试 |
| `409 SLOT-1017 SLOT_TRANSITIONAL` | slot 上有另一个操作在飞（allocating/provisioning/releasing/...） | 退避后重试同一个请求——它会自愈 |
| `409 SLOT-1021` | acquire-with-snapshot 在快照归属侧找不到可用实例 | 宁拒不换台；查实例健康或放宽来源 slot 的约束 |
| `409 SLOT-1022` | 放置冲突（租户站点耗尽 / 凭证组钉住的实例不可用 / 配额耗尽） | 响应 `message` 写明了具体原因——先读它再重试 |
| `503 SLOT-1010 NO_AVAILABLE_INSTANCE` | 没有健康的已注册实例（含所求版本），或压根没申报实例 | `GET /api/categories/{cat}/instances`；DOWN 的实例靠 agent 下一拍健康心跳恢复，地址/凭证变了的要改 `agent.yml` 并重启 agent |
| `503 AGENT-1003 kailash.agent.disconnected` | slot 的归属 agent 掉线（WebSocket 断开，分离式部署） | 设计如此 fail-fast；agent 重连即自愈——找运维 |
| `422 AGENT-1004 kailash.agent.message_too_large` | 分离式通道消息超过 8 MiB（UTF-8）；`args = [bytes, limit, target]`，`target` 是操作类型名（`ACQUIRE`、`PROVISION` 等）。acquire 的 `bytes` 通常是最坏外壳估计（上界），但 seed 自身超限时早退拒绝报 seed 单体精确大小（完整报文的下界）；provision 报真实大小 | 请求没有发出，agent 仍在线；减小种子或规格内容后重试——别无脑重试原请求 |
| `502 AGENT-1005 kailash.agent.response_too_large` | agent 响应超过 8 MiB（UTF-8）；`args = [bytes, limit, target]` | 指令可能已执行；重试前先核对 slot 或资源状态——agent 仍在线 |
| `503 SLOT-1015 NO_CAPACITY` | 有健康实例但全满了 | 释放泄露的 slot，或在 agent 清单里申报更多实例 |
| `411 SYS-3007` | 请求体是 chunked 发的（`Transfer-Encoding: chunked`），没有 `Content-Length` | 用已知长度的方式发——`curl -d`、`curl --data-binary @file.json`；不要流式上传（`curl -T -`） |
| `413 SYS-3007` | 请求体超过单请求上限 69 MiB（在进入处理逻辑之前检查） | 缩小请求体；分离式部署还有更低的 agent 通道上限 8 MiB（`AGENT-1004`） |
| 几分钟前还好用的 slot 现在 `404` | 它的 TTL 到期被 sweeper 回收了（或有人释放了） | 按真实需要定 `timeoutSeconds`；用完主动释放 |
| Chrome relay 上 `410 SLOT-1016` | relay 背后的 slot 过期了 | 同上——重新 acquire |
| release 报 `403` | slot 属于别人（归属隔离） | 让 owner 自己释放，或找 ROOT |
| `501 SLOT-1020` | 该 category 故意不支持这个操作（如 chrome 快照） | 设计如此——不是 bug |
| `501 SLOT-1023` | 该 category 不支持日志探测（如 chrome slot） | 设计如此——不是 bug |

### MCP 连通性

- **所有 MCP 工具都连不上**：kailash 栈没起 → 用上面的 health curl 确认；MCP server 是内嵌的，栈全死它
  也跟着没——退回到容器日志 + curl，并找运维人员。
- **报错带 session / "Session not found"**：已不可能出现——端点是无会话的（见上）。kailash 重启
  不会让连接失效；若重启后工具不可达，按「栈没起来」排查（上面的 health curl）。
- **MCP 能连但返回 401**：token 过期或被吊销（服务端有效期 12 小时）——经
  `POST /api/auth/login` 重新登录，替换 MCP 配置里的 `Authorization`，重启 agent 会话。若登录本身
  返回 401，则是用户名或密码不对。
- **栈切到 external 认证模式后 MCP 连不上**：external 模式的 Bearer token 由 IAM 签发，**不走本地
  `/api/auth/login`**。本指南按 local 模式（部署缺省）写；切 external 改变的是 token 来源，`Authorization` 头的形状不变。

### 实例健康，解释一下

健康值来自归属 agent：它按心跳节拍（默认 10s）探测自己的实例并上报实测值——"实例 DOWN"在下一拍
（约 10s）出现，下一拍健康上报即自动翻回。若整个 agent 掉线（WebSocket 断开），其名下实例全部 DOWN，
直到它重连重新注册。资源永久搬家或凭证轮换时，改 agent 的 `agent.yml` 并重启 agent——注册是声明式
全量替换 upsert，不是 REST 调用。

### 清理残留 slot

`list_slots`（按 callerApp/callerRun/createdAt 过滤）→ 逐个 `release_slot`。只清理
`callerApp=kailash-mcp` 的 slot 或确认已死的批次（旧的 `callerRun` 日期）；**绝不碰正在运行的测试套件
acquire 的 slot**。release 永远连底层资源一起 deprovision。

## 文档与参考

- **官方 docs site（English + 简体中文）**：https://billgone.github.io/kailash/ —— 快速开始、概念、每个
  category 一个页面、clients、指南（JUnit IT / pytest fixtures / 凭证组 / seed 与快照 / chrome 隧道 / Web UI）、
  运维管理、插件开发、API 参考，以及一个按症状组织的 FAQ。本 skill 与 docs site 冲突时，以 docs site
  为准。
- **`describe_category` 是永不漂移的单资源文档**——由每个插件的自我描述生成，优先于任何背下来的字段
  清单。
- **docs site 源码**：kailash 仓内的 `kailash/docs-site/`（MkDocs Material）——本地预览
  `python3 docs.py serve`，门禁 `python3 docs.py check`。

## 边界（不要做）

- 管理操作不在 MCP 里：category enable/disable、用户管理、删除 hatchet tenant——指给用户
  走 curl/文档的路，不要绕。实例清单根本不是 API：它在归属 agent 的 `agent.yml`（运维侧文件，声明式）。
- Slot 有 TTL（上限 1h）会被自动回收——但用完要主动释放；别把 TTL 当默认清理手段。
