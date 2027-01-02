# 实例池与放置

有几台 PostgreSQL，申请会分到哪台？遇到 503，是服务没起来，还是容量用完了？
先看实例列表，再看下面的健康和选择规则。你负责部署的话，实例地址和容量由 agent
申报；安装步骤在[部署自己的实例](../getting-started/deploy-your-own.zh.md)。

## 实例池

kailash 引擎是纯控制面：自己不起容器、不持有任何基础设施凭证。它管理的是一份**实例**注册表——真实的数据库服务器、消息队列、浏览器——以行的形式存在 meta 数据库里。每个实例都归属于一个**数据面 agent**（真正对资源执行 driver 操作的进程）；每个 slot 一定落在某个已注册实例上，slot 行会记下是哪台。

在内置 compose 栈里约定**实例名 = compose 服务名**：PostgreSQL 服务 `pg-1` 申报为实例 `pg-1`，其余同理（`es-1`、`redis-1`、`minio-1`、`hatchet-1`、`mysql-8`、`mysql-9`、`rabbitmq-1`、`chrome-1`）。

## 申报：agent.yml 是唯一注册通道

实例在归属 agent 的 `agent.yml` 里**声明式**申报——一份静态文件，agent 启动时读取，逐实例列名 name、category、endpoint、capacity、site 和 admin 凭证。启动时（以及每次重连时）agent 把整份清单作为 `agent.register` JSON-RPC request 发给引擎，语义是**全量替换**。请求携带 `agentVersion`；控制面校验通过、注册事务提交后，响应返回 `engineVersion` 与 `heartbeatIntervalSeconds`。agent 收到合法成功响应后才标记已注册、开始心跳与结果上报并恢复健康：

- 重申报**本 agent** 已拥有的同名实例时，按名称更新其字段值（version、endpoint、capacity、tenant、site），admin 凭证列始终清空；
- **其他 agent** 已拥有的同名实例不能靠重新申报抢过来：整次 register 被拒（`409 SLOT-1026 INSTANCE_AGENT_MISMATCH`）、整批回滚，抢名 agent 停止注册、进程继续运行，健康端点只返回 `DOWN`。失败原因在 agent 的 WARN 日志里，修正申报后重启 agent。两个 agent 意外共用同一实例名的存量部署升级后从静默共存变为 fail-fast；合法接管 = 从归属 agent 的申报清单摘除该实例或由运维清 DB 行。（两个 agent 并发首注册同一全新名会撞数据库唯一键——败者报通用错误而非 409，其重发的 register 收敛为上面的干净 409。）
- agent 不再申报的实例会被**移除**；若实例仍有租约（没有池资源引用的 slot，或非 `READY` 的 PostgreSQL 池资源），或仍有任何 PostgreSQL 池资源（含 `READY`），引擎拒绝整次报文（`409 SLOT-1013`），防止改文件时遗留正在使用的 slot 或可复用凭证。其他 category 不读取 PostgreSQL 池资源表。对分离式 agent 来说这是终态拒绝：它停止注册、健康端点只返回 `DOWN`，直到你把该实例加回 `agent.yml`（或释放 slot 并销毁池资源）并重启 agent；
- 每次注册都会刷新 `registered_at` 时间戳，运维可以识别「长期未再注册」的实例。

要增删或调整实例，改所属 agent 的 `agent.yml` 并重启 agent。它会重新注册完整清单，
引擎按新清单更新记录。这里没有实例注册 REST API 或 CLI；原先的
`PUT/DELETE /api/categories/{category}/instances/{name}` 已退役。

两种宿主形态共用同一份文件格式和同一套键（一份 schema、两种宿主）：

- **分离式 agent**——独立的 `kailash-agent` 进程，持一条到引擎的反向 JSON-RPC WebSocket 外连，注册走这条连接。公共、局域网、BYOC 三类 agent 都是这个形态。
- **一体式（内嵌 agent）**——agent 内核跑在引擎自己的 JVM 里（`kailash.agent.embedded=true`，配置指向同一份 `agent.yml`），注册是进程内受信直调，实例归属约定 agentId `agent-embedded`。内嵌 agent 是系统提供的，归属 **PROVIDER 池**（无租户、无站点）：它的 `agent.yml` 不得申报 `site`（申报了会以 `400 site must not be declared …` 被拒，引擎启动失败）；租户经下文「放置」一节里的 PROVIDER 兜底用到它的实例。

