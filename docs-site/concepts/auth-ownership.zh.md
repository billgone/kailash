# 认证与归属

接入共享 Kailash，先拿到自己的账号，再确认它能访问哪些资源。普通测试用户、管理
员和数据面 agent 的权限不同；同一团队也不意味着可以操作彼此的 slot。
下面说明本地账号，以及资源归属怎么检查。

## 本地认证

**`local`（默认）**——kailash 自管账号。有一个内建的 `root` 用户（密码来自环境变量 `KAILASH_ROOT_PASSWORD`；缺了它 kailash 拒绝启动），ROOT 再经 API 给人建 USER 账号、给数据面进程建 AGENT 账号。每个 `/api/*` 请求都要认证；登录端点本身、`/actuator/health` 与 `/v3/api-docs` 匿名访问；`/actuator/metrics` 与 `/actuator/prometheus` 仅 ROOT 可调。认证按以下顺序进行：

1. 调 `POST /api/auth/login`，传入账号的用户名和密码，响应里返回 Bearer token。
2. 每个受保护请求都带 `Authorization: Bearer <token>`。token 有效期为
   `kailash.auth.token-ttl`（默认 **12 小时**）。到期后重新登录，使用新 token；
   收到 `401` 不会自动重新登录，也不会重放原请求。
3. 调 `POST /api/auth/logout`，带同一个 Bearer 头，可提前吊销 token。落库的只有
   token 的 SHA-256，过期 token 由周期清扫物理删除。

**HTTP Basic 缺省关闭。** 只有刻意验证 Basic 通道本身时才设置
`KAILASH_AUTH_BASIC_ENABLED=true`；正常 API 客户端必须使用上面的 Bearer 流程。

服务端会在内存里缓存 token 对应的身份；`POST /api/auth/logout`、改密、删用户、
改资料之后立即失效。需要时可以用 `kailash.auth.bearer-cache.enabled=false`
把缓存关掉。

关于这个缓存有两点边界。它是进程内的：kailash 目前只支持单实例部署，跨实例失效（A 实例上 logout、B 实例上的同枚 token 也作废）没有实现——这也是多实例部署暂不支持的原因之一。缓存也不监听数据库：绕过应用直接改 meta 库里的 token（手工 SQL、数据修复脚本），运行中的引擎会继续使用缓存里的身份，直到条目过期——最长到 token 有效期（默认 12h）结束；重启引擎才会丢弃。经 API 的 logout、改密、删号、改资料在事务提交后立即失效缓存条目。需要频繁直改库时可以关掉缓存：环境变量 `KAILASH_AUTH_BEARER_CACHE_ENABLED=false`；容器部署要让新变量生效必须重建服务（`docker compose restart` 不会重建容器、新变量进不去）。

登录端点和可选的 Basic 通道都防枚举：密码错和用户不存在返回同一个
`401 AUTH-1002`，耗时也拉平；token 过期、被吊销、查无此 token 一律返回同一个
`401 AUTH-1003`。

local 模式还允许无法设置 WebSocket 请求头的 CDP（Chrome DevTools Protocol）客户端使用 `?token=<bearer>` 查询参数，但**仅限 CDP 路径**：WebSocket 升级 `/api/slots/{slotId}/cdp` 与 `/cdp/json/version|list` 发现端点。其他需要认证的 REST 端点必须使用 `Authorization` 请求头，缺失时返回 401；不要将 token 放入这些端点的 URL。

## 可观测性端点

`/actuator/health` 与 `/v3/api-docs` 继续匿名访问，存活探针和 OpenAPI client 生成都不需要凭证。
`/actuator/metrics` 与 `/actuator/prometheus` 仅 ROOT 可调：不带凭证返回 401；已认证的 USER 或 AGENT 返回 403。
Prometheus 采集器必须在 `Authorization: Bearer ...` 头里带 ROOT Bearer token，不能使用普通 USER 或 AGENT token。

## 浏览器安全响应头

所有响应都带 `Referrer-Policy: no-referrer`、
`Permissions-Policy: camera=(), microphone=(), geolocation=()` 和
`Strict-Transport-Security: max-age=31536000`。HSTS 只在客户端通过 HTTPS 访问
kailash 时生效；部署方必须在服务前面终止 TLS，并继续在那里强制使用 HTTPS。

内容安全策略（CSP）包含 `object-src 'none'; base-uri 'self'; frame-ancestors 'none'`。
SPA 只加载外部脚本，不要求 `unsafe-eval`；品牌 SVG 作为图片加载，不把原文插入文档 HTML。

管理界面的 Bearer token 仍存在 `localStorage`，所以这些响应头和文本渲染措施**没有根治 XSS**。
只要管理页来源下有任何脚本执行，就能读出该 token。前端回归测试覆盖恶意 slot 名、错误消息和
URL 值，依赖审计发现已知漏洞也会失败；Maven test 阶段和日常 UT 的 web 任务都会在 lint、
单测前执行完整依赖审计与生产依赖审计，审计失败即构建失败。这两项控制都不能让 `localStorage` 抵抗任意脚本执行。

