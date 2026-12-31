# slot 与生命周期

申请成功后为什么是 `ALLOCATED`，什么时候能加载数据，遇到 409 又该不该重试？
这些都由 slot 的状态决定。下面先看八个状态，再看过期回收和重试规则。
想边调用边理解，可以配合[第一个 slot](../getting-started/first-slot.zh.md)一起试。

## 八个状态

slot 在引擎的 meta 数据库中有一条记录，`status` 列保存状态。三个状态是**稳态**（没有生命周期操作正在执行），五个是**过渡态**（生命周期操作正在执行）：

| 状态 | 类别 | 含义 |
| --- | --- | --- |
| `ALLOCATED` | 稳态 | 资源已创建（如 schema），尚未加载 seed（初始化数据）。 |
| `PROVISIONED` | 稳态 | seed 加载完成，slot 可用。 |
| `FAILED` | 稳态 | seed 加载失败；终态——用 `release` 清理。 |
| `ALLOCATING` | 过渡态 | acquire 已受理，driver 正在创建资源。 |
| `PROVISIONING` | 过渡态 | provision 已受理，driver 正在加载 seed。 |
| `RELEASING` | 过渡态 | release 已受理，driver 正在拆底层资源。 |
| `SNAPSHOTTING` | 过渡态 | 正在抓快照；slot 的数据面不受影响。 |
| `RESTORING` | 过渡态 | 正在往 slot 里恢复快照；slot 暂时不可用。 |

状态流转：

- **acquire** → `ALLOCATING` → `ALLOCATED`（没给 seed）或 `PROVISIONED`（请求带 seed，写回后独立 provision 成功）
- **provision** → `ALLOCATED` → `PROVISIONING` → `PROVISIONED`，driver 出错则 `FAILED`
- **release** → 任意稳态 → `RELEASING` → 行被物理删除，底层资源一起拆掉（schema、index、bucket、vhost……）——没有"只删行"这条路径
- **snapshot / restore** 是状态中性旁路：引擎记下前态，翻成 `SNAPSHOTTING` / `RESTORING`，做完回到前态——`ALLOCATED` 的 slot 不会因为一次失败的 restore 被"提升"成别的状态。

恢复出来的东西归目标 slot 自己：PostgreSQL 的恢复（回滚与模板分发都是）与 MySQL 的模板分发由目标 slot 自己的账号执行，恢复出的对象（表、索引、函数、视图、存储过程、触发器、事件）全部属于该账号；MySQL 的同 slot 回滚数据重灌走 admin 通道（表名全限定，不留会话状态），Elasticsearch 按快照保存的映射与设置重建索引。细节与仍然存在的边界见[快照](snapshots.zh.md)。

## TTL：每个 slot 都有过期时间 { #ttl-every-slot-has-a-deadline }

acquire spec 里的 `timeoutSeconds` 是**必填**——没有"永不过期"这回事：

- 不传 → `400 wxcount.validation.failed`（请求在到引擎之前就被 bean validation 拦下）。
- 传 0、负数、或超过上限的值 → `400 SLOT-1025 kailash.slot.spec_field_invalid`。上限是服务端 `kailash.slot.max-timeout`（默认 **1h**）。

`expiresAt` 是 acquire 受理时刻加上 TTL，每个 slot 响应里都有。按测试实际需要设置
`timeoutSeconds`，结束后照常 release；到期回收处理的是来不及主动释放的资源。

## sweeper

后台 sweeper 每隔 `kailash.slot.scan-interval`（默认 **60s**）跑一轮，做两件事：

1. **到期回收**——所有 `expiresAt` 已过的 slot 被自动 release，语义与手动 release 完全一致：底层资源（schema、index、bucket……）被拆掉，审计事件以触发源 `SWEEPER` 落行。（到期时恰好处于过渡态的 slot 本轮跳过，交给第二段对账收敛。）
2. **过渡态对账**——一行卡在过渡态超过 `kailash.slot.transition-reconcile`（默认 **10min**）说明引擎在 driver IO 中途崩了。sweeper 按状态收敛它：`ALLOCATING`/`RELEASING` 行拆掉资源后删行，`PROVISIONING` 置 `FAILED`，`SNAPSHOTTING`/`RESTORING` 回到记下的前态。

