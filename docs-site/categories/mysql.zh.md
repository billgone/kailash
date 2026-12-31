---
tags: [category]
---

# MySQL

测试要覆盖 MySQL 8.4 和 9.x？把两个版本的实例都注册进来，申请时用 `version` 选。
每个 `mysql` slot 对应共享实例上的一个数据库，名字是 `kg-<8hex>[-<后缀>]`，八位 hex 随机生成。
acquire 会先 DROP 再 CREATE 该库，创建或复用用户，并授予目标库的 `ALL` 权限。
复用凭证组或设置 `createSchemaPrivilege` 会影响其他库的访问范围，下面单独说明。

## spec 字段

`MysqlSlotSpec` 的 category 专属字段：

| 字段 | 类型 | 必填 | 默认 | 含义 |
| --- | --- | --- | --- | --- |
| `databaseName` | string | 否 | `null` | 库名后缀；全库名为 `kg-<8hex>-<后缀>`。**`null`/空 = 纯随机名** `kg-<8hex>`——由 driver 替你派生。非空值走白名单校验（`^[a-z][a-z0-9_-]{0,50}$`：小写开头，后续小写/数字/`_`/`-`，≤51 字符——`kg-<8hex>-` 前缀占掉 MySQL 64 字符标识符上限里的 12 个）。 |
| `seed` | object | 否 | 空 | provision 时在库内执行的 SQL，见下方 [seed 字段](#seed-fields)。 |
| `createSchemaPrivilege` | boolean | 否 | `null`（=不授） | 三态。`true` 给 slot user 授通配 `ALL PRIVILEGES`（`kg-<slot hex>%.*`），让它能**自建库并用库**（自建库内建表、写入数据）——自己管理多套库的测试套件需要这个（只授 `CREATE` 能建库但不能在自建库内建表）。MySQL 支持库名通配 GRANT，所以与 PostgreSQL 的整库授权不同，这里始终收敛在 slot 自己的前缀内。默认不授（最小权限）。 |

基类 spec 字段同样适用：`callerApp`、`callerRun`、`timeoutSeconds` 是所有 category 必填；可选的引擎级字段 `requestedCredentials`、`precreateResource`、`version` 的通用语义见 [spec 与凭证](../concepts/specs-credentials.zh.md)。这三个字段在 MySQL 下的具体行为：

- `requestedCredentials`——支持。同一凭证组的 slot 共享一个 user（你指定的组 username，或新组的 `ku_<8hex>`）；`GRANT ALL ON <库>.*` 是天然增量的，组复用时把每个成员的库累加进共享 user 的授权并集。组 username 在实例上已存在（外来账号）时 `400` 拒掉。
- `precreateResource`——`null` 和 `true` 都会在 acquire 时创建空数据库；`false` 不支持，返回 `400`。
- `version`——driver 声明的合法取值是 `["8.*", "9.*"]`。`"8.4"` 把 slot 路由到 8.4 线的健康实例，`"9.x"` 到 9 线；`null` 表示不按版本过滤。匹配规则是精确或 `N.*` 前缀——注意裸 `"8"` **不**命中 `8.*`。

## seed 字段 { #seed-fields }

`MysqlSeedSpec`——`seed` 对象：

| 字段 | 类型 | 必填 | 默认 | 含义 |
| --- | --- | --- | --- | --- |
| `seedSql` | string[] | 否 | `[]` | 按顺序执行的 SQL 语句，在你的库内、以你的 slot user 执行。任意 SQL：建表、写入数据。元素为 null 会被带下标的错误显式拒绝。 |

三点须知：

- seed 连接先执行 `USE <你的库>`——不带库名限定的表名永远落在本 slot 的库里，不会污染别人的库。
- 语句以 **slot user** 执行。默认授权是本次申请数据库的 `ALL`；凭证组和
  `createSchemaPrivilege` 可以扩大可访问的数据库范围。`CREATE USER`、`GRANT` 等管理员
  操作，以及超出已授予范围的跨库写入，会因权限不足而失败。
- driver 不自动为整个 SQL 列表创建事务，MySQL 的 DDL 还可能隐式提交。第一方 driver 的裸
  acquire 只创建数据库和用户；引擎写回并持久化真实的 `resourceName`、凭证和连接信息后，
  才单独调用 provision 执行 seed，最后将 slot 置为 `PROVISIONED`。
- 独立 provision 失败时，引擎先尝试 deprovision：清理成功则资源拆净，清理失败可能留下
  残骸；两种情况都会把 slot 标为 `FAILED`。之后调用 release 会幂等重试资源清理并删除记录。
  如果是 acquire 请求中的 seed 导致失败，引擎先在事务外 deprovision；清理成功后才用短事务
  删除 slot 行并清空凭证组，deprovision 失败则保留 slot 行与组行给 sweeper。

## 凭证与连接

acquire 响应里有：

- `resourceName`——实际建好的库名，如 `kg-a1b2c3d4-demo`。
- `connection`——结构化连接字段：`scheme`/`host`/`port` + `database`（你的库）。客户端用不了现成 URL 时从这里取字段。
- `urls`——拿来即用的连接串，每次响应现算，每条都已落在你的库上。无密键不含凭证：`jdbc`、`mysql`、`sqlalchemyPymysql`、`sqlalchemyMysqldb`、`sqlalchemyMysqlconnector`；带密键 `jdbcAuth`/`mysqlAuth` 把凭证放在 URL userinfo 里（MySQL Connector/J 支持从 JDBC userinfo 读凭证——与 PG 的 query 形态不同）。
- `credentials`——slot user 的 `username` + `password`（独立 slot 是 `ku_<8hex>`，组内 slot 是你的组 username）。绝不是实例管理员账号。
- `status`、`expiresAt`——常规的 slot 账目字段。

如果你用 Go 的 `database/sql` MySQL 驱动，按 `connection.host`、`port`、`database`
构造 DSN；它不接受这里的 `mysql://` URL。

## 最小例子

这个例子选择 8.4，并同时创建表和初始数据。成功返回时，slot 已是 `PROVISIONED`：

调用 Kailash API 的 curl 示例需要 `curl` 和 `jq`。把 `<user>` 和 `<password>` 换成你的 Kailash 账号信息。token 有效 12 小时；到期后重新登录。

```bash
TOKEN=$(curl -sS -X POST http://<your-host>:48080/api/auth/login \
  -H 'Content-Type: application/json' \
  -d '{"username":"<user>","password":"<password>"}' | jq -r .token)

curl -sS -H "Authorization: Bearer $TOKEN" -X POST http://<your-host>:48080/api/slots \
  -H 'Content-Type: application/json' \
  --data @- <<'JSON'
{"spec":{"category":"mysql","databaseName":"demo","version":"8.4","callerApp":"my-suite","callerRun":"run-001","timeoutSeconds":900,
 "seed":{"seedSql":[
   "CREATE TABLE t (id INT PRIMARY KEY, name VARCHAR(50))",
   "INSERT INTO t VALUES (1, 'alpha'), (2, 'beta')"]}}}
JSON
```

响应 `200`（值有省略）：

```json
{
  "slotId": "slot-V1StGXR8-Z5jdHi6B-myT",
  "category": "mysql",
  "resourceName": "kg-a1b2c3d4-demo",
  "connection": {
    "category": "mysql", "scheme": "mysql",
    "host": "<your-host>", "port": 43306, "database": "kg-a1b2c3d4-demo"
  },
  "urls": {
    "jdbc": "jdbc:mysql://<your-host>:43306/kg-a1b2c3d4-demo",
    "jdbcAuth": "jdbc:mysql://ku_a1b2c3d4:<password>@<your-host>:43306/kg-a1b2c3d4-demo",
    "mysql": "mysql://<your-host>:43306/kg-a1b2c3d4-demo",
    "mysqlAuth": "mysql://ku_a1b2c3d4:<password>@<your-host>:43306/kg-a1b2c3d4-demo",
    "sqlalchemyPymysql": "mysql+pymysql://<your-host>:43306/kg-a1b2c3d4-demo",
    "sqlalchemyMysqldb": "mysql+mysqldb://<your-host>:43306/kg-a1b2c3d4-demo",
    "sqlalchemyMysqlconnector": "mysql+mysqlconnector://<your-host>:43306/kg-a1b2c3d4-demo"
  },
  "credentials": { "username": "ku_a1b2c3d4", "password": "..." },
  "status": "PROVISIONED",
  "expiresAt": "2027-01-01T12:15:00Z"
}
```

使用：

```bash
mysql -h <your-host> -P 43306 -u ku_a1b2c3d4 -p'<password>' \
  kg-a1b2c3d4-demo -e 'SELECT * FROM t;'
```

用完释放：

```bash
curl -sS -H "Authorization: Bearer $TOKEN" -X DELETE \
  'http://<your-host>:48080/api/slots/slot-V1StGXR8-Z5jdHi6B-myT'
```

## 注意事项 { #notes }

- **双版本路由**的意义就在并排申报两台实例：`"version": "8.4"` 的 acquire 永远不会落到 9.x 实例上，反之亦然。传 `null` 则任意健康实例都可放置。路由细节见[实例池与放置](../concepts/instances-placement.zh.md)。
- **组内的 `createSchemaPrivilege`**：user 是组共享的，组里任何一个 slot 请求该权限，等于给全组授（幂等 GRANT）；deprovision 时随 DROP USER 消失。通配前缀是**发起请求的 slot 自己**的 hex（`kg-<slot hex>%`），不是组的。
- **release 连自建库一起清**：删掉 slot 自己的库之后，deprovision 还会清扫该 slot `kg-<hex>%` 前缀下的残留库——经 `createSchemaPrivilege` 自建的库不会泄漏。组的最后一个 slot 释放时连组 user 一起 DROP。
- **快照**抓库的完整结构（`mysqldump --single-transaction --no-tablespaces --skip-masking-policies`：表、视图、触发器、存储过程、事件——在线一致性读、不锁表）加全部行数据；两个附加旗标让导出保持在最小权限运维账号的权限范围内。模板分发时快照源库名在所有出现处全量改写——包括外键 REFERENCES 子句内层和视图/例程定义体，分发 slot 绝不会引用模板库。跨 slot 恢复的结构语句由**目标 slot 的账号**执行并剥除 `DEFINER` 子句，恢复出的视图、存储过程、触发器、事件的定义者 = 目标 slot 账号（修复前定义者一直是源 slot 的账号，源 slot 释放后这些对象全部报 1449 错误不可用）。payload 上限 `kailash.plugin.mysql.snapshot-max-bytes`（缺省 512 MB）。同 slot 回滚重灌数据时，模板带过来的触发器仍会触发。见[快照](../concepts/snapshots.zh.md)。
- **运维注意——管理账号需要 `SHOW_ROUTINE`**。给存储过程拍快照需要 `SHOW_ROUTINE` 权限；`deploy/full` 与 `deploy/standard` 两栈的运维账号建号脚本（`ops-accounts/mysql.sql`）已加 `GRANT SHOW_ROUTINE ON *.*`。升级后，已在运行的实例与远端部署仓需要手工补执行同样的授权。
- **运维注意——seed 里带触发器/函数需要 `log_bin_trust_function_creators`**。结构语句由 slot 账号执行；服务端开着 binlog 且未设该变量（缺省不设）时，非 SUPER 账号建触发器/函数报 1419——seed 建这些对象、跨 slot 恢复重建触发器都会受影响；视图、存储过程、事件不受影响。模板需要带触发器/函数的，请运维确认该服务端变量。
- **容量**：单实例库数上限缺省 50（driver 护栏 `kailash.plugin.mysql.max-capacity`）。
