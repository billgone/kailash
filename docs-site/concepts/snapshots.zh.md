# 快照

每次测试都重跑一遍初始化，有时比测试本身还费事。快照让你保存已准备好的数据：
可以重置原 slot，也可以从它申请新 slot。两种用法先分清生命周期——默认快照随源 slot
释放而删除；需要留给后续运行时，设置 `autoDeleteOnRelease: false`。
具体调用可以跟着[第一个 slot](../getting-started/first-slot.zh.md)第 4–6 步试。

## 基线快照与模板快照

`POST /api/slots/{slotId}/snapshot` 把 slot 的数据——对 PostgreSQL 来说，就是该 slot schema 的建表定义和行数据——抓成一份 payload 文件，存在**slot 绑定实例的归属 agent** 那里（每个快照一个文件，目录是该 agent 的 `agent.snapshot.dir`；引擎只留元数据行）。快照归属跟实例走：每个快照都记下归属 `agentId`，payload 永远不出该 agent 所在主机。

请求体的 **`autoDeleteOnRelease`（默认 `true`）** 决定快照生命周期。默认快照随源 slot
释放而删除，无论是显式 release，还是到期后由 sweeper 回收。测试进程中止后，后台回收
仍会清理这些基线快照。设置 **`autoDeleteOnRelease: false`** 时，快照可作为模板，
不会随源 slot release 删除；其重启保存条件见[存储说明](../administration/meta-and-snapshot-stores.zh.md)。

拿它当模板用，就是在普通 acquire 上加一个 `snapshotId`：

```json
{"spec": {"category": "postgresql", "schemaSuffix": "replay",
          "callerApp": "my-suite", "callerRun": "run-002", "timeoutSeconds": 900},
 "snapshotId": "snap-k7Fj3KcYx0mQ9pL2wN8aB"}
```

成功后你会拿到新 slotId、资源名和凭证，状态已经是 `PROVISIONED`。driver 先创建
空资源，再把快照恢复进去；恢复失败时会清理本次创建的资源。

要从快照申请新 slot，先确认三件事：快照属于你（或你是 ROOT）、已创建完成、category
与请求相同。不存在或不属于你的快照返回 `404 SLOT-1018`；仍在创建时返回
`409 SLOT_TRANSITIONAL`，稍后重试；category 不符返回 `400`。这些检查都在创建资源之前。
Chrome 和 Hatchet 不支持模板分发，这种请求返回 `501 SLOT-1020`。

## 快照 + seed：固定顺序

同一次 acquire 可以同时传 `snapshotId` 和 `seed`。执行顺序固定：**先恢复快照，再执行 seed**。`acquireWithSnapshot` 组合在建壳和 restore 之后调用 provision，引擎不重复调用。seed 可以执行其 category 支持的初始化操作，不限于追加数据。两步全部成功后，返回的 slot 状态为 `PROVISIONED`。

## 生命周期：缺省随 release 消亡，模板显式 opt-in

两种快照的生命周期相反：

- **基线（`autoDeleteOnRelease: true`，默认）**——随源 slot 的显式 release 或到期回收一起删除。测试进程被终止后，仍由后台回收处理；TTL 到期不代表清理已经完成。要在源 slot 释放后保留快照，请显式创建模板。
- **模板（`autoDeleteOnRelease: false`）**——刻意与 slot 的日常清理解耦：`release` **不会**级联删，快照自身**没有 TTL**，唯一的回收途径是 owner（或 ROOT）显式调 `DELETE /api/snapshots/{snapshotId}`。

模板不会按时间自动删除，所以要留意配额：每个 owner 默认最多 **20** 个
（`kailash.snapshot.max-per-owner`），每个 owner 的字节数默认不限
（`kailash.snapshot.max-bytes-per-owner`），全局默认 **20 GB**
（`kailash.snapshot.max-total-bytes`）。不配置仍会使用这些默认值。

创建时超过配额会返回 `400 SLOT-1019`，已有快照不会被淘汰。先删除不用的模板；
确实需要更多容量时，再显式调大对应限制。

## 可见性：严格私有

每个快照记录 owner（创建时刻 slot 的 owner）。只有 owner——或 ROOT——能看见它、restore 它、用它 acquire、删它；owner 行已不在的快照只有 ROOT 能碰。存在性本身也是私有的：id 不存在和是别人的，拿到的都是一模一样的 `404 SLOT-1018`——「存在但不是你的」和「不存在」无从区分（防枚举）。

## payload 携带完整结构