注册校验是 fail-fast 的，但刻意**不探连通性**：category 必须存在（插件 spec 报到单申报）、申报版本必须匹配 agent 自己上报的 `supportedVersions` 清单、`capacity ≥ 1`、endpoint 过 SSRF 防护。MinIO 还有一条 endpoint 形态约束：必须是裸 `http(s)://host:port`，scheme 必须小写，端口必须显式且在 1-65535，不带 userinfo，path 为空或只有 `/`，不带 query 或 fragment。agent 启动时、首次 register 前先在本地校验，坏申报直接拒绝、不会进入重连循环。`agent.register` 是 WebSocket 上的 JSON-RPC request，不是 HTTP 请求；控制面校验失败时先返回带 `httpStatus`、`messageKey`、`message` 的错误响应，约 5 秒后关闭连接。agent 将失败打一条 WARN 并停止注册，健康端点只返回 `DOWN`，修正后重启 agent 才会再次注册。注册还会比较三段数字版本：agent 比控制面新时以 `409 AGENT-1006`（`kailash.agent.version_incompatible`）拒绝；版本较低或相同时允许，版本不同则双方各打一条包含双方版本的 info 日志。其他 category 没有 MinIO 这条形态约束（例如 PostgreSQL 的 JDBC URL 带数据库名 path 是合法的）。引擎不探测 endpoint、也看不到凭证——只有跑在资源旁边的 agent 两样都够得着。所以连不通的实例不是注册错误：它会在 agent 的心跳上报到达后以 `healthy=false` 出现（见下）。

`GET /api/categories` 能看到每个 category 的池状态——注册了几台实例（`instanceCount`）、当前健康几台（`healthyCount`）；`GET /api/categories/{category}/instances` 列出实例本身（任何已认证用户都可读，每个条目带归属 `agentId`）。

## 健康：agent 上报，引擎不探测 { #health-probing }

健康分两层：

- **实例健康**——agent 探测本地实例，并通过 `agent.heartbeat` notify 上报结果，缺省节拍为
  **10s**。standalone agent 的节拍由控制面 `kailash.agent.heartbeat-interval` 经注册响应下发，
  本地 `agent.heartbeat-interval` 只管连接保活轮周期；内嵌 agent 仍由本地
  `agent.heartbeat-interval` 决定实例健康节拍。各 category 使用自己的探测方法，例如 MySQL 执行
  `SELECT 1`，默认探测检查 TCP 连接。引擎要收到连续 `kailash.agent.heartbeat-unhealthy-strikes`
  （默认 **3**）次不健康结果才标记 DOWN。在达到阈值之前，该实例仍可被选中，acquire
  可能返回 driver 的实际连接或操作错误。一次健康上报即可恢复 UP 并清空失败计数。
  DOWN 实例不再接受新的分配，但实例记录和已有 slot 不会因此被删除。
- **agent 存活**——分离式 agent 的存活就是它的 WebSocket 连接：断连立即把该 agent 判 DOWN、名下实例全部翻不健康（落陈旧标记），重连后的 register 成功才恢复。一体式 agent 没有连接可断；它的健康循环只上报实测值。

