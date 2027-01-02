---
tags: [category]
---

# PostgreSQL

需要真实 PostgreSQL 跑集成测试，不一定要为每个测试起一个数据库实例。
申请 `postgresql` slot，你会拿到共享实例上的独立 schema 和拥有它的数据库角色。
非池化 schema 名为 `kg_<8hex>_<后缀>`，池化 schema 名为 `kp_<8hex>_<后缀>`；
其中八个十六进制字符随机生成。下面可以查参数和连接方式；要直接试完整流程，跟着[第一个 slot](../getting-started/first-slot.zh.md)做。

## spec 字段

`PgSlotSpec` 的 category 专属字段（字段名即 acquire `spec` 对象里的 JSON 名）：

| 字段 | 类型 | 必填 | 默认 | 含义 |
| --- | --- | --- | --- | --- |
| `schemaSuffix` | string | 是 | — | schema 名后缀。driver 生成带随机前缀的全名 `kg_<8hex>_<后缀>`。按 PostgreSQL 标识符规则校验（`^[a-zA-Z_][a-zA-Z0-9_]{0,62}$`）；派生后的全名不能超过标识符 63 字节上限，所以后缀别起太长——`kg_<8hex>_` 前缀已占 12 个字符。 |
| `seed` | object | 否 | 空 | provision 时加载的初始化数据，见下方 [seed 字段](#seed-fields)。 |
| `createSchemaPrivilege` | boolean | 否 | `null`（=不授） | 三态。`true` 给 slot 角色授库级 `CREATE`（`GRANT CREATE ON DATABASE`），让它能自建 schema——自己管理多套 schema 的测试套件需要这个。PostgreSQL 没有 schema 级通配授权，所以只能整库级授。默认不授（最小权限）。 |

基类 spec 字段同样适用：`callerApp`、`callerRun`、`timeoutSeconds` 是所有 category 必填；可选的引擎级字段 `requestedCredentials`、`precreateResource`、`version` 的通用语义见 [spec 与凭证](../concepts/specs-credentials.zh.md)。这三个字段在 PostgreSQL 下的具体行为：

- `requestedCredentials`——支持。同一凭证组的 slot 共享一个角色（你指定的组 username，或新组的 `ku_<8hex>`），且全部钉在一台实例上。你指定的 username 在创建任何资源之前按 UTF-8 字节数校验长度（上限 63 字节，PostgreSQL 标识符上限）；超长返回 `400`。
- `precreateResource`——`null` 和 `true` 都会创建空 schema，供应用直接使用；`false` 不支持，返回 `400`。
- `version`——driver 声明的合法取值是 `["18"]`；`null` 表示不按版本过滤。

## seed 字段 { #seed-fields }

`PgSeedSpec`——`seed` 对象：

| 字段 | 类型 | 必填 | 默认 | 含义 |
| --- | --- | --- | --- | --- |
| `seedSql` | string[] | 否 | `[]` | 按顺序执行的 SQL 语句，在你的 schema 内、以你的 slot 角色执行。任意 SQL：建表、建扩展、写入数据。 |

Kailash 使用新 JDBC 连接的默认自动提交设置，逐条执行 SQL，**不自动为整个列表创建统一事务**。用户仍可在 SQL 中显式使用 `BEGIN`/`COMMIT`。没有显式事务控制时，语句失败前的成功语句可能已经提交；不能将此归因于 PostgreSQL DDL 隐式提交。

第一方 driver 的裸 acquire 只创建 schema 和角色；引擎写回并持久化真实的 `resourceName`、凭证和连接信息后，才单独调用 provision 加载 seed，最后将 slot 置为 `PROVISIONED`。

独立 provision 失败时，引擎先尝试 deprovision：清理成功则资源拆净，清理失败可能留下残骸；两种情况都会把 slot 标为 `FAILED`。之后调用 `release` 会幂等重试资源清理并删除记录。

如果是 acquire 请求中的 seed 导致失败，处理方式不同：引擎先在事务外 deprovision；清理成功后，才用短事务删除 slot 行并清空凭证组。deprovision 失败时保留 slot 行与组行给 sweeper，不会直接删行。

## 凭证与连接

acquire 响应里有：

- `resourceName`——实际建好的 schema 名，如非池化 slot 的 `kg_a1b2c3d4_demo`，或池化 slot 的 `kp_a1b2c3d4_demo`。
- `connection`——结构化连接字段：`scheme`/`host`/`port`、`database`（schema 所在的实例库）、`searchPath`（`kg_a1b2c3d4_demo,public`）、`parameters`（实例 URL 自带的 query 参数，如 `sslmode`；没有参数时为 `null`，该字段声明为 `nullable=none`）。客户端用不了现成 URL 时从这里取字段，不要去解析 URL 字符串。
- `urls`——拿来即用的连接串，每次响应现算。无密键不含凭证：`jdbc`、`libpq`、`sqlalchemyPsycopg2`、`sqlalchemyPsycopg`，凭证（`credentials.username`/`password`）单独传；带密键（`jdbcAuth`、`libpqAuth`）凭证已带上——`jdbcAuth` 把 `user`/`password` 放 query（pgjdbc 会忽略 URL userinfo），`libpqAuth` 走 userinfo。每条 URL 都把 `search_path` 钉在你的 schema，不带 schema 前缀的 SQL 默认就落在你的 schema。
- `credentials`——slot 角色的 `username` + `password`（独立 slot 是 `ku_<8hex>`，组内 slot 是你的组 username）。绝不是实例管理员账号。
- `status`、`expiresAt`——常规的 slot 账目字段。

客户端适配说明：SQLAlchemy 的两个 URL 键适用于 psycopg2/psycopg（3）方言。SQLAlchemy
的 asyncpg 方言不接受 URL 中的 `options`；`libpqAuth` 同样包含该参数，不能用它解决此问题。
应从 `connection.host`/`port`/`database` 和 `credentials` 建立连接，通过
`connect_args={"server_settings": {"search_path": connection.searchPath}}` 设置搜索路径。
直接使用 asyncpg 时也可用结构字段连接，并通过 `server_settings` 设置 `search_path`。
实例 `parameters` 需要按目标驱动逐项映射（如 `sslmode` 与 `ssl`），不要直接展开传入。
node-postgres 可能忽略无凭证 `connectionString` 旁的 `user`/`password`，可使用 `libpqAuth`。

## 最小例子

把建表和测试数据一起放进 `seed`，一次 acquire 成功后就可以开始查询：

调用 Kailash API 的 curl 示例需要 `curl` 和 `jq`。把 `<user>` 和 `<password>` 换成你的 Kailash 账号信息。token 有效 12 小时；到期后重新登录。

```bash
TOKEN=$(curl -sS -X POST http://<your-host>:48080/api/auth/login \
  -H 'Content-Type: application/json' \
  -d '{"username":"<user>","password":"<password>"}' | jq -r .token)

curl -sS -H "Authorization: Bearer $TOKEN" -X POST http://<your-host>:48080/api/slots \
  -H 'Content-Type: application/json' \
  --data @- <<'JSON'
{"spec":{"category":"postgresql","schemaSuffix":"demo","callerApp":"my-suite","callerRun":"run-001","timeoutSeconds":900,
 "seed":{"seedSql":[
   "CREATE TABLE t (id INT PRIMARY KEY, name VARCHAR(50))",
   "INSERT INTO t VALUES (1, 'alpha'), (2, 'beta')"]}}}
JSON
```

响应 `200`（值有省略）：

```json
{
  "slotId": "slot-V1StGXR8-Z5jdHi6B-myT",
  "category": "postgresql",
  "resourceName": "kg_a1b2c3d4_demo",
  "connection": {
    "category": "postgresql", "scheme": "postgresql",
    "host": "<your-host>", "port": 45432, "database": "kailash",
    "searchPath": "kg_a1b2c3d4_demo,public", "parameters": null
  },
  "urls": {
    "jdbc": "jdbc:postgresql://<your-host>:45432/kailash?options=-c%20search_path%3Dkg_a1b2c3d4_demo%2Cpublic",
    "jdbcAuth": "jdbc:postgresql://<your-host>:45432/kailash?user=ku_a1b2c3d4&password=<password>&options=-c%20search_path%3Dkg_a1b2c3d4_demo%2Cpublic",
    "libpq": "postgresql://<your-host>:45432/kailash?options=-c%20search_path%3Dkg_a1b2c3d4_demo%2Cpublic",
    "libpqAuth": "postgresql://ku_a1b2c3d4:<password>@<your-host>:45432/kailash?options=-c%20search_path%3Dkg_a1b2c3d4_demo%2Cpublic",
    "sqlalchemyPsycopg2": "postgresql+psycopg2://<your-host>:45432/kailash?options=-c%20search_path%3Dkg_a1b2c3d4_demo%2Cpublic",
    "sqlalchemyPsycopg": "postgresql+psycopg://<your-host>:45432/kailash?options=-c%20search_path%3Dkg_a1b2c3d4_demo%2Cpublic"
  },
  "credentials": { "username": "ku_a1b2c3d4", "password": "..." },
  "status": "PROVISIONED",
  "expiresAt": "2027-01-01T12:15:00Z"
}
```

用响应里的 `urls.libpqAuth` 连接 `psql`，如下所示。也可以选不含凭证的 URL，再单独传账号密码：

```bash
psql "postgresql://ku_a1b2c3d4:<password>@<your-host>:45432/kailash?options=-c%20search_path%3Dkg_a1b2c3d4_demo%2Cpublic" \
  -c 'SELECT * FROM kg_a1b2c3d4_demo.t;'
```

用完释放：

```bash
curl -sS -H "Authorization: Bearer $TOKEN" -X DELETE \
  'http://<your-host>:48080/api/slots/slot-V1StGXR8-Z5jdHi6B-myT'
```

## 空资源池 { #empty-resource-pool }

可选的空资源池会提前建好 PostgreSQL schema 和角色，申请时直接领取。每次租约仍持有独立的 schema、角色和密码；释放后的下一代会换新名字和新密码，上一代的表、权限、角色设置和连接都不会带进下一代。

### 怎么选、需要哪些开关

acquire 的 `spec.pool` 对象决定走哪条路：

| 请求 | 行为 |
| --- | --- |
| 不传 `pool` | 走同步非池化路径。 |
| `pool: {}` 或 `pool.empty: null` | 跟随服务端和 agent 开关；资格检查都通过才用池，否则走非池化路径。 |
| `pool.empty: true` | 强制要求空资源池；无法交付时返回 `400 SPEC_FIELD_INVALID`，不会悄悄改走慢路。 |
| `pool.empty: false` | 强制走同步非池化路径。 |

`pool.initialized` 是给以后「已初始化资源池」预留的字段。当前实现只提供
`EMPTY_POOL` driver 能力，不提供已初始化资源池。

用池必须同时满足：

1. 服务端 `kailash.pool.empty.enabled=true`（缺省 `false`）。
2. 所属 agent 的 `agent.yml` 中 `agent.pool.empty.enabled=true`（缺省
   `false`），注册时上报为 `pool_empty_enabled`。
3. PostgreSQL driver 声明 `EMPTY_POOL` 能力。
4. 实例同时声明 `poolEndpoint` 与 `pool.capacity`/`pool.warmup`。
   `poolEndpoint` 是消费方连接、供池自检使用的 PgBouncer 地址；管理用的
   `endpoint` 仍直连 PostgreSQL。
5. 请求不带 `requestedCredentials`，也不带 `snapshotId`。

例如，一个预热分组的 agent 声明如下：

```yaml
agent:
  pool:
    empty:
      enabled: true
  instances:
    - name: pg-1
      category: postgresql
      # 这里省略 endpoint 和管理凭证
      poolEndpoint: jdbc:postgresql://<pgbouncer-host>:6432/kailash
      pool:
        capacity: 20
        warmup:
          - schemaSuffix: app
            createSchemaPrivilege: false
            count: 20
```

### 预热与容量

开启池化后，engine 按每个合格实例的 `pool.warmup` 声明的分组和数量预热。
资源建好并通过自检后才能交付。预热清单外的新分组第一次池化申请时会同步建好，
直接进入 `IN_USE`，不会先停在 `READY` 让别的请求抢走。

两个上限互相独立：

- 实例 `capacity` 限制有租约的 slot 数。`READY` 池资源不占它；非 `READY`
  的池资源占它。
- 实例 `pool.capacity` 限制池资源总数，包含 `READY`、已租、等待中和停用的资源，
  不是第二个租约上限。

池总数达到 `pool.capacity` 后，如果请求的新分组还没有资源，engine 可以完整回收
其他分组里最久未用的 `READY` 资源，改成分新分组后直接交付。没有 `READY` 可用时，
`whenFull: "FAIL_FAST"` 返回容量不足，`whenFull: "WAIT"` 等待；绝不会改造
`IN_USE`、`REVOKING`、`RECYCLING` 或 `DISCARDING` 的资源。

### acquire 与 release 的行为

池化 acquire 先用带状态条件的更新认领一份 `READY`。没有 seed 时，engine 直接写入
`ALLOCATED` slot 并返回，不调用 agent，也不执行 PostgreSQL SQL。有 seed 时，先认领
资源，再走正常的 `slot.provision`，成功后返回 `PROVISIONED`。

空资源池不支持快照。同时传 `snapshotId` 和 `pool.empty: true` 会返回
`400 SPEC_FIELD_INVALID`。要使用现有快照路径，请不传 `pool`，或设置
`pool.empty: false`。带 `requestedCredentials` 的共享凭证请求也继续走非池化路径。

release 分两段：

1. **返回前同步做完**：把资源置为 `REVOKING`，执行 `ALTER ROLE ... NOLOGIN`，撤掉
   schema 的 `USAGE`/`CREATE`，终止旧角色的全部后端并确认一个不剩。后端终止时，
   未提交事务随之回滚。随后删除 slot 行，把资源置为 `RECYCLING`。
2. **返回后异步完成**：worker 删除旧 schema 和角色，按资源行记录创建下一代的
   schema/角色/密码，按分组重新授予所需权限，自检通过后才置为 `READY`。

同步撤权或终止后端失败时，release 返回失败，资源保持 `REVOKING`，等待用户重试
release、TTL 回收或 sweeper 推进，不会报成已释放。正常 release、acquire/provision
失败清理和 TTL 恢复都走同一套池化撤权路径。

池管理端点和 Prometheus 告警表达式见[指标与监控](../administration/metrics.zh.md#postgresql-pool-metrics)。
仅 ROOT 可用的列表/销毁端点在 [API 参考](../api-reference.zh.md#postgresql-empty-pool-administration)。

## 实例数值指标 { #instance-gauges }

agent 默认每 10s 探测一次，在同一连接上完成 `SELECT 1` 后采集两个数值指标，并与健康结果一起上报。实例列表（`GET /api/categories/postgresql/instances`）通过只读 `gauges` 字段提供这些值，category 详情（`GET /api/categories/postgresql`）的 `gaugeFields` 说明相同的指标键：

| 键 | 含义 |
| --- | --- |
| `connections` | `pg_stat_activity` 连接计数，范围 = 实例 admin 凭证的可见范围——superuser 见全量会话；非 superuser 只见其可见行，读数反映该账号可见的连接数。探测连接自身计入。 |
| `connections_limit` | 实例的 `SHOW max_connections` 值。 |

这些是最近一次采集值，不是实时值。agent 断连时保留已有 gauges；实例探测或指标采集失败时，该次 gauges 上报为 `null`，不是值为零的 map，后续采集成功会更新。结合 `healthy` 和 `lastProbeDetail` 判断当前状态。`lastProbedAt` 也可能记录断连时间，并不一定是 gauges 的采集时间；当前没有单独的 gauges 采集时间戳。采集失败会在 agent 侧记日志，不改变健康探测本身的判定。

## 管理连接池

每个注册实例有三个独立的 Hikari 池。前台 acquire/release/snapshot 与 slot 级探测使用 **admin** 池；空资源池后台 `RECYCLE`/`DISCARD` 的清理、建下一代与自检使用 **worker** 池；实例健康探测使用单连接的 **probe** 池。因此 worker 忙时不会占前台容量，admin 耗尽也不会阻断健康探测。

| 环境变量 | 缺省值 | 校验 |
| --- | --- | --- |
| `KAILASH_PLUGIN_PG_POOL_SIZE` | `8` | 必须至少为 `3` |
| `KAILASH_PLUGIN_PG_WORKER_POOL_SIZE` | `8` | 必须大于 `0` |

每实例连接预算 = `pool-size + worker-pool-size + 1` 条 probe 连接，缺省合计 17 条。调大任一项前，必须按 PostgreSQL 的 `max_connections` 扣除所有 agent 副本与其他客户端的用量。池化 release 的同步撤权与后台回收写回不等待实例行锁；资源状态仍由资源行锁和条件更新保护。实例地址轮换时，旧地址清理继续用旧句柄的 worker 池，新地址建下一代与自检用新句柄的 worker 池；旧池等最后一个在飞租约归还后才关闭。

## 注意事项 { #notes }

- **快照**不受空资源池支持，打快照的申请请走非池化路径。快照抓 schema 的完整结构（`pg_dump --schema-only`：identity 列、约束、索引、视图、自定义类型、生成列、注释）加 COPY 行数据——不含凭证和角色，也不含授权：导出保持 `--no-privileges`，对其它角色/PUBLIC 的 GRANT 与默认权限不随快照走，分发出的 slot 需要消费方自行重授。含分区表的 schema 也能打快照（表清单不含分区父表）。恢复——同 slot 回滚与跨 slot 分发一样——由**目标 slot 的角色**执行，恢复出的对象（表、序列、索引、函数……）属主全部是该角色，消费方可以 `ALTER TABLE`、`DROP INDEX`、替换或删除函数，与自建 slot 完全一致。行数据装载完成后会刷新物化视图（`pg_dump` 导出的是 `WITH NO DATA` 形态），灌数据期间临时停用的用户触发器也会重新启用。从快照 acquire 会建一个全新的 schema 和一个全新的角色；快照源 schema 名会被改写成新 slot 的，引用不会指回模板。见[快照](../concepts/snapshots.zh.md)。
- **凭证组钉实例**：组物理上只建在一台实例上，组内 slot 全落在那台；组的容量上限 = 一台实例的容量。
- **组内的 `createSchemaPrivilege`**：角色是组共享的，组里任何一个 slot 请求该权限，等于给全组授（幂等授权）；deprovision 时随角色消失。
- 非池化 release 会删 schema；凭证组最后一个 slot 释放时连角色一起删。池化 release
  先同步撤权，再由 worker 异步删除并重建 schema/角色，详见[空资源池](#empty-resource-pool)。
