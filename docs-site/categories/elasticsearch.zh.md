---
tags: [category]
---

# Elasticsearch

跑检索测试时，你可以让 Kailash 创建索引，也可以只申请凭证，交给应用自己建索引。
`elasticsearch` slot 的用户有权访问 `kg-<组hex>-*` 下的索引，不论索引是谁创建的。
先决定是否需要 Kailash 建索引，再填写下面的 `indexSuffix`、`indexConfig` 和 seed；
几种组合的区别在[契约矩阵](#the-contract-matrix)中列明。

## spec 字段

`EsSlotSpec` 的 category 专属字段（字段名即 acquire `spec` 对象里的 JSON 名）：

| 字段 | 类型 | 必填 | 默认 | 含义 |
| --- | --- | --- | --- | --- |
| `indexSuffix` | string | 否 | `null` | 索引名后缀，全名 = `kg-<8hex>-<后缀>`（连字符版；`<8hex>` = kailash 随机派生的 8 个十六进制字符）。**`null` = 纯命名空间 slot**：只建凭证、不建任何索引，`resourceName` 返回裸前缀 `kg-<8hex>-`。`indexSuffix` 只确定名称；是否创建索引还取决于 `precreateResource`、`indexConfig` 和 `seed`，见下表。非空值走白名单校验：小写字母/数字/连字符/下划线，1–243 字符，不许以 `-`/`_` 开头。 |
| `indexConfig` | object | 否 | `null` | 内联的 create-index body（任意 JSON：`settings` / `mappings` / `aliases`；`{}` 表示用服务端默认值）。要求 `indexSuffix` 非空——否则 `400`。默认在提供该字段时创建索引。`null` + 显式 `precreateResource: true` 会创建未指定映射的索引，使用动态映射，见[注意事项](#notes)。 |
| `seed` | object | 否 | 空 | provision 时写入的初始化文档，见下方 [seed 字段](#seed-fields)。 |
| `templates` | object[] | 否 | `null`（=不声明） | 声明式 index template，由 **kailash 代装**——每项 `{name, body}`：`name` 是后缀（走与 `indexSuffix` 同款白名单），最终模板名 = `kg-<8hex>-<name>`（kailash 拼组前缀）；`body` 是 index template 的 JSON 字符串，必须含非空 `index_patterns` 数组且每条以 `kg-<8hex>-` 开头。校验 fail-fast——name 非法、body 非 JSON、越组前缀都是 `400`。组 hex 是 acquire 时随机派生的，`body` 里任意位置都可以写字面量占位符 `{GROUP_PREFIX}`——kailash 在校验前把它替换成真实组前缀、安装的也是替换后的 body（不含占位符时则必须字面以 `kg-<8hex>-` 开头）。slot user **零集群权限**（拿 slot 凭证直装模板是 `403`）；组归零时组前缀下已装的模板被自动清扫。见[注意事项](#notes)。 |

基类 spec 字段同样适用：`callerApp`、`callerRun`、`timeoutSeconds` 是所有 category 必填；可选的引擎级字段 `requestedCredentials`、`precreateResource`、`version` 的通用语义见 [spec 与凭证](../concepts/specs-credentials.zh.md)。这三个字段在 Elasticsearch 下的具体行为：

- `requestedCredentials`——支持。同一凭证组的 slot 共享一个用户、一个角色，也就是共享同一个索引前缀。
- `precreateResource`——driver 缺省（`null`）= **有 `indexConfig` 才建索引**；显式 `true` / `false` 覆盖缺省；完整矩阵见下。
- `version`——driver 声明的合法取值是 `["9.*"]`；`null` 表示不按版本过滤。

## 契约矩阵 { #the-contract-matrix }

`indexSuffix` 确定索引名称；是否创建索引还取决于 `precreateResource`、`indexConfig` 和 `seed`。acquire 按下表处理各组合，不支持的组合返回 `400`，不会忽略字段：

| # | `precreateResource` | `indexSuffix` | `indexConfig` | `seed` | acquire 行为 | 返回的 `resourceName` |
| --- | --- | --- | --- | --- | --- | --- |
| 1 | `null` | 有 | 有 | 任意 | 建，带 `indexConfig`（不存在才建） | `kg-<hex>-<suffix>` |
| 2 | `null` | 有 | 无 | 空 | **不建**（要裸索引须显式 `true`） | `kg-<hex>-<suffix>`（命名锚点） |
| 3 | `null` | 无 | 无 | 无 | **不建**（纯命名空间） | `kg-<hex>-`（前缀本身，含尾连字符） |
| 4 | `true` | 有 | 有 | 任意 | 建，带 `indexConfig`（不存在才建） | `kg-<hex>-<suffix>` |
| 5 | `true` | 有 | 无 | 任意 | 建**裸索引**（见[注意事项](#notes)） | `kg-<hex>-<suffix>` |
| 6 | `true` | 无 | — | — | **400**（不能建无名资源） | — |
| 7 | `false` | 有 | 任意 | 空/有 | `false` 只压制裸建：给了 `indexConfig` 或非空 `seed` 时索引照样建（不存在才建），与行 1/4 相同；两者都没有才**不建** | `kg-<hex>-<suffix>`（命名锚点） |
| 8 | `false` | 无 | 无 | 无 | **不建**（纯命名空间） | `kg-<hex>-` |
| 9 | 任意 | 无 | 有 | — | **400**（结构属于具名索引） | — |
| 10 | 任意 | 无 | — | 非空 | **400**（种子属于具名索引） | — |

每个合法组合都会创建用户和角色。角色按 `kg-<组hex>-*` 授权，与具体索引是否已创建无关。

即使 acquire 没有创建索引（行 2、3、7、8），你仍可以继续操作这个 slot：

- **provision**——seed 非空时先创建不存在的索引（使用 `indexConfig`，未提供时用默认配置），再写入文档并执行 refresh；seed 为空时不操作。
- **snapshot**——索引不存在时产出空快照（正常引用、零文档、不报错）。
- **restore**——有后缀时删除索引并**按快照的映射与设置**重建，再写入文档；无后缀时是 no-op——kailash 没有属主索引可恢复。
- **release**——按 `resourceName` 精确名删索引（幂等）。纯命名空间 slot 的名字是裸前缀，不会选中某个具体索引；但**组内最后一个 slot 释放时**，kailash 会删除所有匹配 `kg-<组hex>-*` 的索引，包括你自己在前缀下建的索引，并删除共享 user、role 和组模板。

## seed 字段 { #seed-fields }

`EsSeedSpec`——`seed` 对象：

| 字段 | 类型 | 必填 | 默认 | 含义 |
| --- | --- | --- | --- | --- |
| `seedDocs` | object[] | 否 | `[]` | provision 时写入索引的文档（任意字段 map），完成后执行一次 refresh。 |

## 凭证与连接

acquire 响应里有：

- `resourceName`——全索引名 `kg-a1b2c3d4-docs`，纯命名空间 slot 则是裸前缀 `kg-a1b2c3d4-`。
- `connection`——结构化连接字段：`scheme: http` + `host`/`port`（集群地址）。客户端用不了现成 URL 时从这里取字段。
- `urls`——`http`：集群基址——本类别唯一的键，没有带密变体（ES 客户端的凭证走 basic auth 参数，不进 URL）：

  ```text
  http://<your-host>:49200
  ```
- `credentials`——slot 用户的 `username` + `password`。自动派生的独立 slot 使用 `ku_<8hex>` 和生成的密码，角色名是 `kr_<8hex>`，索引前缀是 `kg-<8hex>-*`，同一个 hex 会出现在三处。共享组则使用你指定的组 username（例如 `alice`），角色名是 `kr_alice`，索引前缀使用组独立的 hex（`kg-deadbeef-*`）；这个 hex 不在用户名或角色名里。
- `status`、`expiresAt`——常规的 slot 账目字段。

用 basic auth 走普通 HTTP 连 `urls.http` 即可。

## 最小例子

先试一个有明确字段映射的索引，再写入一篇文档。两步都成功后返回 `PROVISIONED`：

调用 Kailash API 的 curl 示例需要 `curl` 和 `jq`。把 `<user>` 和 `<password>` 换成你的 Kailash 账号信息。token 有效 12 小时；到期后重新登录。

```bash
TOKEN=$(curl -sS -X POST http://<your-host>:48080/api/auth/login \
  -H 'Content-Type: application/json' \
  -d '{"username":"<user>","password":"<password>"}' | jq -r .token)

curl -sS -H "Authorization: Bearer $TOKEN" -X POST http://<your-host>:48080/api/slots \
  -H 'Content-Type: application/json' \
  --data @- <<'JSON'
{"spec":{"category":"elasticsearch","indexSuffix":"docs","callerApp":"my-suite","callerRun":"run-001","timeoutSeconds":900,
 "indexConfig":{"mappings":{"properties":{"title":{"type":"text"},"status":{"type":"keyword"}}}},
 "seed":{"seedDocs":[{"title":"hello kailash","status":"PUBLISHED"}]}}}
JSON
```

响应 `200`（值有省略）：

```json
{
  "slotId": "slot-V1StGXR8-Z5jdHi6B-myT",
  "category": "elasticsearch",
  "resourceName": "kg-a1b2c3d4-docs",
  "connection": {
    "category": "elasticsearch", "scheme": "http",
    "host": "<your-host>", "port": 49200
  },
  "urls": { "http": "http://<your-host>:49200" },
  "credentials": { "username": "ku_a1b2c3d4", "password": "..." },
  "status": "PROVISIONED",
  "expiresAt": "2027-01-01T12:15:00Z"
}
```

用 slot 凭证检索：

```bash
curl -sS -u ku_a1b2c3d4:<password> \
  'http://<your-host>:49200/kg-a1b2c3d4-docs/_search?q=status:PUBLISHED'
```

纯命名空间 slot（前缀下的索引以后自己建）：

```json
{"spec":{"category":"elasticsearch","precreateResource":false,"callerApp":"my-suite","callerRun":"run-002","timeoutSeconds":900}}
```

## 注意事项 { #notes }

- **无显式映射时的行为**（矩阵行 5，以及 provision 在没有 `indexConfig` 时创建索引并写入 seed 的情况）：裸索引用动态映射，字段类型由写入的第一篇文档猜定——`status` 会被映成 `text`，此后 `term status=PUBLISHED` 过滤对分词后的小写 token 永不命中：**检索静默返回空，没有任何报错**。需要自定结构就带上 `indexConfig`；只需要命名空间就用无后缀形态或显式 `precreateResource: false`。
- **声明式模板**：index template 由 kailash 代装，不再由你自装。在 `templates` 里声明（见 spec 字段表），kailash 逐项校验（name 白名单、`index_patterns` 锁组前缀、body 是 JSON）后在 acquire/provision 时用 **admin 连接**安装——`PUT /_index_template/kg-<8hex>-<name>`。slot user **零集群权限**：拿 slot 凭证直装模板是 `403`，因为 ES 无法把 `manage_index_templates` 按模板名收窄。凭证组归零时，组前缀下已装的模板自动清扫（出界残余跳过并留 warn）。组 hex 是 acquire 时随机派生的，`body` 里任意位置都可以写字面量占位符 `{GROUP_PREFIX}`——kailash 在校验前把它替换成真实组前缀再安装，于是你在还不知道 hex 时也能声明命中本组的模板（不含占位符时则必须字面以 `kg-<8hex>-` 开头）。
- **从 `templatePrivilege` 迁移**：该开关已删除。之前用 `templatePrivilege: true` 拿 slot 凭证自装模板的代码升级后会 `403`——改用 `templates` 声明（组前缀处可写 `{GROUP_PREFIX}` 占位符，不用等随机 hex 出来）。
- **快照**抓索引的文档（payload 自包含，结构也随快照走）——不含凭证。索引不存在时快照为空。文档经 PIT（point-in-time）视图 + `search_after` 翻页导出，任意文档数都全量导出。payload 上限 `kailash.plugin.elasticsearch.snapshot-max-bytes`（缺省 512 MB）——超限快照直接报错拒绝，不做静默截断。恢复——同 slot 回滚与跨 slot 分发一样——**按快照自己的映射与设置**重建索引（会被集群拒绝的 ES 内部设置项已滤除）；修复前建索引请求总是因这些设置项失败、失败又被忽略，索引落成动态映射加默认设置——keyword 字段悄悄变 `text`、聚合返回 400、副本数丢失。现在建索引失败会让 restore 带着明确报错失败。restore 不从 payload 重建 alias（alias 归消费方管，不属快照面）。见[快照](../concepts/snapshots.zh.md)。
- 撞名扫描只在后缀非空时执行：同组两个 slot 用同一个后缀会撞出 `400`；纯命名空间 slot 没有名字可撞。
