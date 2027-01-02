# API 参考

已经知道要做什么，只差端点、参数或权限时，直接查下面的表。第一次调用可以先看
[REST API 示例](clients/rest-api.zh.md)。公开 API 的当前契约以运行实例提供的
[OpenAPI](#the-openapi-spec) 为准；这里也列出未进入公开 OpenAPI 的内部服务端点，
方便部署和排障时查阅。

## 约定 { #conventions }

- **Base URL**——本站示例都用 `http://<your-host>:48080`；换成你实例的 host 与 API 端口即可。
- **认证**——除登录端点外，`/api/*` 请求需要认证。先调 `POST /api/auth/login` 传入用户名和密码，再在每个受保护请求上带 `Authorization: Bearer <token>`。token 默认有效 12 小时；到期后重新登录。收到 `401` 不会自动重新登录，也不会重放原请求。HTTP Basic 缺省关闭；只有验证 Basic 通道本身时才设置 `KAILASH_AUTH_BASIC_ENABLED=true`。`POST /api/auth/login`、`/v3/api-docs` 与 `/actuator/health` 可匿名访问。`/actuator/metrics` 与 `/actuator/prometheus` 仅 ROOT 可调用，USER/AGENT 返回 403。见[认证与归属](concepts/auth-ownership.zh.md)。
- **角色**——`ROOT` 是管理员角色；下文的「any user」指 `ROOT` 或 `USER`。`AGENT` 是给数据面进程用的服务账号，不是给人用的 slot 消费账号；白名单只有 `/api/internal/dataplane/**`、只读 `GET /api/categories` 及其子路径、`/api/auth/**`。其余 `/api/*` 一律 403——包括 `GET /api/slots` 与 `GET /api/users/me`。slot 与 snapshot 端点还受**归属**门禁：非 ROOT 调用方只能碰自己 acquire 的资源。
- **错误**——失败返回 JSON body，含 `code`、`message`、`messageKey`、`args`。`code` 是稳定可 grep 的 `PREFIX-NNNN` 形态（如 `SLOT-1017`）；全表见[下方错误码节](#error-codes)。bean 校验失败（请求体缺必填字段）以 `400` + message key `wxcount.validation.failed` 呈现。请求体里的未知字段（拼写错的键，或放错层级的字段——比如把 `idempotencyKey` 放进 `spec` 而不是 acquire 请求的顶层）以 `400 SYS-3007` 拒绝；此前它们被静默忽略，导致拼写错的 `idempotencyKey` 看起来被接受、实际什么都没做。`400` 响应的 message 会点名违规字段；MCP 面的工具错误消息以同样形态点名。
- **请求体**——带请求体的请求必须带 `Content-Length`。以 `Transfer-Encoding: chunked`
  发送的请求体在进入处理逻辑之前被拒绝，返回 `411`（`SYS-3007`，message 为
  `Content-Length header is required; chunked request bodies are not supported`）。
  单请求上限 **69 MiB**（seed 见 [seed 与快照](guides/seeds-and-snapshots.zh.md)）；
  声明的 `Content-Length` 超过上限返回 `413`。明显超过上限的请求体可能表现为
  连接被重置而非 `413` 响应。
- **过渡态**——端点答 `409 SLOT-1017`（`SLOT_TRANSITIONAL`）意味着同一 slot 上另一个操作的 driver IO 正在进行；语义是**稍后重试**，会自愈。见 [slot 与生命周期](concepts/slots-lifecycle.zh.md#why-you-sometimes-get-409-slot_transitional)。

## slot { #slots }

acquire 请求使用 `AcquireRequest`。先填必需的多态 `spec`，其中 `category` 决定资源类型；
其余顶层字段按需要选用：

- `snapshotId`：从快照准备新 slot。
- `whenFull`：默认 `FAIL_FAST`；需要等容量时用 `WAIT`。
- `clientId`：最多 128 个可打印 ASCII 字符；过长、控制字符或非 ASCII 返回 400。
  同租户、同 category 的新申请会尽量使用该 client 上次的实例。多个 runner 共用账号时，
  给它们不同的 `clientId`，避免混用这个偏好。它不参与权限检查，伪造别人的值也只影响
  同租户的分配偏好。
- `idempotencyKey`：用于同一次获取的重试，要求 1–128 个可打印 ASCII 字符。
  空串、过长或非法字符返回 `400`。绑定的 slot 仍有效时，同键和原样 `spec` 返回已有
  slot；释放或回收后，键可复用。键也绑定首次请求的 `snapshotId`，修改 spec 或快照后
  用同键重发会返回 `400`。详见[幂等 acquire](concepts/slots-lifecycle.zh.md#idempotent-acquire)。

| Method | Path | 谁能调 | 说明 |
| --- | --- | --- | --- |
| `POST` | `/api/slots` | any user | acquire 一个 slot；body 携带 spec（及可选 `snapshotId`/`whenFull`/`clientId`/`idempotencyKey`）。调用方成为 slot 的 owner。 |
| `GET` | `/api/slots` | any user | slot 分页列表，只可见自己的（ROOT 全见）。过滤：`category`、`status`、`ownerUsername`、`callerApp`、`callerRun`（逗号分隔多值、组内 OR）、`q`（大小写不敏感 contains）、`page`（0 起）、`size`（缺省 20、上限 100——越界 400）、`sort`（缺省 `createdAt,desc`，字段过白名单）。 |
| `DELETE` | `/api/slots/{slotId}` | owner 或 ROOT | release 并删除 slot 行。池化 PostgreSQL slot 会等到旧角色变为 `NOLOGIN`、schema 权限撤掉、该角色的全部后端终止后才返回；删除 schema/role 并重建空资源在后台异步完成。非池化资源仍同步 deprovision。没有「只删行」的路径。 |
| `POST` | `/api/slots/{slotId}/provision` | owner 或 ROOT | 加载请求体中的 seed，成功后将 slot 设为 `PROVISIONED`。 |
| `POST` | `/api/slots/{slotId}/snapshot` | owner 或 ROOT | 给 slot 数据打快照；返回新建的快照对象。body 可选：`autoDeleteOnRelease`（缺省 `true`——快照随 slot release 自动删除，显式 release 与 slot TTL sweeper 回收都生效；传 `false` 保留为长期模板）。 |

每个 slot 响应（acquire 响应与每条列表行）都在常规账目字段之外携带连接信息：

- `connection`——结构化连接事实，多态对象，以自身的 `category` 字段为鉴别键（每个 category 一种形态：PostgreSQL 加 `database`/`searchPath`，mysql 加 `database`，rabbitmq 加 `vhost`/`managementUrl`，redis 加 `db`/`channelPrefix`，hatchet 带 `managementUrl` 且地址无 scheme，chrome 带 `path`……）。你的客户端用不了现成 URL 时从这里取字段——不要去解析 URL 字符串。
- `urls`——拿来即用的连接串，每次响应由 `connection` + `credentials` 现算（不落库）。无密键不含凭证；同名键加 `Auth` 后缀即带密键（如 PostgreSQL 的 `jdbc`/`jdbcAuth`、redis 的 `redis`/`redisAuth`），形态按客户端协议定（userinfo 或 query）。键集由各 category 自有——逐键表格在各 [category 页](categories/postgresql.zh.md)。
- `credentials`——slot 自己的账号，绝不是实例管理员。

同样的响应还带三个只读放置字段：`tenantId`（归属租户；ROOT 平台级 acquire 与存量行为 `null`）、`site`（slot 落在的实例站点；PROVIDER 池交付为 `null`）、`provider`（`true` = 该 slot 由共享 PROVIDER 池交付——你在用兜底容量，自己可感知）。内嵌的 `instance` 描述也带归属字段。见[实例池与放置](concepts/instances-placement.zh.md)。

所有 category 共享的 spec 字段——`timeoutSeconds`（必填）、`callerApp`、`callerRun`（都必填），加可选的 `requestedCredentials` / `precreateResource` / `version`——见 [spec 与凭证](concepts/specs-credentials.zh.md)；各 category 专属字段见 [Categories 章](categories/postgresql.zh.md)。PostgreSQL 还接受可选 `pool` 对象：`pool.empty=null`（或空 `pool` 对象）跟随服务端和 agent 开关，`true` 强制要求空资源池，`false` 强制走同步非池化路径；完全不传 `pool` 走非池化路径。资格、预热和容量规则见 [PostgreSQL](categories/postgresql.zh.md#empty-resource-pool)。

## slot 观测 { #slot-observability }

只读探测，由 driver 对活资源实现。

| Method | Path | 谁能调 | 说明 |
| --- | --- | --- | --- |
| `GET` | `/api/slots/{slotId}/health` | owner 或 ROOT | 对 slot 资源跑 driver 的健康探测。 |
| `GET` | `/api/slots/{slotId}/logs` | owner 或 ROOT | 日志检索，分页，可带 `query` 关键词过滤。`page`（0 起）、`size`（缺省 50、上限 200——越界 400）。 |
| `GET` | `/api/slots/{slotId}/stats` | owner 或 ROOT | 资源相关的数据统计。 |
| `GET` | `/api/slots/{slotId}/history` | owner 或 ROOT | 该 slot 的审计轨迹：全部已记录事件，`occurredAt` 升序，不分页。 |

## slot 用量数据 { #slot-usage-data }

要看资源用了多少数据，查 samples 或 hourly；要看某个用户申请和持有资源的情况，
查 summary。后台默认每 5 分钟采样一次，保留 30 天，并按小时汇总。记录归 slot 的
持有者（`owner` 是 userId），所以 release 后仍能查询历史。USER 只看自己，ROOT 可
查询全部或用 `owner` 过滤。

| Method | Path | 谁能调 | 说明 |
| --- | --- | --- | --- |
| `GET` | `/api/slot-stats/samples` | any user | 原始采样行分页（缺省 5 分钟一轮、保留 30 天），只可见自己 slot 的（ROOT 全见）。过滤：`slotId`（精确）、`category`（逗号分隔多值、组内 OR）、`from`/`to`（ISO-8601 作用于 `sampledAt`，双端含；`from > to` 是 400）、`page`（0 起）、`size`（缺省 20、上限 100——越界 400）、`sort`（缺省 `sampledAt,desc`，字段过白名单）、`owner`（仅 ROOT）。哨兵值表示探针失败而非数据：`docCount = -1` 与 `sizeBytes = "unknown"`——按「未知」展示，禁止当 0/空。 |
| `GET` | `/api/slot-stats/hourly` | any user | 小时预聚合组行分页（聚合键 = 小时 × owner × 租户 × agent × category——无 `slotId` 维），只可见自己 slot 的（ROOT 全见）。过滤：`category`（逗号分隔多值）、`from`/`to`（ISO-8601 作用于 `hourBucket`，双端含；`from > to` 是 400）、`page`/`size` 同上、`sort`（缺省 `hourBucket,desc`）、`owner`（仅 ROOT）。该组无任何有效采样（探针全失败）时 `docCountLastSum`/`docCountMax` 为 `null`——是「未知」不是 0。 |
| `GET` | `/api/usage/summary` | any user | 每用户用量汇总（六项指标 + 快照数量/字节合计 + 最新小时数据量）。USER 恒收窄到自己单行；ROOT 按用户分页全量 + `owner`（userId）过滤。`from`/`to` 只作用于六项指标（审计口径）；快照数量/字节是当前存量、`latestHour` 取最新 rollup 行——两者都不受窗口限制。`page`（0 起）、`size`（缺省 20、上限 100）。 |

`/api/usage/summary` 的六项审计统计如下，不是 slot 的实时探针结果：

| 字段 | 含义 |
| --- | --- |
| `acquireCount` | 成功申请次数。 |
| `acquireFailureCount` | 申请失败次数。 |
| `releaseCount` | RELEASE 事件次数，包括失败事件和 sweeper 回收。 |
| `avgLifetimeMs` | 平均持有时长，毫秒。 |
| `maxLifetimeMs` | 最长持有时长，毫秒。 |
| `totalLifetimeMs` | 累计持有时长，毫秒。 |

三项时长只统计 `RELEASE` / `SUCCESS` 且 `slotLifetimeMs` 非空的审计事件；没有样本时为 0。
这六项受 `from`/`to` 窗口限制；当前快照存量与 `latestHour` 不受该窗口限制。

## 快照 { #snapshots }

需要临时重置测试数据时，保留默认的 `autoDeleteOnRelease: true`，快照会随源 slot
释放或到期回收而删除。要在下一轮运行继续使用，设为 `false`：这类模板没有 TTL，
用完由 owner 或 ROOT 显式删除。详见[快照](concepts/snapshots.zh.md)。
别人的快照和不存在的快照都返回同一个 404，不会透露它是否存在。

| Method | Path | 谁能调 | 说明 |
| --- | --- | --- | --- |
| `GET` | `/api/snapshots` | any user | 快照分页列表，只可见自己的。过滤：`slotId`（精确）、`q`、`page`/`size`/`sort` 同上。 |
| `POST` | `/api/snapshots/{snapshotId}/restore` | owner 或 ROOT | 将快照内容恢复到其**源 slot** 的资源空间；保留还是重建结构由 category 决定，不能把 PostgreSQL 的数据级恢复规则套用于其他类型。该 slot 必须还存在。要从快照**生成新 slot**，不要用这个——acquire 时带 `snapshotId`（见[快照概念页](concepts/snapshots.zh.md)）。派发为两条按序指令（先 admin 步、后 slot 步），各带独立 1800 秒缺省预算——两条指令的标称等待预算合计 3600 秒，实际接近单步（详见[快照概念页](concepts/snapshots.zh.md)的超时预算节）。 |
| `DELETE` | `/api/snapshots/{snapshotId}` | owner 或 ROOT | 删快照（连同 payload）。 |

## 资源类型 { #categories }

category 发现对所有用户开放；enable/disable 热开关仅 ROOT（[实例与开关](administration/instances-and-enablement.zh.md#category-enablement-the-hot-switch)）。disabled 的 category 仍然可见、实例照常申报——`enabled` 只门控 acquire。

| Method | Path | 谁能调 | 说明 |
| --- | --- | --- | --- |
| `GET` | `/api/categories` | any user | 列全部 category，含 `enabled`、`supportedVersions`（从已注册实例上报的版本清单聚合）、`sdkVersion` 与实例健康计数。**多租户口径**：`instanceCount`/`healthyCount`/`totalCapacity` 按「请求者可见实例」计数（USER 看本租户；ROOT 与无租户 AGENT 账号看全量）；`totalUsed` 维持全局口径（跨租户聚合的 slot 计数）。 |
| `GET` | `/api/categories/{category}` | any user | 单个 category 详情：运行态 + spec/seed 字段内省。详情还带 `gaugeFields`——自描述清单（`name` + `description`），声明该 category 的实例探测会上报的实例数值指标键（比如 PG 上报 `connections`/`connections_limit`）；无指标采集的 category 返回空清单。未知 category → 404。 |
| `POST` | `/api/categories/{category}/enable` | ROOT | 把 `enabled` 翻为 true。幂等；未知 → 404（`SLOT-1009`）。 |
| `POST` | `/api/categories/{category}/disable` | ROOT | 把 `enabled` 翻为 false。幂等；未知 → 404；仍有活跃 slot → 409（`SLOT-1002`）。 |

## PostgreSQL 空资源池管理 { #postgresql-empty-pool-administration }

下面两个端点用于查看 [PostgreSQL 空资源池](categories/postgresql.zh.md#empty-resource-pool)，均仅 ROOT 可调用；USER 与 AGENT 账号返回 403。列表不返回 schema 名、角色名、密码或连接地址。

| Method | Path | 谁能调 | 说明 |
| --- | --- | --- | --- |
| `GET` | `/api/admin/pg-pool/resources` | ROOT | 每个 PostgreSQL 实例一条：`instanceName`、有租约上限 `capacity`、独立池上限 `poolCapacity`、按状态计数 `stateCounts`、最老等待年龄 `oldestWaitSeconds`、脱敏错误 `lastError`。 |
| `POST` | `/api/admin/pg-pool/resources/{id}/discard` | ROOT | 管理员确认资源无法恢复后，将其标为永久销毁。调用只把资源置为 `DISCARDING`，物理清理由后台异步完成。资源 id 不存在 → 404。 |

`stateCounts` 的键为资源状态：`PREPARING`、`READY`、`IN_USE`、`REVOKING`、`RECYCLING`、`DISABLED`、`DISCARDING`。`oldestWaitSeconds` 只统计 `PREPARING`、`REVOKING`、`RECYCLING`、`DISCARDING`；没有等待资源时为 `null`。`lastError` 是脱敏后的失败摘要，不含 SQL 原文或凭证。

## agent 指标 { #agent-metrics }

agent 指标转发的手动控制入口，机制见[指标与监控](administration/metrics.zh.md#manual-refresh-post-apiagent-metricsrefresh)。

| Method | Path | 谁能调 | 说明 |
| --- | --- | --- | --- |
| `POST` | `/api/agent-metrics/refresh` | ROOT | 立即拉取全部在线远端 agent 的指标快照。每个 agent 一条结果（`success`、`failed` 或 `skipped`）；可选的 `agentId` query 参数把刷新收窄到单个 agent。 |

## 实例 { #instances }

实例注册是算力进池的方式——实例在归属 agent 的 `agent.yml` 里声明，经 agent 注册通道到达控制面（[实例与开关](administration/instances-and-enablement.zh.md)）。列表里的凭证是脱敏的。

| Method | Path | 谁能调 | 说明 |
| --- | --- | --- | --- |
| `GET` | `/api/categories/{category}/instances` | any user | 列该 category 的已注册实例，带实时 `healthy` 与 `activeSlots` 计数。`activeSlots` 是“有租约的数量”：没有池资源引用的 slot 数 + 非 `READY` 的 PostgreSQL 池资源数；`READY` 池资源不占实例容量，其他 category 不读取 PostgreSQL 池资源表。**多租户过滤**：USER 只见本租户实例；ROOT 与无租户 AGENT 账号（平台基础设施）见全量；带租户的 AGENT 见本租户。每条带 `agentId`（归属 agent 账号），以及只读归属字段 `tenantId`/`site`。每条还带三个只读探测字段：`lastProbedAt`（最近探测或健康状态更新时间；断连使实例从健康转为不健康时更新为断连时间，实例已不健康时可能保留原时间。它不是 gauges 的独立采集时间，应结合 `healthy` 与 `lastProbeDetail` 判断状态）、`lastProbeDetail`（探测明细文本，三种形态：探测成功 = driver 的探测上下文，如 `SELECT 1 ok`；实例探测失败 = driver 的真实失败原因，如 `SELECT 1 failed: Connection refused ...`；agent 普通断连 = 带普通断连 close reason 的 `agent down` 标记——实例离线的断连原因直接看这里。这不是注册拒绝路径：注册拒绝原因看 `agent.register` 错误响应和 agent 的 WARN 日志，该路径的 close reason 只有 `register rejected`）、`gauges`（最近一次采集的实例数值指标，如 PG 的 `connections`/`connections_limit`；未采集或最近一次采集失败时为 `null`。agent 断连后保留旧值，当前没有单独的 gauges 采集时间戳）。这三个字段只在本列表端点有值——slot 响应不带探测期数据。实例注册/摘除的 REST 端点已退役——实例在归属 agent 的 `agent.yml` 里声明，经 agent 的注册通道（全量替换语义）到达控制面。 |

## 认证 { #auth }

Bearer 通道的 token 兑换。完整认证模型——默认使用 Bearer、可选的 Basic 通道、`?token=` 回退——见[认证与归属](concepts/auth-ownership.zh.md)。

认证过滤器返回 `401` 时带 `WWW-Authenticate: Bearer realm="kailash"`，并用 `X-Kailash-Auth-Mode: local` 或 `external` 告知账号模式。local 模式显式打开 Basic 通道时，挑战头同时列出两种方式：`Basic realm="kailash", Bearer realm="kailash"`。客户端应按 `X-Kailash-Auth-Mode` 选择登录流程，不要从挑战头推断账号模式。

不能设置请求头的 CDP 客户端可在 `/api/slots/{slotId}/cdp` WebSocket 升级和
`/api/slots/{slotId}/cdp/json/version|list` 发现端点使用 `?token=<bearer>`。其他需要认证的
REST 端点必须使用 `Authorization` 请求头。

### CDP WebSocket 握手

`GET /api/slots/{slotId}/cdp` 按 slot 限制同时在用的 relay 桥数量。
`kailash.cdp-relay.max-connections-per-slot` 缺省 **4**，且必须 ≥1。已建立的桥和
已通过认证/归属校验但尚未建完的连接都占名额；被拒握手不占名额。关闭桥或上游建连失败
都会释放名额，之后可以重连。

| HTTP 状态 | 含义 |
| --- | --- |
| `405` | 握手方法不是 `GET`。 |
| `400` | `Upgrade` 不是单一 `websocket` 值（`h2c, websocket` 这类列表拒绝），`Connection` 不是恰为 `Upgrade` 或 `upgrade`（混合大小写和列表都拒绝），或 `Sec-WebSocket-Key` 不是合法 base64 编码的 16 字节。 |
| `426` | `Sec-WebSocket-Version` 缺失或不是 `13`；响应带 `Sec-WebSocket-Version: 13`。 |
| `429` | 该 slot 已达到 `kailash.cdp-relay.max-connections-per-slot`；先关闭一条现有桥再重连。 |

这些校验都发生在占名额之前。

### CDP HTTP 发现 { #cdp-http-discovery }

chrome 原生的 HTTP 发现路径，由 relay 按 slot 镜像提供（`CdpDiscoveryController`）——认证与
slot 归属检查与 WebSocket 握手同一套，另支持上文提到的 `?token=` 兜底：

| Method | Path | 谁能调 | 说明 |
| --- | --- | --- | --- |
| `GET` | `/api/slots/{slotId}/cdp/json/version` | owner 或 ROOT | 透传上游 chrome 的 `/json/version`；`webSocketDebuggerUrl` 改写为 relay 的浏览器级桥地址（按请求 `Host` 头推导——内网 chrome 地址不外泄）。上游失败 → 502。 |
| `GET` | `/api/slots/{slotId}/cdp/json/list` | owner 或 ROOT | 跑一次瞬态 `Target.getTargets`，按本 slot 的浏览器 context 过滤并渲染出 chrome 兼容的列表；`url` 与 `webSocketDebuggerUrl` 都指向 relay 的页级代理地址。上游失败 → 502。 |

| Method | Path | 谁能调 | 说明 |
| --- | --- | --- | --- |
| `POST` | `/api/auth/login` | anonymous | 验密并返回 Bearer token。token TTL 缺省 12h（`kailash.auth.token-ttl`）。有限流：同一 IP + 用户名下 5 次失败锁定 5 分钟，可选 Basic 通道的失败计入同一窗口。 |
| `POST` | `/api/auth/logout` | authenticated | 吊销本请求所用的 Bearer token（幂等）。请求未带 Bearer token → 400。 |

## MCP { #mcp }

kailash 内嵌一个 MCP（Model Context Protocol）server，走 streamable-HTTP transport，以普通
servlet 注册在 `/api/mcp`（`McpServerConfiguration`）。它把常用 REST 资源操作以 MCP tools
暴露，不覆盖全部 REST 端点；调用无状态、逐请求认证。完整客户端指南见 [MCP Server](guides/mcp-server.zh.md)。

| Method | Path | 谁能调 | 说明 |
| --- | --- | --- | --- |
| `POST` | `/api/mcp` | any user | MCP JSON-RPC over streamable HTTP。用 `POST /api/auth/login` 换来的 Bearer token 认证（auth filter 覆盖该路径；AGENT 白名单账号与其余非数据面 `/api/*` 路径一样被拒），每个 tool 都以调用者身份执行——归属规则照常。要求 `Accept: application/json, text/event-stream`。无状态：不下发也不校验 `Mcp-Session-Id`。 |
| `GET` / `DELETE` | `/api/mcp` | any user | 答 `405`——server 从不主动推送消息，也没有可关闭的会话。 |

## 数据面内部端点（dataplane） { #data-plane-internal-endpoints }

这些端点是标了 `@Hidden` 的内部服务间契约，**不进入公开 OpenAPI 文档，也不进入六语言生成 client**；但它们仍位于 `/api/*` 下，必须认证。共两族：CDP relay 的握手/存活对（独立 relay 与 agent 内嵌 relay 消费），以及数据面 agent 的反向 JSON-RPC WebSocket（`kailash-agent` 进程消费，见下文 agent 通道节——部署侧见 [Compose 栈参考](administration/compose-stack.zh.md#byoc-agentprofile-byoc)）。

### CDP relay

| Method | Path | 谁能调 | 说明 |
| --- | --- | --- | --- |
| `POST` | `/api/internal/dataplane/cdp-relay/authorize` | 已认证即可 | 放行一条 CDP 连接，并返回 slot 连接视图与认证主体。relay 透传最终用户凭证；slot 归属与状态检查照常执行。 |
| `POST` | `/api/internal/dataplane/cdp-relay/alive` | AGENT 或 ROOT | 输入一组 slotId，返回其中仍存在且不处于过渡态的子集。relay 据此在 slot release 后断开桥接。 |

### agent 通道 { #byoc-agent }

agent 进程用自己的专属 AGENT 服务账号（一 agent 一账号——agentId 即 username；一体式内嵌 agent 无账号，走进程内注册）经单条反向 JSON-RPC
WebSocket（`/api/internal/dataplane/agent-ws`，Bearer 握手；仅 AGENT 或 ROOT）连控制面。register
是全量申报清单对账，以该通道的 `agent.register` JSON-RPC request 承载：报文未申报的实例退役，
admin 凭证不出 agent（控制面不存任何实例凭证）。请求携带 `agentVersion`；成功响应携带
`engineVersion` 与 `heartbeatIntervalSeconds`。agent 等到成功响应后才报告已注册并开始心跳与结果
上报。注册被拒时，控制面返回带 `httpStatus`、`messageKey`、`message` 的错误响应，约 5 秒后关闭
连接；agent 进程继续运行、健康端点只返回 `DOWN`，原因记在 WARN 日志。版本检查以
`409 AGENT-1006`（`kailash.agent.version_incompatible`）拒绝比控制面新的 agent；版本较低或相同
时允许，版本不同则双方各打一条 info 日志。agent 存活 = 连接本身——断开即判 DOWN、名下实例翻不健康；`agent.heartbeat`
notify 只承载逐实例健康实测值。引擎经同一通道反向派发 driver 指令，并经 `agent.reconcileSnapshots` invoke
推送快照对账 ref 清单。agent 无 REST 端点——原 register / heartbeat / poll / result / snapshots 五端点的
HTTP 面已随反向 JSON-RPC 改造删除（`kailash-agent` 只消费该 WebSocket）。

## 用户 { #users }

用户管理仅 ROOT；`/me` 端点面向调用者本人。密码哈希永不出 API。

| Method | Path | 谁能调 | 说明 |
| --- | --- | --- | --- |
| `POST` | `/api/users` | ROOT | 建用户（`role` 取 `ROOT`、`USER` 或 `AGENT`，大小写不敏感）。AGENT 用于数据面服务账号。 |
| `GET` | `/api/users` | ROOT | 列全部用户。 |
| `DELETE` | `/api/users/{id}` | ROOT | 删用户。名下仍有活跃 slot → 409（`AUTH-1007`）；名下仍有快照 → 409（`AUTH-1012`）。 |
| `PATCH` | `/api/users/{id}/password` | ROOT | 重置任意用户密码；不验旧密。 |
| `GET` | `/api/users/me` | USER / ROOT | 调用者本人资料（id、username、nickName、role）。AGENT 返回 403。 |
| `PATCH` | `/api/users/me` | any user | 改本人 username 和/或 nickName（至少一个字段；角色不可自改）。 |
| `PATCH` | `/api/users/me/password` | any user | 改本人密码；验旧密。 |

## 租户 { #tenants }

租户配置仅 ROOT。租户把用户与实例归到一起参与放置（`sitePriority`/`providerFallback`/`providerSlotQuota` 怎么驱动放置流水线见[实例池与放置](concepts/instances-placement.zh.md)）；调用方的租户从哪来见[认证与归属](concepts/auth-ownership.zh.md#租户)。策略变更落审计（`TENANT_POLICY_CHANGE`）。

| Method | Path | 谁能调 | 说明 |
| --- | --- | --- | --- |
| `GET` | `/api/tenants` | ROOT | 列全部已注册租户及其策略。 |
| `POST` | `/api/tenants` | ROOT | 注册租户：`tenantId`（必填，≤64 字符）加可选 `sitePriority`（有序站点清单）、`providerFallback`（`ENABLED`/`DISABLED`）、`providerSlotQuota`（PROVIDER 池活跃 slot 上限；`null` = 不限）。撞已注册 id → 409（`KAILASH-4005`）；quota 负数 / `sitePriority` 元素空白或重复 → 400。 |
| `PUT` | `/api/tenants/{tenantId}` | ROOT | 整替一个已注册租户的策略（整对象更新；未注册租户 → 404 `KAILASH-4002`）。校验同 `POST`；变更审计携带旧值快照。 |

## 审计 { #audit }

审计端点仅 ROOT，单 slot 轨迹例外——slot 的 owner 也可读。记录了什么、留存规则见 [Meta 与快照存储](administration/meta-and-snapshot-stores.zh.md)。

| Method | Path | 谁能调 | 说明 |
| --- | --- | --- | --- |
| `GET` | `/api/audit/events` | ROOT | 审计事件分页查询。过滤：`slotId`、`callerApp`、`callerRun`、`category`、`operator`、`eventType`、`outcome`（`SUCCESS`/`FAILURE`）、`triggerSource`、`from`/`to`（ISO-8601，`from > to` 是 400）、`page`、`size`（缺省 50、上限 200）、`sort`（缺省 `occurredAt,desc`）。`category`、`eventType`、`outcome`、`triggerSource` 支持逗号分隔多值，组内 OR、组间 AND。 |
| `GET` | `/api/audit/events/export` | ROOT | 过滤参数同上，不分页：流式 `application/x-ndjson` 导出，一行一事件，`occurredAt` 升序。 |
| `GET` | `/api/audit/stats` | ROOT | 用量统计；`groupBy` 必填（`category`、`callerApp`、`callerRun`、`operator`、`tenantId` 或 `agentId`），`from`/`to` 与 `granularity`（`HOUR`/`DAY`）可选。缺省时间窗口为近 30 天（`[now-30d, now]`），单次命中超过 50,000 行返回 400（`KAILASH-4001`，需收窄 `from`/`to`）。 |
| `DELETE` | `/api/audit/events?before=` | ROOT | 清掉必填 ISO-8601 `before` 时间点之前的全部事件；返回删除条数。purge 操作自身也落审计。 |

**`detail` 字段的截断**：事件的 `detail` 对象在写入时封顶 65,536 字符。超限的 detail 不按字节硬截（那会把 JSON 截成非法半截），而是落为一个合法的摘要对象 `{"_truncated": true, "originalLength": <原长>, "preview": "<原文前 16,384 字符>"}`——始终可解析，且原始长度保留以便诊断。`operator` 封顶 255 字符。`detail.spec.requestedCredentials` 里的凭证被脱敏（`password`/`token` 落为 `"***"`）。

## 其余端点 { #everything-else }

| Method | Path | 谁能调 | 说明 |
| --- | --- | --- | --- |
| `GET` | `/v3/api-docs` | anonymous | 本实例的 OpenAPI 3 文档（JSON），覆盖全部已注册 category——第一方第三方都在，disabled 的也在。 |
| `GET` | `/actuator/health` | anonymous | 存活检查；匿名健康探针仍可访问。 |
| `GET` | `/actuator/metrics` · `/actuator/prometheus` | ROOT | 指标与 Prometheus 抓取端点。采集器须使用 ROOT Bearer token；USER/AGENT token 一律 403。 |

没有交互式 Swagger UI：服务端装的是 springdoc 的 *api* starter——只提供 OpenAPI 文档，不带 UI。改从 spec 生成 client（[REST API](clients/rest-api.zh.md#generating-your-own-client)）。

## 错误码 { #error-codes }

处理错误时先看稳定的 `PREFIX-NNNN` code，每个 code 对应固定 HTTP 状态。
`409 SLOT-1017` 表示操作尚未完成，稍后重试；带幂等键的 acquire 返回 `410 SLOT-1016`
时，要等过期 slot 被回收、键释放后再试。其他 4xx 先检查请求和前置条件，不要原样反复重发。

**slot（`SLOT-…`）**

| Code | HTTP | 含义 |
| --- | --- | --- |
| `SLOT-1001` | 404 | slot 不存在；访问已存在但属于其他用户的 slot 返回 `403 AUTH-1004`。审计仍留有 sweeper 的 RELEASE 行时，message 带回收事实——仅当回收时 slot 已过 expiresAt 才带 TTL 到期归因（锚定审计）。 |
| `SLOT-1002` | 409 | slot 状态不满足操作前置。**不会**自愈（如对已 `PROVISIONED` 的 slot 再 provision、disable 仍有活跃 slot 的 category）。 |
| `SLOT-1003` | 400 | 未知 category——spec 的 `category` 在 classpath 上没有 spec 报到（拼错，或插件的 sdk jar 没挂载）。 |
| `SLOT-1004` | 500 | provision 失败（driver 建资源时异常）。 |
| `SLOT-1005` | 500 | deprovision 失败（driver 清资源时异常）。 |
| `SLOT-1006` | 500 | snapshot 失败。 |
| `SLOT-1007` | 500 | restore 失败。 |
| `SLOT-1008` | 400 | category 被禁用——先 enable。 |
| `SLOT-1009` | 404 | category 不存在（enable/disable 打在未知 category 上）。 |
| `SLOT-1010` | 503 | 该 category（及请求的 version）没有健康的已注册实例——一个实例都没申报时也是它（一切 category 都落在已注册实例上）。 |
| `SLOT-1011` | 400 | agent 注册时，实例申报的版本不被该 category 支持。acquire 侧的版本校验使用 `SLOT-1025`。 |
| `SLOT-1012` | 400 | 快照来源实例当前不健康（acquire-with-snapshot 如实上报，不换台）。 |
| `SLOT-1013` | 409 | 实例仍有租约（没有池资源引用的 slot，或非 `READY` 的 PostgreSQL 池资源），或仍有任何 PostgreSQL 池资源（含 `READY`）——agent 的全量替换 register 拒绝将其退役。 |
| `SLOT-1014` | 404 | 实例不存在（acquire-with-snapshot 钉住的来源实例已不在注册表）。 |
| `SLOT-1015` | 503 | 有健康实例但候选全部满容。 |
| `SLOT-1016` | 410 | slot TTL 已过。两个出现面：Chrome CDP relay 握手路径，以及带 `idempotencyKey` 的 acquire 命中已过期的键绑定 slot（回收待执行——等 sweeper 释放键后重试，重试会新建 slot）。sweeper 很快会回收它。幂等面上的响应 `message` 是逐字诊断文案（slotId 与键），**不是 i18n 摘要**——按 `messageKey` + `message` 组合消费。 |
| `SLOT-1017` | 409 | slot 处于过渡态（`ALLOCATING`/`PROVISIONING`/`RELEASING`/`SNAPSHOTTING`/`RESTORING`）——另一操作的 IO 在途。稍后重试；自愈。共享凭证组正在创建或回收时也返回同一错误码：acquire 可稍后重试；组处于 `RELEASING` 时 `confirm` 会被拒绝，重试同一个 `confirm` 不会成功。带 `idempotencyKey` 的 acquire 命中处于过渡态的键绑定 slot（同键绑定 slot 上的操作正在执行）时也答它——同样是稍后重试语义：键不变、原样重发。幂等面上的响应 `message` 是逐字诊断文案（slotId、键与当前状态），**不是 i18n 摘要**——按 `messageKey` + `message` 组合消费。 |
| `SLOT-1018` | 404 | 快照不存在（或不属于你）。 |
| `SLOT-1019` | 400 | 快照配额超限（per-owner 数量/字节或全局字节）。删旧快照；没有任何自动淘汰。 |
| `SLOT-1020` | 501 | 该资源类别不支持快照模板分发（acquire 携带 `snapshotId`）——Chrome 与 Hatchet 在设计上声明不支持；其余类别均已支持。 |
| `SLOT-1021` | 409 | 按快照所属 agent 过滤后无候选。带来源实例名的快照还必须使用原实例，不能切换为同 agent 的其他实例。 |
| `SLOT-1022` | 409 | 放置冲突——放置流水线拒绝（租户站点耗尽且 PROVIDER 兜底禁用 / 凭证组绑定实例不可用 / PROVIDER 配额耗尽 / PROVIDER 快照 × 兜底禁用）。响应体 `message` 是逐字诊断文案（实例名、租户、配额数字），**不是 i18n 摘要**：客户端按 `messageKey` + `message` 组合消费——`messageKey` 稳定可做本地化复刻，`message` 给出具体原因。 |
| `SLOT-1023` | 501 | 该资源类别不支持日志探测（如当前 chrome 插件；driver 返回不支持，转译方式与 SLOT-1020 相同）。 |
| `SLOT-1025` | 400 | spec 字段校验失败——标识符、timeout/版本范围、凭证形态或快照/模板匹配没过校验，或非法的 `idempotencyKey`（MCP/直调入口 service 层复校；REST 入口已由 bean validation 注解先行拦截）；带 `idempotencyKey` 的 acquire 命中一个以*不同* `spec` 获取、或以与键绑定*不同*的 `snapshotId` 获取的键绑定 slot 时也答它（原样重发原请求、换新键、或先 release 绑定的 slot）。响应体 `message` 是逐字诊断文案，**不是 i18n 摘要**——按 `messageKey` + `message` 组合消费。 |
| `SLOT-1026` | 409 | 实例名归属冲突——`(category, name)` 已被其他 agent 注册，另一 agent 的 register 申报同名实例时拒绝接管（重注册自己的实例是正常 upsert，不答此码）。整批注册被拒并回滚；控制面返回结构化错误响应，约 5 秒后关闭抢名 agent（发起注册一方）的 WS 连接——归属 agent 的连接不受影响。请求方停止注册、进程继续运行，健康端点只返回 `DOWN`，修正后重启。响应体 `message` 是逐字诊断文案（实例名与双方 agentId）——按 `messageKey` + `message` 组合消费。合法接管 = 先从归属 agent 的申报清单摘除该实例（其下次 register 在无活跃 slot 时退役该行）或由运维清 DB 行，再重注册。每次被拒尝试同时落一条 outcome 为 `FAILURE` 的 `INSTANCE_REGISTER` 审计行（detail：`category`/`name`/`existingAgentId`/`requestedAgentId`）。 |

**认证（`AUTH-…`）**

| Code | HTTP | 含义 |
| --- | --- | --- |
| `AUTH-1001` | 401 | 请求上没有可识别的凭证。 |
| `AUTH-1002` | 401 | 凭证错误（用户不存在与密码错误同话术——防枚举）。 |
| `AUTH-1003` | 401 | token 已过期或已吊销。 |
| `AUTH-1004` | 403 | 已认证但无权限：别人的 slot，或 ROOT 专属端点。（别人的快照回的是 404——防枚举。） |
| `AUTH-1005` | 404 | 用户不存在。 |
| `AUTH-1006` | 409 | 用户名已存在。 |
| `AUTH-1007` | 409 | 用户名下仍有活跃 slot——删除被拒。 |
| `AUTH-1012` | 409 | 用户名下仍有快照——删除被拒（孤儿快照会绕过配额检查）。 |
| `AUTH-1009` | 400 | 旧密码不匹配（本人改密）。 |
| `AUTH-1010` | 409 | nickName 已被占用（全库唯一）。 |

（`AUTH-1008` 刻意留空未用。）

**通用（`KAILASH-…`）**

| Code | HTTP | 含义 |
| --- | --- | --- |
| `KAILASH-4001` | 400 | 参数非法——枚举值、page/size 边界或时间窗校验未过。 |
| `KAILASH-4002` | 404 | 租户不存在（租户注册表查无——如 `PUT /api/tenants/{tenantId}` 打在未注册 id 上）。 |
| `KAILASH-4003` | 503 | 服务不可用。 |
| `KAILASH-4004` | 500 | 内部错误。 |
| `KAILASH-4005` | 409 | 租户 id 已注册（`POST /api/tenants` 撞已存在 id）。 |
| `KAILASH-4006` | 422 | 请求语法合法但语义上被拒；也用于引擎侧收口远端 422 响应。 |
| `KAILASH-4007` | 429 | 请求被限流；也用于引擎侧收口远端 429 响应。 |
| `KAILASH-4008` | 502 | 上游或上游 agent 失败；也用于引擎侧收口远端 502 响应。 |
| `KAILASH-4009` | 504 | 上游或上游 agent 超时；也用于引擎侧收口远端 504 响应。 |

**系统（`SYS-…`）**——framework 层码，在 HTTP API 上以畸形/不可读请求体与 500 兜底的形态出现：

| Code | HTTP | 含义 |
| --- | --- | --- |
| `SYS-3001` | 500 | 内部错误兜底（服务端未预期失败；细节只进服务端日志）。 |
| `SYS-3007` | 400 / 413 / 411 | 请求体不可读或被拒：JSON 语法坏、类型不匹配，或**未知字段**（拼写错的键，或放错层级的字段——比如把 `idempotencyKey` 放进 `spec` 而不是 acquire 请求的顶层）。响应 message 点名违规字段——形如 `unknown field "idempotencyKey" for category "mysql" (valid fields: ...)`，不泄漏 Jackson 内部细节（无类名、位置、输入值）。也由请求体大小过滤器在进入处理逻辑之前返回：声明的 Content-Length 超过单请求上限（69 MiB）时为 413，请求体以 chunked 发送时为 411——见上方约定。 |

**数据面 agent（`AGENT-…`）**——`AGENT-1001` 至 `AGENT-1005` 是反向 JSON-RPC 派发给 slot 的
归属 agent 失败时返回给 slot 调用方的错误码（分离式部署）。`AGENT-1006` 是版本不兼容的
`agent.register` 拒绝对应的业务错误码表项：其错误响应的 `error.data` 中包含
`httpStatus=409`、`messageKey=kailash.agent.version_incompatible`；`AGENT-1006` 本身不是
`error.data` 里的字段：

| 错误码 | HTTP | 含义 |
| --- | --- | --- |
| `AGENT-1001` | 503 | 指令未在等待时限内完成——控制面已按超时收口。 |
| `AGENT-1002` | 409 | 保留号，当前不返回——原承载它的 HTTP 结果上报端点已随反向 JSON-RPC 改造删除（新通道的重复上报是幂等，不再是冲突）。 |
| `AGENT-1003` | 503 | agent 不在线（WS 未连接）——fail-fast：不缓冲、不等待。 |
| `AGENT-1004` | 422 | 控制面发给 agent 的消息超过单条 8 MiB（UTF-8）上限。请求在写入 WebSocket 前已被拒绝，agent 连接保持在线，其他请求不受影响。`args` 为 `[bytes, limit, target]`，`target` 是操作类型名（`ACQUIRE`、`PROVISION` 等）；acquire 的 `bytes` 通常是最坏外壳估计（刻意偏高的上界），但若 seed 自身已超限，早退拒绝报的是 seed 单体序列化的精确大小（完整报文的下界）；provision 是真实编码大小。请减小种子或规格内容后重试。 |
| `AGENT-1005` | 502 | agent 生成的响应超过单条 8 MiB（UTF-8）上限。指令已经发出并可能已执行，只有响应被替换成紧凑错误。`args` 为 `[bytes, limit, target]`，`target` 是操作类型名；重试前请先核对 slot 或资源状态。agent 连接保持在线。 |
| `AGENT-1006` | 409 | agent 版本比控制面新，`agent.register` 被拒。先升级控制面（或换回匹配版本的 agent），然后重启 agent。 |

## OpenAPI spec { #the-openapi-spec }

唯一来源，细节都在 [REST API](clients/rest-api.zh.md#getting-the-openapi-spec)：

- **从在跑实例拿**——`GET /v3/api-docs`；不需要凭证。它如实反映你实例上注册了什么，第三方插件也在：

  ```bash
  curl -sS http://<your-host>:48080/v3/api-docs -o kailash-api.json
  ```

如果本页与你的实例有出入，以实例的 `/v3/api-docs` 为准并提 issue。