心跳探测也会采集**实例级数值指标（gauges）**。agent 默认每 10s 探测一次，并采集插件声明支持的指标；当前仅 PostgreSQL 插件上报连接数与 `max_connections` 上限，其余 category 上报 `null`。各键含义见 [PostgreSQL 页](../categories/postgresql.zh.md#instance-gauges)。指标与健康结果一起上报，按实例保存，并以只读 `gauges` 字段出现在实例列表中；category 详情的 `gaugeFields` 说明可用的指标键。`gauges` 是**最近一次采集值，不是实时值**；agent 断连后停止更新，但保留已有值，离线的 BYOC 实例也是如此。某次采集失败时该次上报为 `null`，不影响健康判定。应结合 `healthy` 和 `lastProbeDetail` 查看当前状态；`lastProbedAt` 也可能记录断连时间，不能当作 gauges 的采集时间。当前没有单独的 gauges 时间戳。

DOWN 实例上的存量 slot 在自己的操作碰到资源之前照常可用；新的 acquire 会避开它（没有健康候选时 `503 SLOT-1010`）。

每一次真实的健康翻转——心跳侧达到防抖阈值的翻下与恢复、断连 DOWN 翻转、注册时的重置（含跨 agent 撞名接管，
`detail_json` 同步记录 `previousAgentId`）——在业务事务与审计写入都正常完成的前提下，恰记一条
`INSTANCE_HEALTH_CHANGE` 审计事件（审计行与业务行在同一事务里提交，一成一败——全仓审计共用约束，非并发竞态）。仅翻转时记；翻转方向、连续失败计数与探测明细摘要随 `detail_json` 携带。ROOT 可经[审计端点](../api-reference.zh.md#audit)按
`category` + `eventType` 过滤列出某类别的健康翻转史，再按返回行的 `resourceName` 字段定位到具体实例（查询端点不支持按
resourceName 过滤）。

## 放置：你的 slot 落在哪台

acquire 时引擎跑一条固定流水线。租户是第一道：USER 的候选 = **本租户**的健康实例（ROOT 是平台运维方、全池候选——它的 slot 不落租户归属）。你能**读到什么**也按同一规则：实例列表与 category 实例计数按「请求者可见实例」取口径，`totalUsed` 维持跨租户聚合的全局 slot 计数。使用分离式 agent 的单租户部署（一切都在内建 `default` 租户里）行为不变。一体式形态有一处看得见的差别：内嵌实例是 PROVIDER 池成员，`default` 租户经下面的兜底用到它们，拿到的 slot 带 `provider: true`。

1. **站点序列**——租户配了 `sitePriority`（ROOT 专属 `PUT /api/tenants`）则每个站点按序成为一个候选段；没配 = 没有站点维、全池一段。站点在归属 agent 的 `agent.yml` 里逐实例申报（同一 agent 的全部实例必须申报一致）。
2. **段内硬过滤**——健康、enabled、版本匹配、有余容、凭证组绑定创建实例、快照绑定来源实例及所属 agent——候选必须全过。
3. **client 亲和**——请求带了 `clientId`（见[认证与归属](auth-ownership.zh.md#clientid-placement-hint)）时，该 client 上次 acquire 的实例只要还在当前段候选里就直接用它。
4. **加权评分**——否则挑 `(activeSlots + 排队指令数 + 1) / weight` 最小的那台，并列取名字字母序最小。`activeSlots` 是“有租约的数量”：没有池资源引用的 slot 数 + 非 `READY` 的 PostgreSQL 池资源数；`READY` 池资源不计数，其他 category 不读取 PostgreSQL 池资源表。`weight` 按 agent 申报（一个 agent 名下实例一个值，同批申报必须一致），只在**本池内**相对比较——按自己的压测/机型设置。
5. **下一段，然后 PROVIDER 池**——某段候选耗尽（全满/全不健康/被过滤）就进下一站点；全部站点耗尽后，`providerFallback=ENABLED` 的租户落入共享 **PROVIDER 池**（PROVIDER 池 agent 的实例，无站点概念）——受该租户 `providerSlotQuota` 个活跃 PROVIDER slot 的配额约束。租户经 PROVIDER 兜底获得的 slot 带 `provider: true` 且 `site: null`——你的工具能看出它跑在兜底容量上。ROOT 直接选中 PROVIDER 实例时不走兜底，`provider` 仍为 `false`。兜底 `DISABLED`（或配额耗尽）时 acquire 失败：`409 SLOT-1022`。这条对内嵌 agent 同样成立：兜底关闭后，租户完全用不了内嵌 agent 的实例。

容量复核最后仍在行锁内进行，两个并发 acquire 不会把某台实例的 `capacity` 超卖。

别把 `clientId` 当成重试键。它影响**新 slot 放在哪台实例**，尽量复用该 client 上次的
选择；`idempotencyKey` 则识别**同一次获取的重试**，返回已有 slot。两个字段可以一起传：
键未命中时照常按 `clientId` 选择实例，命中时直接返回首次分配的 slot，不再执行选择。
详见[幂等 acquire](slots-lifecycle.zh.md#idempotent-acquire)。

错误形态：没有健康候选 → `503 SLOT-1010`（`NO_AVAILABLE_INSTANCE`）；有候选但全满 → `503 SLOT-1015`（`NO_CAPACITY`）；放置流水线拒绝（兜底禁用、钉住的组不可用、PROVIDER 配额耗尽）→ `409 SLOT-1022`，其 `message` 是逐字诊断文案。acquire 请求里传 `whenFull: "WAIT"` 可以排队等容量空出来，而不是立即失败。注意每种状态的 slot——包括 `FAILED`——在 release 之前都占着容量。

## 多版本路由

有版本概念的 driver 会声明它支持的模式——MySQL driver 声明 `8.*` 和 `9.*`——每个 agent 在注册实例时把自己本地 driver 的清单一并上报，引擎逐实例落存（`supported_versions` 列）并聚合成 category 的 `supportedVersions`。内置栈申报了两个 MySQL 实例 `mysql-8` 和 `mysql-9`，所以 spec 里写 `version: "8.4"` 只会路由到 `mysql-8`，`version: "9.1"` 只会路由到 `mysql-9`；不写 `version` 则由放置在该 category 全部健康实例里挑。不在申报清单里的版本串在 acquire 时直接拒掉：`400 SLOT-1025`。

## 接下来

左右放置的 spec 字段（`requestedCredentials`、`version`、`precreateResource`）详见 [spec 与凭证](specs-credentials.zh.md)；放置之后 slot 的经历见 [slot 与生命周期](slots-lifecycle.zh.md)。
