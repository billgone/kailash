---
tags: [category]
---

# Demo

只想试 slot 生命周期，或开始写自己的插件，不必先准备数据库容器。
`demo` 把字符串保存在 driver 进程内存里，没有网络资源和凭证，能演练 acquire、
provision、snapshot、restore 和 release。它也是 `SlotDriver` 各方法的最小实现示例；
插件开发时可以先从它的源码看起。

## spec 字段

`DemoSlotSpec` 的 category 专属字段：

| 字段 | 类型 | 必填 | 默认 | 含义 |
| --- | --- | --- | --- | --- |
| `label` | string | 否 | `null` | 随 spec 携带的自由标签。driver 不对它做任何动作——它的存在是为了示范「category 专属的透传字段」长什么样。 |
| `seed` | object | 否 | 空 | provision 时追加进 slot 内存列表的字符串条目，见下方 [seed 字段](#seed-fields)。 |

demo 也需要 `callerApp`、`callerRun` 和 `timeoutSeconds`，和其他资源一样记录测试来源
与有效时长。公共说明见 [spec 与凭证](../concepts/specs-credentials.zh.md)；以下选项在这里不支持：

- `requestedCredentials`——**不支持**：任何非 null 值直接 `400`。内存列表没有凭证，不存在共享模型。
- `precreateResource`——**不支持**：没有资源实体可建（「资源」就是内存里的几条 entry），所以任何非 null 值（`true` 或 `false`）都是 `400`。只有缺省（`null`）被接受。
- `version`——driver 没有声明任何版本模式，所以 `version` 必须是 `null`；传任何值都是 `400`。

## seed 字段 { #seed-fields }

`DemoSeedSpec`——`seed` 对象：

| 字段 | 类型 | 必填 | 默认 | 含义 |
| --- | --- | --- | --- | --- |
| `entries` | string[] | 否 | `[]` | 按顺序追加进 slot 内存列表的字符串条目。`null` 元素被拒，报错带下标。 |

## 凭证与连接

acquire 响应里有：

- `resourceName`——`demo-<slotId>`——占位名；没有真实资源可命名。
- `connection`——三个基础字段（`scheme`/`host`/`port`）全为 `null`——slot 背后没有网络资源。
- `urls`——空对象；没有东西可连。
- `credentials`——`null`。
- `status`、`expiresAt`——常规的 slot 账目字段；TTL 和超时清扫的行为与任何其他 category 完全一致。

这里不用另外连接数据库或消息服务，直接调用生命周期 API 即可：申请、加载 seed、
创建和恢复快照、探测，最后释放。

## 最小例子

给 slot 一个 label，再放入两个字符串。acquire 请求中的 seed 执行成功后，返回 `PROVISIONED`：

调用 Kailash API 的 curl 示例需要 `curl` 和 `jq`。把 `<user>` 和 `<password>` 换成你的 Kailash 账号信息。token 有效 12 小时；到期后重新登录。

```bash
TOKEN=$(curl -sS -X POST http://<your-host>:48080/api/auth/login \
  -H 'Content-Type: application/json' \
  -d '{"username":"<user>","password":"<password>"}' | jq -r .token)

curl -sS -H "Authorization: Bearer $TOKEN" -X POST http://<your-host>:48080/api/slots \
  -H 'Content-Type: application/json' \
  --data @- <<'JSON'
{"spec":{"category":"demo","label":"hello","callerApp":"my-suite","callerRun":"run-001","timeoutSeconds":900,
 "seed":{"entries":["alpha","beta"]}}}
JSON
```

响应 `200`（值有省略）：

```json
{
  "slotId": "slot-V1StGXR8-Z5jdHi6B-myT",
  "category": "demo",
  "resourceName": "demo-slot-V1StGXR8-Z5jdHi6B-myT",
  "connection": { "category": "demo", "scheme": null, "host": null, "port": null },
  "urls": {},
  "credentials": null,
  "status": "PROVISIONED",
  "expiresAt": "2027-01-01T12:15:00Z"
}
```

把生命周期走一遍——快照、restore、删除、释放：

```bash
# 抓当前 entries
curl -sS -H "Authorization: Bearer $TOKEN" -X POST \
  http://<your-host>:48080/api/slots/slot-V1StGXR8-Z5jdHi6B-myT/snapshot

# 把 entries 回滚到快照时刻
curl -sS -H "Authorization: Bearer $TOKEN" -X POST \
  http://<your-host>:48080/api/snapshots/snap-k7Fj3KcYx0mQ9pL2wN8aB/restore

# 删除快照（默认快照随源 slot 删除；要跨 release 保留须设 autoDeleteOnRelease:false）
curl -sS -H "Authorization: Bearer $TOKEN" -X DELETE \
  http://<your-host>:48080/api/snapshots/snap-k7Fj3KcYx0mQ9pL2wN8aB

# 释放 slot
curl -sS -H "Authorization: Bearer $TOKEN" -X DELETE \
  'http://<your-host>:48080/api/slots/slot-V1StGXR8-Z5jdHi6B-myT'
```

## 注意事项 { #notes }

- **instance-mode 是实际生效形态**（agent-only 拓扑）：一切 acquire 都落在已注册实例上，demo 也不例外——没有申报 demo 实例时 acquire 报 `503 SLOT-1010`。给 agent 侧 demo driver 开 `kailash.plugin.demo.instance-mode=true`，并在它的 `agent.yml` 里申报一个 demo 实例（full 参考栈申报 `demo-1`、`capacity: 1`——endpoint 只服务实例级 TCP 健康探测，背后没有容器）。配合 driver 的 `maxCapacity()=1` 语义，一台申报实例就是零容器的独占容量控制——这正是这个开关要验证的东西。
- **默认关闭**：产品出厂时 demo 是 disabled（`kailash.plugin.demo.enabled` 缺省 `false`）；仓库自带的参考 Compose 栈在编排层显式开启了它。你自己的部署里，可用配置开启（`kailash.plugin.demo.enabled=true`），或运行期热切换 `POST /api/categories/demo/enable`（ROOT 权限——见[认证与归属](../concepts/auth-ownership.zh.md)）；disabled 时 acquire 报 `400 SLOT-1008`（`CATEGORY_DISABLED`）。
- **数据和快照保存在 driver 进程内存中**：snapshot 将 entries 深拷贝到内存 map。分离式部署中 agent 重启会丢失它们；内嵌 agent 部署中 Kailash 进程重启会丢失它们。单独重启分离式控制面不会清空 agent 内存。restore 的引用已不在 driver 中时，返回 `400`（`snapshot does not exist`）。通用模型见[快照](../concepts/snapshots.zh.md)。
- **探测返回值**：slot 健康探测固定返回 `UP`，日志返回空页，统计返回当前条目数。
- **release 清空 entries**。重复清理会成功返回，TTL 回收也调用同样的清理操作。
