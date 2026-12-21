---
tags: [category]
---

# Hatchet

测试 Hatchet worker 时，让每次运行使用自己的租户，工作流和运行记录就不用混在一起。
申请 `hatchet` slot 会创建租户，返回租户范围的 API token、gRPC 地址和 REST 管理地址。
拿到 token 后，worker 像平常一样注册工作流定义；这部分由你的代码负责，不由 Kailash 管理。

## spec 字段

这个 category 不需要额外的 spec 字段：`{"category": "hatchet"}` 加公共必填字段即可。
也不接受 `seed`，因为工作流定义由 worker 注册。租户 slug `kailash-slot-<slotId>`
由服务端生成，你不需要也不能自行指定。

基类 spec 字段同样适用：`callerApp`、`callerRun`、`timeoutSeconds` 是所有 category 必填——见 [spec 与凭证](../concepts/specs-credentials.zh.md)。三个可选引擎级字段在本插件受限：

- `requestedCredentials`——**不支持**：任何非 null 值都 fail-fast 报 `400`。每个 hatchet slot 都是独立租户配独立 token，没有共享模型。
- `precreateResource`——acquire 恒建租户（`null` 和 `true` 等价——租户就是给应用直接消费的）；显式 `false` 被 `400` 拒掉。
- `version`——driver 没有声明任何版本模式，`version` 必须为 `null`，传值即 `400`。

## 凭证与连接

acquire 响应里有：

- `resourceName`——租户 UUID（不是 slug）。
- `connection`——结构化连接字段：`host`/`port`，`scheme` 恒为 `null`（裸 gRPC 地址没有 URL scheme），外加 `managementUrl`（REST 地址，如 `http://<your-host>:48888`；实例未配置管理地址时为 `null`）。REST 与 gRPC 地址分别读取，不从一个推算另一个。
- `urls`——`grpc`：裸 `host:port`——本类别唯一的键，没有带密变体（token 是凭证参数，不进 URL）：

  ```text
  <your-host>:47077
  ```
- `credentials`——只有 `token`（`username`/`password` 为 `null`）：acquire 时铸的租户范围 token。
- `status`、`expiresAt`——常规的 slot 账目字段。

两种接法：

- **worker 和 SDK client** 连 `urls.grpc`（gRPC）带 token——Hatchet 标准环境变量 `HATCHET_CLIENT_HOST_PORT` + `HATCHET_CLIENT_TOKEN` 就够。
- **REST 调用** 走 `connection.managementUrl`，带 `Authorization: Bearer <token>`。租户级端点的路径里带租户 id（`/api/v1/tenants/{tenant}/...`）——租户 id 就是 `resourceName`。

## 最小例子

调用 Kailash API 的 curl 示例需要 `curl` 和 `jq`。把 `<user>` 和 `<password>` 换成你的 Kailash 账号信息。token 有效 12 小时；到期后重新登录。

```bash
TOKEN=$(curl -sS -X POST http://<your-host>:48080/api/auth/login \
  -H 'Content-Type: application/json' \
  -d '{"username":"<user>","password":"<password>"}' | jq -r .token)

curl -sS -H "Authorization: Bearer $TOKEN" -X POST http://<your-host>:48080/api/slots \
  -H 'Content-Type: application/json' \
  --data @- <<'JSON'
{"spec":{"category":"hatchet","callerApp":"my-suite","callerRun":"run-001","timeoutSeconds":900}}
JSON
```

响应 `200`（值有省略）：

```json
{
  "slotId": "slot-V1StGXR8-Z5jdHi6B-myT",
  "category": "hatchet",
  "resourceName": "7f3d9c2e-1a2b-4c5d-8e9f-0a1b2c3d4e5f",
  "connection": {
    "category": "hatchet", "scheme": null,
    "host": "<your-host>", "port": 47077,
    "managementUrl": "http://<your-host>:48888"
  },
  "urls": { "grpc": "<your-host>:47077" },
  "credentials": { "token": "..." },
  "status": "ALLOCATED",
  "expiresAt": "2027-01-01T12:15:00Z"
}
```

配合任意 Hatchet SDK 使用：

```bash
export HATCHET_CLIENT_HOST_PORT='<your-host>:47077'
export HATCHET_CLIENT_TOKEN='<token>'
# 照常注册 worker、触发 workflow——全部落在你的租户里
```

用完释放——撤销 token 记录并软删租户，slug 立即释放：

```bash
curl -sS -H "Authorization: Bearer $TOKEN" -X DELETE \
  'http://<your-host>:48080/api/slots/slot-V1StGXR8-Z5jdHi6B-myT'
```

## 快照与恢复

要重置同一个租户，可以先创建快照。但它不是租户数据的副本：snapshot 只记录 cron、
scheduled run、rate limit 等命名实体的标识。restore 会取消尚未结束的 run，删除快照后
新建的实体，保留基线中的实体；run 历史只追加，不会回滚。通用用法见[快照](../concepts/snapshots.zh.md)。

Hatchet 快照只保存实体标识，不保存重建新租户所需的完整定义。因此当前**不支持模板分发**：acquire 携带 Hatchet `snapshotId` 时返回 `501 SLOT-1020`（`kailash.snapshot.template_distribution_unsupported`），不会创建一个缺少快照内容的新租户。

## 注意事项 { #notes }

- **deprovision 只有一条路径**：release 撤销该租户的 token 记录，再经引擎的 `DELETE /api/v1/tenants/{tenant}` API 软删租户——slug 立即释放可复用。物理数据由 reap job 在宽限期后清理。已签发的 JWT 在个别读端点可能仍可用，不能把 release 当作 token 立即失效。
- **在 acquire 阶段初始化调度**：创建租户后，acquire 会完成调度初始化。
- **容量**：单实例租户上限缺省 20（driver 护栏 `kailash.plugin.hatchet.max-capacity`）。
