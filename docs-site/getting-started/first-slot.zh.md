# 第一个 slot

测试需要的不只是空数据库，还要有表、有初始数据，下一次运行时最好能直接复用。
这里用 PostgreSQL 依次申请 schema、加载 seed、查询数据、创建快照，再从快照申请新 slot。
你会看到每一步返回什么，以及用完后该清理什么。

先按[部署说明](deploy-your-own.zh.md)启动 full 栈。示例地址是 `http://<your-host>:48080`，
使用 Bearer 认证；standard 和 embedded 的 API 端口分别是 `12080`、`14080`。
下面的 curl 命令需要 `jq` 从登录响应中提取 token。token 有效 12 小时；到期后重新登录
并使用新 token。运行前把 `<user>` 和 `<password>` 换成你的账号信息。只想先试一次申请
和释放，可以从[快速开始](quickstart.zh.md)入手。

## 1. Acquire

```bash
TOKEN=$(curl -sS -X POST http://<your-host>:48080/api/auth/login \
  -H 'Content-Type: application/json' \
  -d '{"username":"<user>","password":"<password>"}' | jq -r .token)

curl -sS -H "Authorization: Bearer $TOKEN" -X POST http://<your-host>:48080/api/slots \
  -H 'Content-Type: application/json' \
  -d '{"spec":{"category":"postgresql","schemaSuffix":"demo","callerApp":"my-suite","callerRun":"run-001","timeoutSeconds":900}}'
```

`spec` 字段逐行解释：

| 字段 | 含义 |
| --- | --- |
| `category` | 要分配的资源类型——这里是 `postgresql`。合法取值见 `GET /api/categories`。 |
| `callerApp` | 审计必填：哪个套件在用这个 slot（最长 64 字符）。 |
| `callerRun` | 审计必填：该套件的哪一次运行（最长 64 字符）。 |
| `timeoutSeconds` | TTL 秒数，必填。到期 slot 被自动回收；不传直接 400。上限为服务端 `kailash.slot.max-timeout`（默认 1h）。 |
| `schemaSuffix` | PostgreSQL 专属：schema 名后缀。driver 生成带随机前缀的 schema 名 `kg_<8hex>_<后缀>`。 |
| `seed` | 可选（上面没传）：初始化数据，provision 时加载。 |

响应 `200`（字段值有省略）：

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
    "libpqAuth": "postgresql://ku_a1b2c3d4:<password>@<your-host>:45432/kailash?options=-c%20search_path%3Dkg_a1b2c3d4_demo%2Cpublic"
  },
  "credentials": { "username": "ku_a1b2c3d4", "password": "..." },
  "status": "ALLOCATED",
  "expiresAt": "2027-01-01T12:15:00Z"
}
```

- `resourceName`——实际为你建好的 schema。
- `connection`——结构化连接事实（这里：host、port、database，以及 schema 的 `searchPath`）。客户端用不了现成 URL 时从这里取字段。
- `urls`——拿来即用的连接串；上面展示的 `jdbc` 键已把 `search_path` 钉在你的 schema，`libpqAuth` 是同一条 URL 的 libpq 形态且凭证已带上（无密键如 `libpq` 不含凭证——单独传）。完整键集见 [category 页](../categories/postgresql.zh.md)。
- `credentials`——slot 专属的数据库角色，不是实例管理员。
- `status: ALLOCATED`——资源已创建，尚未加载 seed。
- `expiresAt`——过期时间（acquire 受理时刻 + `timeoutSeconds`）。

## 2. 加载 seed（provision）

```bash
curl -sS -H "Authorization: Bearer $TOKEN" -X POST http://<your-host>:48080/api/slots/slot-V1StGXR8-Z5jdHi6B-myT/provision \
  -H 'Content-Type: application/json' \
  --data @- <<'JSON'
{"spec":{"category":"postgresql","seedSql":[
  "CREATE TABLE t (id INT PRIMARY KEY, name VARCHAR(50))",
  "INSERT INTO t VALUES (1, 'alpha'), (2, 'beta')"
]}}
JSON
```

语句按顺序在你的 schema 中、以 slot 角色执行。Kailash 使用 JDBC 默认自动提交，不会为整个 SQL 列表创建统一事务。全部执行成功后，slot 进入 `PROVISIONED`。

这是独立的 provision 调用：某条语句失败时，先前语句可能已经提交，但引擎随后会先尝试 deprovision。清理成功则资源拆净，清理失败可能留下残骸；两种情况都会保留 `FAILED` 的 slot 记录。调用 `release` 会幂等重试资源清理并删除该记录。

也可以在 acquire 的 `spec` 中直接传入同一个 `seed` 对象。第一方 driver 的裸 acquire 仍只建壳，引擎顺序执行 `driverAcquire` → `acquireWriteBackInTransaction`（持久化真实的 `resourceName`、凭证和连接信息）→ `driverProvisionAfterAcquire` → `finalize`；加载成功后，返回的 slot 状态就是 `PROVISIONED`。如果这个独立 provision 失败，引擎先在事务外 deprovision；清理成功后才用短事务删除 slot 行并清空凭证组，deprovision 失败则保留 slot 行与组行给 sweeper。

## 3. 用一下

`urls.libpqAuth` 已设置 `search_path`，直接传给 `psql` 即可。不加 schema 前缀的表名
也会在这个 schema 中查找；下面仍显式加上 `resourceName`，方便看出正在查询哪张表：

```bash
psql "postgresql://ku_a1b2c3d4:<password>@<your-host>:45432/kailash?options=-c%20search_path%3Dkg_a1b2c3d4_demo%2Cpublic" \
  -c 'SELECT * FROM kg_a1b2c3d4_demo.t;'
