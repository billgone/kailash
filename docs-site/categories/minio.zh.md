---
tags: [category]
---

# MinIO

测试上传、下载或对象元数据时，申请一个 `minio` slot 就能使用共享实例上的一个桶。
acquire 返回 access key / secret key（AK/SK）；权限按凭证组而不是单个 slot 划分。
组的 canned policy（命名权限策略）逐个列出桶的资源标识 ARN，不使用桶名通配符。
所以需要几个桶共用登录信息时，申请多个 slot 并使用同一凭证组即可。

## spec 字段

`MinioSlotSpec` 的 category 专属字段：

| 字段 | 类型 | 必填 | 默认 | 含义 |
| --- | --- | --- | --- | --- |
| `bucket` | string | 是 | — | 桶名后缀；全桶名为 `kg-<组hex>-<bucket>`（`<组hex>` = 该凭证组随机派生的 8 个十六进制字符）。构造即校验：只允许小写字母/数字/连字符，长度 1–51（`kg-<8hex>-` 前缀占掉 S3 63 字符上限里的 12 个），不以连字符开头/结尾。 |
| `seed` | object | 否 | `null` | provision 时写入本 slot 桶的初始化对象，见下方 [seed 字段](#seed-fields)。 |

基类 spec 字段同样适用：`callerApp`、`callerRun`、`timeoutSeconds` 是所有 category 必填；可选的引擎级字段 `requestedCredentials`、`precreateResource`、`version` 的通用语义见 [spec 与凭证](../concepts/specs-credentials.zh.md)。这三个字段在 MinIO 下的具体行为：

- `requestedCredentials`——支持。同一凭证组的 slot 共享一对 AK/SK（你指定的组 username，或新组的 `ku-<8hex>`）、一个 canned policy（`kp-<8hex>`）和一个桶名前缀（`kg-<8hex>-`）。acquire 和非末位 release 会在仍有剩余桶时把 policy 重写成组内当前桶的枚举清单；没有剩余桶时保留旧 policy，直到末位 release 随共享账号一起删除。**多桶拓扑 = 同一 `requestedCredentials` 多次 acquire。** 组 username 在实例上已存在（外来账号）时 `400` 拒掉。
- `precreateResource`——缺省（`null`）= **不建桶**：acquire 只交付凭证，桶由你的应用自建（或 provision 时补建，见下）。显式 `true` 在 acquire 时建桶；显式 `false` 与缺省同义。provision 加载 seed 时 遇到桶不存在会先幂等补建。
- `version`——driver 没有声明任何版本模式，`version` 必须为 `null`，传值即 `400`。

## seed 字段 { #seed-fields }

`MinioSeedSpec`——`seed` 对象。entries 全部写入本 slot 的唯一桶，所以 entry 不带桶名字段：

| 字段 | 类型 | 必填 | 默认 | 含义 |
| --- | --- | --- | --- | --- |
| `entries` | object[] | 否 | `[]` | provision 时按顺序写入桶中的对象。 |

entry 形态：

| 字段 | 类型 | 必填 | 默认 | 含义 |
| --- | --- | --- | --- | --- |
| `objectKey` | string | 是 | — | 对象 key。null 或空串被 `400` 拒掉。 |
| `content` | string（base64） | 是 | — | 对象内容字节。JSON 里是 **base64 字符串**（DTO 字段是字节数组）；如 `aGVsbG8=` 表示 `hello`。null 被 `400` 拒掉。 |
| `contentType` | string | 否 | `null` | 对象 content type；`null` 时用 client 库默认值（`application/octet-stream`）。 |

seed 写入使用 **slot 的组凭证**：policy 允许访问组内桶的 `s3:*`，对象写入不使用 admin 凭证。
第一方 driver 的裸 acquire 准备组凭证，并在 `precreateResource=true` 时创建桶；引擎写回并持久化真实的
`resourceName`、凭证和连接信息后，才单独调用 provision 写入 seed，最后将 slot 置为 `PROVISIONED`。

独立 provision 失败时，引擎先尝试 deprovision：清理成功则资源拆净，清理失败可能留下残骸；
两种情况都会把 slot 标为 `FAILED`。之后调用 release 会幂等重试资源清理并删除记录。如果是
acquire 请求中的 seed 导致失败，引擎先在事务外 deprovision；清理成功后才用短事务删除 slot
行并清空凭证组，deprovision 失败则保留 slot 行与组行给 sweeper。

## 凭证与连接

acquire 响应里有：

- `resourceName`——全桶名，如 `kg-a1b2c3d4-main`。
- `connection`——结构化连接字段：`scheme: http` + `host`/`port`（S3 API 地址）。minio-py/minio-js 不收完整 URL——host、port 从这里取，桶名（`resourceName`）单独传。
- `urls`——`http`：实例基址——本类别唯一的键，没有带密变体（S3 客户端的 AK/SK 走参数，不进 URL）：

  ```text
  http://<your-host>:49000
  ```
- `credentials`——`username` + `password` 即组的 access key / secret key（独立 slot 是 `ku-<8hex>`，组内 slot 是你的组 username）。绝不是实例 root 账号。
- `status`、`expiresAt`——常规的 slot 账目字段。

用你的 S3 client 配置这对 AK/SK。记得启用 **path-style 寻址**（如 `forcePathStyle: true`），
否则 client 会把桶名拼进主机名。下面用 `mc` 检查连接和桶内容：

```bash
mc alias set slot http://<your-host>:49000 <accessKey> <secretKey>
mc ls slot/kg-a1b2c3d4-main
```

## 最小例子

试着创建一个桶，并放入一个文本对象。acquire 成功时，slot 已是 `PROVISIONED`：

调用 Kailash API 的 curl 示例需要 `curl` 和 `jq`。把 `<user>` 和 `<password>` 换成你的 Kailash 账号信息。token 有效 12 小时；到期后重新登录。

```bash
TOKEN=$(curl -sS -X POST http://<your-host>:48080/api/auth/login \
  -H 'Content-Type: application/json' \
  -d '{"username":"<user>","password":"<password>"}' | jq -r .token)

curl -sS -H "Authorization: Bearer $TOKEN" -X POST http://<your-host>:48080/api/slots \
  -H 'Content-Type: application/json' \
  --data @- <<'JSON'
{"spec":{"category":"minio","bucket":"main","callerApp":"my-suite","callerRun":"run-001","timeoutSeconds":900,
 "precreateResource":true,
 "seed":{"entries":[{"objectKey":"seed/hello.txt","content":"aGVsbG8=","contentType":"text/plain"}]}}}
JSON
```

响应 `200`（值有省略）：

```json
{
  "slotId": "slot-V1StGXR8-Z5jdHi6B-myT",
  "category": "minio",
  "resourceName": "kg-a1b2c3d4-main",
  "connection": {
    "category": "minio", "scheme": "http",
    "host": "<your-host>", "port": 49000
  },
  "urls": { "http": "http://<your-host>:49000" },
  "credentials": { "username": "ku-a1b2c3d4", "password": "..." },
  "status": "PROVISIONED",
  "expiresAt": "2027-01-01T12:15:00Z"
}
```

用完释放：

```bash
curl -sS -H "Authorization: Bearer $TOKEN" -X DELETE \
  'http://<your-host>:48080/api/slots/slot-V1StGXR8-Z5jdHi6B-myT'
```

## 注意事项 { #notes }

- **一个 slot 对应一个桶。** 如果应用需要五个桶共用登录信息，用相同
  `requestedCredentials` 申请五个 slot。每次申请或释放都会更新共享 policy 中的 ARN 清单。
- **不建桶也能正常过**：`precreateResource` 缺省下，桶一直没建的 slot 打快照得到的是**空快照**（正常 ref、零对象、不报错）。
- **快照保存当前版本的对象**：内容、content type、用户元数据（`x-amz-meta-*`）和标签。
  restore 先创建缺失的桶并清空内容，再恢复对象及其元数据。旧对象版本和桶配置
  （versioning/lifecycle/quota）不在快照中，桶配置仍由 acquire/spec 管理。
  想复制到新桶，在 acquire 中传 `snapshotId`；新桶本来就是空的，清空步骤无需操作。
  同桶恢复与新桶分发用同一实现。`kailash.plugin.minio.snapshot-max-bytes` 默认限制
  payload 为 512 MB，包含元数据和标签；超过上限会失败，不会截断。见[快照](../concepts/snapshots.zh.md)。
- **release** 会清空并删除桶，再把组 policy 重写为不含该桶；组的最后一个 slot 释放时连组 user 和 policy 一起删——实例上不留任何东西。
- **容量**：单实例桶数上限缺省 100（driver 护栏 `kailash.plugin.minio.max-capacity`）。