slot 元数据存在 meta 数据库里而不是内存里——kailash 重启什么都不丢，sweeper 照常继续巡。

## 为什么有时会拿到 409 SLOT_TRANSITIONAL { #why-you-sometimes-get-409-slot_transitional }

对处于过渡态的 slot 做任何非只读操作，都会收到 `409 SLOT_TRANSITIONAL`（SLOT-1017）。语义是**稍后重试**：正在执行的操作完成后，slot 会回到稳态。它刻意与 `SLOT_STATE_CONFLICT`（SLOT-1002）分开编码——后者是当前状态本来就不允许该操作（比如对已 `PROVISIONED` 的 slot 再 provision），等多久都**不会**自愈。acquire 调用方可以用 `idempotencyKey` 让这类重试免于重复建 slot——见[幂等 acquire](#idempotent-acquire)。传 `whenFull: "WAIT"` 的 acquire 还会在等待死线内重试 `SLOT_TRANSITIONAL`，包括共享凭证组正在创建或回收的情况；其它 409 不重试。死线到达仍返回 `503 NO_CAPACITY`，`cause` 保留最后一次可重试错误（`NO_CAPACITY` 或 `SLOT_TRANSITIONAL`）。

## 幂等 acquire：用 `idempotencyKey` 安全重试 { #idempotent-acquire }

acquire 超时最麻烦的地方是：你不知道服务端没建成功，还是只丢了响应。直接再申请，
可能多出一个没人释放的 slot。第一次请求就带上 `idempotencyKey`，重试时保留它，
服务端才能把这次重试识别为同一次获取：

- 键是 **1–128 个 ASCII 可打印字符**的字符串（空串、超长、含控制字符或非 ASCII 字符 → `400`）。服务端不解释键内容——只保证「你的账号 + 该 category + 该键」这个三元组在带键 slot 存活期间唯一。
- 键放在 acquire 请求的**顶层**（`spec` 的同级），**不要放进 `spec` 里**——`spec` 里的多余字段现在以 `400` 拒绝（不再静默忽略），放错位置的键不会再「看起来被接受了、实际什么都没做」。
- **同键 + 完全相同的 `spec` 重发，返回既有 slot**，不会建第二个。响应与首次 acquire 完全同形；TTL **不续期**——维持首次受理时刻定型。
- 键只在 slot 行存活期间被绑定：release、sweeper 的回收、崩溃 acquire 的清理都会释放键供复用。键没有独立 TTL，也没有清理任务。

### 一次获取一个键 { #one-key-per-acquisition }

一个键标识**对某一类资源的一次逻辑获取**。同一次运行里，同 category 的每个 slot 各要一个键：一次 run 同时要主 PG 和 IAM PG 是两次获取，用键 `20261128-host-pid:pg-main` 与 `20261128-host-pid:pg-iam`——`callerRun + ":" + 资源角色` 是个好拼法。不同 category 的键天然独立，同一键可跨 category 复用。

### 命中键时服务端答什么 { #what-the-server-answers-on-a-key-hit }

重发会命中你的键绑定的 slot；该行的状态决定应答，按此顺序判定：

| 键绑定 slot 的状态 | 应答 | 处置 |
| --- | --- | --- |
| 已过 `expiresAt`（任何状态，含释放中途） | `410 SLOT-1016`——已过期、待回收 | 等 sweeper 释放键（通常 1–2 分钟；回收积压时更久）再重试——重试会新建 slot。 |
| 过渡态（`ALLOCATING`/`PROVISIONING`/`RELEASING`/`SNAPSHOTTING`/`RESTORING`） | `409 SLOT-1017`——同键绑定 slot 上的操作正在执行 | 退避后**原样重发、键不变**——不要换键。 |
| 稳态且 `spec` 一致、且 `snapshotId` 与键的快照绑定一致 | 返回既有 slot | 直接用——命中返回不构成后续使用的保活：若并发 release 恰在返回后删了该 slot，重新带同键 acquire 即可（会拿到新 slot）。 |
| 稳态但 `spec` 不一致，或 `snapshotId` 与键的快照绑定不一致（含裸 acquire 换带快照重试、带快照换裸重试） | `400 SLOT-1025`——该键绑定的是另一笔获取请求 | 原样重发原请求、换新键、或先 release 绑定的 slot。 |
| `FAILED` | 原样返回，带 `status: FAILED` | 唯一出路是 `release(slotId)`；之后带同键重试。 |

`FAILED` 是稳态：单独列一行是因为它的处置特殊，但上表的判定顺序对它同样适用（`spec` 一致的重发原样返回它，不一致的重发拿 `400`）。

等待类分支能有多长：裸 acquire 的 driver IO **≤ 60s** 内完成；带 `snapshotId` 的 acquire **≤ 30min**（快照恢复是最慢的指令）；引擎在 acquire 中途崩溃时，sweeper 的过渡态对账 **≤ 12min** 内收敛该行。

### 重试必须逐字重发 { #retries-must-be-verbatim }

重试必须原样重发请求——`spec` 里含 `timeoutSeconds` 与 seed，**任何**改动（加长 TTL、换 seed）都是一次新获取，要换新键或先 release 绑定的 slot。键同时绑定 `snapshotId`：首次带快照的 acquire 会把该快照 ID 盖在 slot 上，同键重试换了 `snapshotId`——包括裸 acquire 换带快照、带快照换裸 acquire——就是 `400 SLOT-1025`（响应消息带两个快照 ID 与 slotId）。`whenFull`/`clientId` 是受理策略与放置选择，不在键的绑定范围内。

### 升级顺序有讲究 { #upgrade-order-matters }

升级时先更新服务端，再更新调用方。旧服务端会忽略不认识的 `idempotencyKey`；
即使新 client 已经发送这个字段，旧服务端仍可能在重试时创建第二个 slot。

## driver I/O 与元数据库事务 { #为什么-driver-慢不会卡住-api }

每个写操作先在短事务中记录过渡态，事务结束后执行 driver I/O，最后再用短事务记录结果。
driver I/O 在元数据库事务之外执行，避免等待资源操作时长期占用事务行锁。这不代表没有
其他锁或等待，也不保证其他 slot 的 API 调用不会阻塞。

第一方 driver 的裸 acquire 实际顺序是：`driverAcquire` 只建壳并返回真实的
`resourceName`、`credentials`、`connection` → `acquireWriteBackInTransaction` 用短事务
持久化这些真实值 → `driverProvisionAfterAcquire` 独立执行请求中的 seed → `finalize`
记录终态。带 `snapshotId` 时，`acquireWithSnapshot` 组合在建壳和 restore 之后调用
provision，引擎不再重复调用 `driverProvisionAfterAcquire`。插件仍可通过
`performsInlineSeedProvision()` 声明自己会在 acquire 内完成 seed/provision；这是 driver
能力例外，不是第一方裸 acquire 的调用顺序。

失败处理分两种：

- **acquire 失败**（包括请求中的 seed 在独立 provision 阶段失败）：先在事务外 deprovision。
  清理成功后，才由短事务删除 slot 行并清空凭证组；deprovision 失败则保留 slot 行与组行给
  sweeper，不直接删行。
- **独立 provision 端点失败**：先尝试 deprovision。清理成功则资源拆净，失败可能留下残骸；
  两种情况都把 slot 标为 `FAILED`，后续 `release` 会幂等重试资源清理并删除记录。

## 连接：`connection` 与 `urls`

每个 slot 响应（acquire 响应与每条列表行）用两个字段告诉你怎么连上资源：

- **`connection`**——结构化事实：公共字段 `scheme`/`host`/`port`，加各 category 专属字段（PostgreSQL 的 `database`/`searchPath`、redis 的 `db`/`channelPrefix`、rabbitmq 的 `vhost`……）。形态是多态的，以自身的 `category` 字段为鉴别键。客户端用不了现成 URL 时，用这些字段自己拼——不要解析 URL 字符串。
- **`urls`**——拿来即用的连接串，每次响应由 `connection` + `credentials` 现算（不落库）。按你的客户端选键（JDBC 驱动用 `jdbc`，psql 用 `libpq`/`libpqAuth`，SQLAlchemy 用 `sqlalchemyPsycopg2`，CDP 客户端用 `ws`……），拿来即用。无密键不含凭证——`credentials.username`/`password` 单独传；同名键加 `Auth` 后缀即带密键，凭证已在 URL 里。

有哪些键、每个键适配哪个客户端，由 category 自有：逐键完整表格在各 [category 页](../categories/postgresql.zh.md)，运行时 `describe_category` 返回同样的用法说明。少数键有客户端特定坑（SQLAlchemy 的 asyncpg 方言不接受 PostgreSQL URL 的 `options`；Go 的 MySQL 驱动不认 `mysql://`；MinIO 必须开 path-style 寻址；CDP 客户端该用 chrome 的 `ws` 键）——各 category 页都点名了。

## 指令通道统一：都在 agent 上执行

driver 操作由 agent 内核执行。所有 slot 操作——acquire、provision、release、snapshot、restore、slot 级探测——都经同一个 resolver 派发给 slot 绑定实例的所属 agent。agent 有两种运行方式：

- **分离式 agent**（分离部署）：引擎把类型化参数序列化，经 agent 的反向 JSON-RPC WebSocket 下发指令；agent 对资源执行后经同一连接回传结果。指令在服务端落 journal，引擎崩溃重启后可核对尚未完成的操作。
- **一体式（内嵌 agent，`kailash.agent.embedded=true`）**：agent 内核跑在引擎自己的 JVM 里，派发是进程内方法直调——零序列化、零网络。

两种形态下可观察的生命周期完全一致；一体式只是省掉了线上传输。一个运维差别：分离式部署里归属 agent 掉线（WebSocket 断开）时，其名下 slot 的任何写操作会以 `503 AGENT-1003`（`kailash.agent.disconnected`）fail-fast——不缓冲、不等待——agent 重连后自愈。

分离式通道的单条文本消息上限为 **8 MiB（UTF-8）**。超限的 acquire/provision 会在任何内容发出前返回 `422 AGENT-1004`（`kailash.agent.message_too_large`），连接保持在线；错误 `args` 为 `[bytes, limit, target]`，其中 `target` 是操作类型名（`ACQUIRE`、`PROVISION` 等）。acquire 还会按最坏外壳估计用这个上限复核落库的 spec（报出的 `bytes` 通常是刻意偏高的上界）；若 seed 自身已超限，早退拒绝报的是 seed 单体序列化的精确大小，即完整报文的下界。这样申请成功的 slot 以后仍能用同一份 spec 执行释放和快照。探测不在该保证内：探测报文另带不限长的 `query` 参数，spec 外壳离上限很近且 query 极长的那次探测会得到 422（只读请求失败，连接保持在线）。周期对账与其他通道消息也受同一上限保护。若 agent 的响应超限，调用方收到 `502 AGENT-1005`（`kailash.agent.response_too_large`）——指令可能已执行，重试前先核对 slot 或资源状态。

## 接下来

slot 落在哪儿由实例池决定——见[实例池与放置](instances-placement.zh.md)；acquire 时传入的字段见 [spec 与凭证](specs-credentials.zh.md)。