```

```text
 id | name
----+-------
  1 | alpha
  2 | beta
(2 rows)
```

## 4. 打快照

```bash
curl -sS -H "Authorization: Bearer $TOKEN" -X POST \
  http://<your-host>:48080/api/slots/slot-V1StGXR8-Z5jdHi6B-myT/snapshot \
  -H 'Content-Type: application/json' \
  -d '{"autoDeleteOnRelease": false}'
```

响应 `200`：

```json
{ "snapshotId": "snap-k7Fj3KcYx0mQ9pL2wN8aB", "slotId": "slot-V1StGXR8-Z5jdHi6B-myT", "createdAt": "2027-01-01T12:10:00Z", "autoDeleteOnRelease": false }
```

这个快照保存 schema 的建表定义和行数据。这里特意传了 `autoDeleteOnRelease: false`：
第 5 步会释放源 slot，第 6 步还要用快照创建新 slot，所以需要保留它。

如果你只想在同一个 slot 上反复重置测试数据，用默认的 `true` 就够了，释放 slot 时
快照会一起删除。两种快照都只对 owner 和 ROOT 可见、可用。

## 5. 释放源 slot

```bash
curl -sS -H "Authorization: Bearer $TOKEN" -X DELETE \
  'http://<your-host>:48080/api/slots/slot-V1StGXR8-Z5jdHi6B-myT'
```

schema `kg_a1b2c3d4_demo` 随 slot 一起被删掉；快照不受影响——因为它建的时候就带了 `autoDeleteOnRelease: false`。

## 6. 带快照重新 acquire

在普通 acquire 上加一个顶层 `snapshotId`：

```bash
curl -sS -H "Authorization: Bearer $TOKEN" -X POST http://<your-host>:48080/api/slots \
  -H 'Content-Type: application/json' \
  --data @- <<'JSON'
{"spec":{"category":"postgresql","schemaSuffix":"replay","callerApp":"my-suite","callerRun":"run-002","timeoutSeconds":900},
 "snapshotId":"snap-k7Fj3KcYx0mQ9pL2wN8aB"}
JSON
```

响应是一个**新** slot——新 `slotId`、新 schema `kg_<8hex>_replay`——状态直接就是 `PROVISIONED`，快照里的表和数据已经在里面：

```bash
psql "postgresql://ku_e5f6a7b8:<password>@<your-host>:45432/kailash?options=-c%20search_path%3Dkg_e5f6a7b8_replay%2Cpublic" \
  -c 'SELECT * FROM kg_e5f6a7b8_replay.t;'
```

你会查到第 3 步的两行数据，但这是一个新的 schema。下一次测试运行可以再次使用
这个 `snapshotId`，不用重复执行初始化 SQL。如果只想重置原 slot，则调用
`POST /api/snapshots/{snapshotId}/restore`，不必申请新资源。

## 7. 清理

释放第二个 slot——它上面若有默认基线快照，也会一起删除——然后删掉第 4 步建的模板快照。模板不会随源 slot 级联删除，必须显式清理：

```bash
curl -sS -H "Authorization: Bearer $TOKEN" -X DELETE \
  'http://<your-host>:48080/api/slots/<secondSlotId>'
curl -sS -H "Authorization: Bearer $TOKEN" -X DELETE \
  'http://<your-host>:48080/api/snapshots/snap-k7Fj3KcYx0mQ9pL2wN8aB'
```

## 接下来

各阶段背后的机制：[slot 与生命周期](../concepts/slots-lifecycle.zh.md)（slot 八个状态与 sweeper）、[spec 与凭证](../concepts/specs-credentials.zh.md)（凭证组）、[快照](../concepts/snapshots.zh.md)（配额与可见性）。PostgreSQL 的完整 spec 字段表在它的[资源页](../categories/postgresql.zh.md)上，其余每个 category 也各有一页。