`/api/*` 与 `/actuator/*` 的响应还带 `Cache-Control: no-store`。静态 SPA
资源不带这个头，正常缓存行为不受影响。

## ROOT、USER 与 AGENT { #root-user-and-agent }

给独立 CDP relay 或 `kailash-agent` 配账号时，选择 AGENT，而不是普通 USER。
每个 agent 进程单独一个账号：实例归属、指令领取和心跳都按 username 区分，共用账号
会混淆进程身份。agent 可以运行在引擎同机、局域网或你自己的机器上（BYOC，
bring-your-own-compute）；内嵌 agent 则直接在引擎 JVM 中运行。

| API 面 | USER | AGENT | ROOT |
| --- | --- | --- | --- |
| slot 日常：acquire、provision、release、snapshot、restore——仅限**自己的** slot/快照 | 可 | — | 可 |
| category 发现与实例只读列表 | 可 | 可 | 可 |
| 其他只读视图：（自己的）slot 列表、`/api/users/me` | 可 | — | 可 |
| dataplane `authorize` | 可，仍查 slot 归属 | 可，执行相同检查 | 可 |
| dataplane `alive` | — | 可 | 可 |
| agent WS 通道（`agent-ws` 握手 / notify / 反向 RPC） | — | 可 | 可 |
| 登录、登出与 token 自管理 | 可 | 可 | 可 |
| Actuator `/actuator/metrics` 与 `/actuator/prometheus` | — | — | 可 |
| 用户管理：建 / 列 / 删用户、重置密码 | — | — | 可 |
| category 启停（`POST /api/categories/{cat}/enable\|disable`） | — | — | 可 |

`local` 模式下，full 参考栈的 `kailash-init-accounts` 经 `POST /api/users` 以 `role=AGENT` 自动建号——一个给独立 CDP relay、一个给栈内数据面 agent。各用自己账号的用户名和密码调 `POST /api/auth/login`，之后发送换来的 Bearer token。请求收到 401 时直接返回调用方，客户端不会自动重新登录，也不会重放原请求。AGENT 走一份默认拒绝的白名单，其余 `/api/*` 路径一律 403；它不能 acquire slot、管理用户或管理实例。

## 租户 { #租户 }

每个用户账号都归属一个**租户**——放置用它在候选实例里画边界（USER 的 slot 只落本租户实例）。租户是分配边界、不是权限放大：同一租户内的 slot 归属仍按用户隔离。ROOT 账号是平台级（无租户）、全见。

用户租户 id 来自账号行上的 `tenantId`，由 ROOT 建号时指定；建号不带租户的落内建
`default` 租户。请求体里**永远**自报不了这个值。AGENT 账号使用服务账号上的租户，
建号时定死。BYOC agent 的注册报文不能自报租户或池归属——两者都是账号属性。

## clientId 放置偏好 { #clientid-placement-hint }

acquire 请求里可选的 `clientId`（≤128 个可打印 ASCII 字符）是**放置偏好**，亲和键为 (租户， clientId, category)：同一个 id 反复 acquire 会尽量回同一实例（多个 runner 共用一个服务账号时给每个 runner 配不同 `clientId` 就靠它）。它**不是安全边界**：不参与任何权限判定，伪造别人的 `clientId` 至多在**同租户内**抢占其亲和偏好。亲和记录是尽力而为——24h 不用即过期，目标实例不可用时会被改写。

## 归属隔离

每个 slot 记录 owner（acquire 用户的 id），每个快照记录取材时 slot 的 owner。动别人的 slot——读和写都一样——返回 `403 AUTH-1004`；slot 不存在时先返回 `404`，还没走到归属检查。快照的规则不同：别人的快照和不存在的快照都返回同一个 `404`，因此不会泄露快照是否存在。ROOT 可访问所有用户的资源；没有 owner 的记录仅 ROOT 可访问。

系统内部操作使用相同的权限规则：超时 sweeper 以系统身份回收过期 slot，该身份按 ROOT 处理——见 [slot 与生命周期](slots-lifecycle.zh.md)。

## ID 不可猜测

`slotId` 和 `snapshotId` 都是服务端生成的 nanoID——`slot-` / `snap-` 前缀加 21 个 URL-safe 字符，约 126 bit 熵，与 UUID v4 相当但更短。客户端永远不能自选 id，猜别人的 id 也不现实。已存在的他人 slot 在归属检查时返回 `403`；快照读取则把别人的 id 与不存在的 id 一律藏在同一个 `404` 后面。

## 接下来

按 owner 计的配额规则见[快照](snapshots.zh.md)；让你自己的多个 slot 共享一套登录的凭证组见 [spec 与凭证](specs-credentials.zh.md)。
