---
tags: [guide]
---

# Seed 与快照

同一份测试数据反复初始化，既重复又容易漏步骤。你可以先加载一次 seed，保留模板快照，
之后从它申请新 slot。下面用 PostgreSQL 实际做一遍；快照内容、可见性和生命周期细节
在[概念说明](../concepts/snapshots.zh.md)里。

## 主线：seed → snapshot → 批量生成 { #the-main-line-seed-snapshot-stamp-out }

**第 1 步——acquire 时传入 seed。** 将 seed 放在 spec 中；引擎完成建壳、写回真实资源信息、
独立 provision 和 finalize 后，返回的 slot 状态为 `PROVISIONED`：

调用 Kailash API 的 curl 示例需要 `curl` 和 `jq`。把 `<user>` 和 `<password>` 换成你的 Kailash 账号信息。token 有效 12 小时；到期后重新登录。

```bash
TOKEN=$(curl -sS -X POST http://<your-host>:48080/api/auth/login \
  -H 'Content-Type: application/json' \
  -d '{"username":"<user>","password":"<password>"}' | jq -r .token)

curl -sS -H "Authorization: Bearer $TOKEN" -X POST http://<your-host>:48080/api/slots \
  -H 'Content-Type: application/json' \
  --data @- <<'JSON'
{"spec":{"category":"postgresql","schemaSuffix":"base","callerApp":"my-suite","callerRun":"run-001","timeoutSeconds":900,
 "seed":{"seedSql":[
   "CREATE TABLE t (id INT PRIMARY KEY, name VARCHAR(50))",
   "INSERT INTO t VALUES (1, 'alpha'), (2, 'beta')"]}}}
JSON
```

**第 2 步——拍成模板快照。** `POST /api/slots/{slotId}/snapshot` 带 `autoDeleteOnRelease: false`，把 slot 的数据（PostgreSQL 是表定义加行数据）抓进服务端快照存储，成为长期模板。（不传旗标缺省是 `true`：快照会在第 3 步随 slot 一起被删——随 release 消亡的基线才是缺省，模板要显式 opt-in。）

```bash
curl -sS -H "Authorization: Bearer $TOKEN" -X POST \
  http://<your-host>:48080/api/slots/slot-V1StGXR8-Z5jdHi6B-myT/snapshot \
  -H 'Content-Type: application/json' \
  -d '{"autoDeleteOnRelease": false}'
```

```json
{ "snapshotId": "snap-k7Fj3KcYx0mQ9pL2wN8aB", "slotId": "slot-V1StGXR8-Z5jdHi6B-myT", "createdAt": "2027-01-01T12:10:00Z", "autoDeleteOnRelease": false }
```

**第 3 步——释放源 slot。** 带 `autoDeleteOnRelease: false` 建的快照是独立对象：release 不会级联，快照留在原地。

**第 4 步——从此从快照 acquire。** 在普通 acquire 里加顶层 `snapshotId`：

```bash
curl -sS -H "Authorization: Bearer $TOKEN" -X POST http://<your-host>:48080/api/slots \
  -H 'Content-Type: application/json' \
  --data @- <<'JSON'
{"spec":{"category":"postgresql","schemaSuffix":"run","callerApp":"my-suite","callerRun":"run-002","timeoutSeconds":900},
 "snapshotId":"snap-k7Fj3KcYx0mQ9pL2wN8aB"}
JSON
```

响应里是新 `slotId`、新 schema 和新凭证，状态为 `PROVISIONED`，数据来自快照。
这条路径由 `acquireWithSnapshot` 组合在建壳和 restore 之后调用 provision；引擎不会再单独
调用一次 `driverProvisionAfterAcquire`。
下一次运行再发同样的模板请求即可，不必重复写建表和插入数据的步骤。

## 一次 acquire 同时给快照和 seed { #snapshot-seed-in-one-acquire }

`snapshotId` 和请求中的 `seed` 可以同时提供。执行顺序固定：**先恢复快照，再执行 seed**。
`acquireWithSnapshot` 组合在建壳和 restore 之后调用 provision，引擎不重复调用。seed 不限于
追加数据；两步全部成功后，返回的 slot 状态为 `PROVISIONED`。

## seed 请求限额 { #seed-request-limits }

acquire 请求中的 seed 和 `POST /api/slots/{slotId}/provision` 的独立 seed 都会在状态变更、
driver 调用之前检查。seed 序列化后的 JSON 缺省最多 **64 MiB**，条目总数缺省最多
**10,000 条**。RabbitMQ 的 exchange、queue、binding 三类合在一起计数。

配置项：

