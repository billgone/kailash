# Redis 隔离三档

选 Redis 类型时，先看两个问题：客户端是否可信，Lua 脚本需要多自由。
`redis` 直接连接实例，`redis-pinned` 通过 proxy 固定数据库，`redis-ns` 通过 proxy 添加
key 前缀。三者并存，现有客户端不必迁移；如果要换类型，下面也列出了连接代码需要改的地方。
具体参数见 [Redis](../categories/redis.zh.md)、[Redis（Pinned）](../categories/redis-pinned.zh.md)
和 [Redis（前缀隔离）](../categories/redis-ns.zh.md)。

## 同一个问题的三个答案

- **`redis`——客户端选择 db。** 每个 slot 分配一个 db index 和独立 ACL 用户。ACL 限制命令权限，但用户仍可通过 `SELECT <其他db>` 切换数据库。因此此类型要求可信客户端只使用分配的 db，不提供服务端强制的 db 访问隔离。
- **`redis-pinned`——proxy 固定 db。** proxy 将 slot 的所有连接路由到分配的后端 db，key 名保持不变，只改写 channel。proxy 本地处理 `SELECT`，不转发给后端；后端 ACL 也拒绝该命令。
- **`redis-ns`——proxy 添加前缀。** proxy 将 key 和 channel 加上 `1|<slotId>|` 前缀后访问后端，并转换命令、回复和事务内的相应名称。后端 ACL 限制对其他 slot 数据的访问，但 Lua 脚本仍可枚举其他 slot 的 key 名，见下文。

三种类型都使用独立的 slot ACL 用户、服务端生成的密码以及 username + password AUTH；acquire 时清理分配的资源，release 时删除资源和凭证。安全条件不同：普通 `redis` 适用于可信客户端，`redis-pinned` 与 `redis-ns` 使用 proxy 和后端 ACL 限制访问，后者仍有脚本可见 key 名的限制。这些机制不用于防范实例宿主机运维或 kailash 管理员，也不能代替后端网络访问控制。三者均不限制每个 slot 的 CPU、内存、连接数或 QPS。

## 横向对照

| | `redis` | `redis-pinned` | `redis-ns` |
| --- | --- | --- | --- |
| 你连的是 | Redis 实例 | proxy 数据面端口 | proxy 数据面端口 |
| key 隔离 | db index——由客户端选择正确的 db | db 钉在路由里；`SELECT` 本地应答、后端拒 | 物理前缀 `1|<slotId>|`，双向改写 |
| 线路上的 key 名 | 你的 | 你的（不改写） | 带前缀（对你隐藏） |
| channel 隔离 | 自己拼响应里给的 `channelPrefix` | proxy 改写 channel | proxy 改写 channel |
| 响应里的 `channelPrefix` | `kg_<8hex>` | `null` | `null` |
| `resourceName` | db index，如 `"3"` | db index，如 `"3"` | slotId |
| client URL 里的 db | 必填（`/3`） | 无效 | 无效 |
| `EVAL` / `EVALSHA` | 可用 | **只跑已登记的 Lua 规则**——Redisson 脚本族预置；其余全拒 | 可用——脚本可枚举他人 slot 的 key *名*和数量，永远读不到 value |
| `PUBSUB` 管理查询 | 可用 | 禁（直接与 Lua 内一致） | 禁（直接与 Lua 内一致） |
| `MULTI` / `EXEC` | 可用 | 可用 | 可用 |
| 单实例容量 | 16（db index 0–15） | 16（db index 0–15） | 运维申报（无 db index 上限） |
| BYOC（agent 注册实例） | 支持 | 不提供 | 不提供 |

## 怎么选档

- **留在 `redis`**：消费方是可信代码、做的是正常测试工作、单实例 16 个够用。它是唯一路径上没有 proxy、脚本零限制的档；也是唯一隔离不靠服务端强制的档。
- **换 `redis-pinned`**：凭证会交给不可信代码、数据保密要服务端强制，*且*你的 Lua 用法是 Redisson 形态（锁一族）或根本不用脚本。「EVAL 只跑已登记规则」是「key 永不改写」的代价：proxy 分不清脚本里的 `KEYS[2]` 是 key 还是 channel，所以拒绝猜。
- **选择 `redis-ns`**：需要服务端限制访问，同时需要任意 Lua 脚本或单实例超过 16 个 slot，且能够接受其他 slot 的脚本看到 key *名*（不能读取 value）。这一限制来自 Redis ACL 不过滤脚本返回值。
- 两个代价都不能接受时，跑独立实例——「用部署做隔离」永远是第四个选项。

## 迁移要动什么

从 `redis` 换到两个 proxy 类型时，主要改连接和命令用法，不必重写 acquire/release 流程：

1. **改 acquire spec 里的 `category`。** 字段形态相同：`seed.entries` 的 `key`/`value`/`ttlSeconds` 列表（ns 期望逻辑 key——不带前缀）。
2. **客户端指向响应里的 `urls`**——目标是 proxy（`redis://<host>:<proxy-port>`，两个 proxy 档的 URL 都不带 `/db` 段）。删掉所有 `SELECT` 逻辑：两个 proxy 档都本地应答 `SELECT`（`+OK`）、到不了后端（Pinned 类型固定路由到一个 db；Namespace 类型的数据都在 db0，该类型脚本中的 `SELECT` 也被后端 ACL 拒绝）。
3. **删掉 channel 前缀拼装。** `redis` 上你要把 `connection.channelPrefix` 拼进 channel 名；两个 proxy 档的 connection 都不带 channel 前缀，直接用裸 channel 名——proxy 负责 namespace。
4. **迁 `redis-pinned` 前把每个 Lua 脚本过一遍**：预置 Redisson 脚本族之外的任何脚本都报 `ERR lua script is not registered`，直到运维登记了匹配规则。`redis-ns` 上脚本能跑，但要按 key 名边界审计一遍。
5. **照常 release。** 每一档的 release 都一样——proxy 路由与后端数据随 slot 一起拆掉。
6. **快照不跨档。** 一档上拍的快照恢复进该档的 slot（同 category 回滚与分发）；要把数据集搬到另一档，重新加载数据。

ownership、TTL、sweeper、probe 端点一概不变——那些与 category 无关（见 [slot 与生命周期](slots-lifecycle.zh.md)）。