快照要能恢复到一个全新的空资源上，所以必须带结构而不只是数据。各家 driver 都用数据库自己的原生 dump 工具采集——你拍下的结构，就是新 slot 拿到的结构：约束、索引、视图、类型、默认值，一个不少：

- **PostgreSQL** 对 slot 的 schema 跑 `pg_dump --schema-only`：identity 列、主键/外键/唯一/检查约束、索引、视图、自定义类型（enum/domain/composite）、生成列、注释全部 round-trip；数据面走 COPY 流。含分区表的 schema 也能打快照——表清单不含分区父表。模板分发时把快照源 schema 名改写成新 slot 的 schema 名，引用绝不会指回模板。
- **MySQL** 跑 `mysqldump --single-transaction --no-tablespaces --skip-masking-policies`（结构 + 存储过程 + 触发器 + 事件，在线一致性读），最小权限的运维账号即可完成导出；快照源库名在所有出现处全量改写——包括外键 REFERENCES 子句内层和视图/例程定义体里的库名。
- **MinIO** 抓对象内容、contentType、用户元数据（`x-amz-meta-*`）和对象标签（仅当前版本；桶配置归 acquire/spec 面）。
- **RabbitMQ** 抓拓扑（exchange/queue/binding 及其 arguments），不含消息体。
- **Redis** 抓全部 key（序列化后的 value + 剩余 TTL）。
- **Elasticsearch** 抓文档加索引结构（alias 归消费方管，不从快照重建）。

模板分发（acquire 带 snapshotId）除 Chrome 与 Hatchet（返回 `501 SLOT-1020`）外各家均支持。旧版本打的快照（payload 无结构 DDL）仍能恢复到表已存在的 slot，但不能当模板用。

PostgreSQL 快照支持含**双向外键环**的 schema——A 表引用 B、B 表又反过来引用 A。这是合法且常见的形态（Django、Rails 这类 ORM 框架生成的 schema 里很典型），不是数据问题。导出时，环上的表合成一批一起抓（批内先后无所谓），批与批之间仍按「父表先、子表后」的外键依赖顺序排；恢复时，环批里的外键若全部可延迟检查（DEFERRABLE），就整批数据写入后统一检查约束；含不可延迟外键的环批则先删掉环内约束、写入数据后按快照中保存的定义重建。无环 schema 的行为一概照旧。

## 恢复出的对象：属主与保真 { #ownership-and-fidelity-of-restored-objects }

恢复——同 slot 回滚与跨 slot 分发一样——语句由**目标 slot 自己的账号**执行，绝不是实例管理账号：

- **PostgreSQL**：恢复出的对象（表、序列、索引、函数……）属主全部是目标 slot 的角色。消费方可以 `ALTER TABLE`、`DROP INDEX`、替换或删除函数等，与自建 slot 完全一致。修复前对象属主是管理账号——包括 `SECURITY DEFINER` 函数，等于把管理账号的权限开放给了能执行该函数的人——这条越权通道已随属主修复一并消除。
- **MySQL**：跨 slot 恢复的结构语句由目标 slot 的账号执行并剥除 `DEFINER` 子句，恢复出的视图、存储过程、触发器、事件的定义者 = 目标 slot 账号。修复前定义者一直是**源** slot 的账号，源 slot 释放后这些对象全部报 1449 错误（definer does not exist）不可用。
- **Elasticsearch**：恢复（回滚与分发一样）按快照自己的映射与设置重建索引。修复前建索引请求必失败——快照里带的 ES 内部设置项被集群拒绝——且失败被忽略，索引落成动态映射加默认设置（keyword 字段悄悄变 `text`、聚合返回 400、副本数丢失）；现在建索引失败会让 restore 带着明确报错失败。

仍然存在的既定边界：

- **PostgreSQL 导出保持 `--no-privileges`**。对其它角色/PUBLIC 的 GRANT/REVOKE 与默认权限不在 payload 里——从快照分发的 slot 起步时没有这些授权，消费方需要自行重授。
- **MySQL 同 slot 回滚重灌数据时，模板带过来的触发器仍会触发**（灌数据期间临时停用用户触发器是 PostgreSQL 恢复侧的行为）。
- **Elasticsearch 的 alias 不随快照恢复**——alias 归消费方管，一如既往。

## restore 与 acquire-with-snapshot：我该用哪个？

需要重置**原来的 slot**，用 `POST /api/snapshots/{id}/restore`。它恢复快照自己的源 slot，
不能指定另一个目标。需要一个**新的 slot**，则在 acquire 时传 `snapshotId`；
服务端会创建资源，并照常检查容量、实例选择和归属。