- `kailash.seed.max-bytes`：序列化 JSON 字节数，缺省 `67108864`（64 MiB）。
- `kailash.seed.max-entries`：seed 条目总数，缺省 `10000`。
- `kailash.seed.max-spec-envelope-bytes`：非 seed 规格部分字节数，缺省
  `1048576`（1 MiB），硬上限 `4194304`（4 MiB）。引擎按「整个 spec 序列化字节数
  减去 seed 序列化字节数」计算。

这三个配置不能超过全局硬上限：seed JSON 64 MiB、条目数 10,000、规格非 seed 部分 4 MiB。
非 seed 部分缺省仍为 1 MiB，但可以配置到 4 MiB。配置值超过任一硬上限会在启动时直接被拒。
超过有效上限返回 `400`，消息含实际值和上限，不含 seed 内容。没有 seed 的 spec 也要检查
非 seed 部分限额。

kailash 的请求体上限为 **69 MiB**，公式是 **seed 64 MiB + 规格非 seed 部分硬上限 4 MiB +
JSON 请求余量 1 MiB**。这 1 MiB 用于 acquire/provision 最外层的 JSON 字段，保证合法
seed 与非 seed 部分不会被 body Filter 提前拦截。seed 超过 64 MiB、但请求体不超过 69 MiB 时
返回 seed 限额的 `400`；非 seed 部分超过有效上限返回 `400`；请求体超过 69 MiB 时在 seed
校验之前返回 `413`。wxcount 公共默认仍为 64 MiB。带请求体的请求必须带 Content-Length；
以 chunked（Transfer-Encoding: chunked）发送的请求体在这一步之前就被拒绝，返回 411。
明显超过上限（69 MiB）的请求体可能表现为连接被重置而非 `413` 响应。

### 插件迁移 { #seed-plugin-migration }

插件 seed DTO 必须实现 `SeedSpec.seedEntryCount()`，返回它实际要写入的真实条目数。
插件可以覆盖 `seedEntryLimit()` 设置更严的插件条目上限；引擎取插件上限与全局上限中
较小的值。两个方法都不能放宽全局限制。

`seedEntryCount()` 的默认实现会立即报明确的迁移错误，不会返回 `0`——返回 0 会让
旧插件绕过条数校验。旧插件尚未实现该方法时，引擎日志会点名需要迁移的插件类和
category，并返回可控的内部错误，而不是 `AbstractMethodError`。升级插件后才能继续
使用它的 seed DTO。

## 请求被拒时先检查这些条件 { #guardrails-you-will-meet }

以下检查在创建资源之前完成：

- 快照 id 不存在、或是别人的 → 一模一样的 `404 SLOT-1018`（存在性本身也是
  私有的——防枚举）；
- 快照还在创建中 → `409 SLOT_TRANSITIONAL`，稍等重试；
- 快照的 category 与你 spec 的 category 不符 → `400`；
- 创建会超出已配置的配额 → `400 SLOT-1019`，报错信息会指你去 `DELETE`。

## 模板配额与清理 { #template-quotas-and-cleanup }

模板快照（`autoDeleteOnRelease: false`）**没有 TTL**，sweeper 永远不动它——只能由属主（或 ROOT）显式删除。默认基线快照（`autoDeleteOnRelease: true`）则在源 slot 释放时自动删除：

```bash
curl -sS -H "Authorization: Bearer $TOKEN" -X DELETE \
  http://<your-host>:48080/api/snapshots/snap-k7Fj3KcYx0mQ9pL2wN8aB
```

正因为模板没有自动回收路径，创建改由按属主的配额把守：`kailash.snapshot.max-per-owner`
（个数，缺省 **20**）、`kailash.snapshot.max-bytes-per-owner`（字节数，缺省不限）和全局兜底
`kailash.snapshot.max-total-bytes`（缺省 **20 GB**）。三个键都不设**不等于**不限——个数和全局字节的缺省值照样生效；要放开就显式配更大的值。配额只拒绝新快照，从不
淘汰已有的。

保留仍在使用的模板快照，不再使用的快照需要显式删除。

## 逐 category 说明 { #category-notes }

除 `chrome` 外，各 category 都支持快照；当前 Chrome 插件未实现快照。`hatchet` 支持
快照与原 slot 恢复，但不支持从快照创建新 slot，后者返回 `501 SLOT-1020`。
`demo` 的数据与快照保存在承载 driver 的进程内存中：分离式 agent 重启会丢失，内嵌 agent
则随 Kailash 进程重启丢失；单独重启分离式控制面不会清空它们。其他数据插件使用 agent
快照文件，持久化条件见[存储说明](../administration/meta-and-snapshot-stores.zh.md)。

## 接下来 { #whats-next }

在测试之间把 slot 回滚到它自己的快照（pytest / JUnit 的重置套路）见
[pytest fixture](pytest-fixtures.zh.md)和 [JUnit 集成测试](junit-it.zh.md)。