快照记录了来源实例名与所属 agent。带 `snapshotId` 的 acquire 在有来源实例名时必须使用
原实例，并同时满足 agent 归属约束；不能仅因同一 agent 下另有兼容实例就更换目标。
来源实例已不在注册表时返回 `404 SLOT-1014`（`INSTANCE_NOT_FOUND`），不健康时返回
`400 SLOT-1012`（`INSTANCE_UNREACHABLE`）；按 agent 归属过滤后无候选时返回 `409 SLOT-1021`。
restore 同样要求 slot 与快照所属 agent 一致，否则返回 `400`。

payload 由所属 agent 在本地读取。引擎把有效快照 ref 清单发给 agent 对账，不在清单中的
文件会作为孤立文件清理。因此，备份与恢复必须同时保留 meta 快照索引和 agent 文件。

一个常见误解：调 restore 时以为它能把数据恢复到一个**新** slot。如果你的 slot 不是快照的
源 slot，restore 帮不了你——请改用 acquire 并带上 `snapshotId`。（在自己 API 里需要区分
这两种语义的 driver 实现者注意：`SlotDriver.restore` 的目标 = engine 传入的 slot——
restore 端点传源 slot，acquire-with-snapshot 传新建的 slot。）

### PostgreSQL：原 slot 恢复只重置数据 { #restore-是数据级回滚不是干净重置 }

恢复源 slot 时是否保留或重建结构取决于 category：例如 Elasticsearch 会删除再创建索引，
Redis 会清空 db 后恢复 key。下面只说明 PostgreSQL 的同 schema 恢复。

PostgreSQL driver 对快照中每张表执行 `TRUNCATE`，保留结构，再用 COPY 恢复行数据并
重置序列；不会重放建表或删表 DDL（CREATE/DROP TABLE）。（唯一例外：外键环批里含不可延迟约束时，会把这些约束临时 DROP 再 ADD。）
重灌过程有两个细节：数据装载完成后会刷新物化视图（`pg_dump` 导出的是未填充形态，
即 `WITH NO DATA`；修复前恢复出的物化视图一直是空的，查询报 "has not been populated"）；
灌数据期间用户触发器被临时停用、灌完再启用——修复前触发器会对灌入的行再触发一遍，审计类表凭空多出行。
两个直接推论：

- **快照之后新建的对象保留。** 拍快照之后你在 schema 里新加的表、视图等不在快照
  payload 里，restore 既不删它也不碰它。
- **表结构变化可能导致恢复失败。** 快照后修改了表的列名、列数或类型时，恢复的列清单
  可能与当前表不匹配，restore 返回 `500 SLOT-1007`，不会自动推断如何转换结构。
  需要重新创建资源时，release 后再 acquire，可选择从模板快照创建。

## restore 的超时预算

restore 被派发为**发给 agent 的两条按序指令，按凭证通道分步**：先 admin 步（资源参数 +
实例 admin 凭证），后 slot 步（slot 自己的凭证）。每条指令各有一个等待预算——per-op
缺省 **1800 秒**（`kailash.agent.operation-timeouts.restore` 可覆盖）——两条指令的
标称等待预算合计 3600 秒（这不是严格的墙钟上界：每步等待在预算外另有 1 秒取结果余量
与指令落库开销）。在这条指令预算之下，driver 内部还有更细的两层 IO 上限（先触顶者生效）：单次
HTTP 请求的超时（以 Elasticsearch 为例——轻请求 10 秒、bulk/翻页等重请求 120 秒，
由 driver 代码固定）与 driver 等待整步完成的超时（300 秒）。两者都远小于指令预算，
所以大批量恢复不会等满 1800 秒才失败——请求级或步级先触顶，走正常失败路径。实际上
每个 driver 都把实际的数据恢复集中在其中一步、另一步只做清场或空操作——
PostgreSQL/Elasticsearch/MinIO 的数据恢复与 RabbitMQ 的拓扑恢复都在 slot 步（以 slot 自己的凭证执行，恢复出的对象归 slot 账号所有）；MySQL 的模板分发在 slot 步以 slot 账号重建结构，同 slot 回滚的数据重灌在 admin 步（表名全限定，不留会话状态）；Redis 在 admin 步恢复数据——所以实际总耗时接近单步预算。acquire-with-snapshot 是单条指令（agent 在
指令内部连调两段恢复），因此只有一个 1800 秒预算，按时限档位按 restore 计。

## 接下来

这些端点谁能调、身份怎么确立，见[认证与归属](auth-ownership.zh.md)；快照操作会经过的 slot 状态见 [slot 与生命周期](slots-lifecycle.zh.md)。
