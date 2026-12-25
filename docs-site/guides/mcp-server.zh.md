---
tags: [guide]
---

# MCP 服务端

想让 AI agent 自己申请资源、检查状态、用完清理，就把它接到 Kailash 的 MCP 端点。
这里提供 16 个常用资源管理工具，使用 Streamable HTTP；ZCode、Claude、Codex 等支持
这种传输的客户端都可调用。它不是全部 REST 端点的替代品。

把[内置 Kailash skill](https://github.com/billgone/kailash/blob/master/skills/kailash/SKILL.zh.md)
一起提供给 agent，它就有工具说明和操作步骤可参考。协议本身见 [MCP](https://modelcontextprotocol.io)。

## 连接 { #connect }

- **URL**：`http://<kailash-host>:<port>/api/mcp`（本地栈就是
  `http://127.0.0.1:48080/api/mcp`）
- **认证**：用 `POST /api/auth/login` 换来的 Bearer token。工具以你的身份执行，
  归属规则不变。HTTP Basic 缺省关闭；不要用 Basic 配置 MCP。
- **Accept**：每个请求都要带 `Accept: application/json, text/event-stream`（MCP
  streamable-HTTP 规范的要求；主流客户端默认就会带）

用 `curl` 和 `jq` 申请 token（两者都需要）。把 `<user>` 和 `<password>` 换成你的
Kailash 账号信息：

```bash
TOKEN=$(curl -sS -X POST http://<kailash-host>:<port>/api/auth/login \
  -H 'Content-Type: application/json' \
  -d '{"username":"<user>","password":"<password>"}' | jq -r .token)
```

在客户端 MCP 配置里填 URL 和认证头。具体配置文件格式按你的客户端文档填写；
认证头的形态如下：

```json
{
  "mcpServers": {
    "kailash": {
      "url": "http://<kailash-host>:<port>/api/mcp",
      "headers": { "Authorization": "Bearer <token>" }
    }
  }
}
```

token 在服务端有效 **12 小时**。过期后 MCP 调用返回 `401`：重新登录，并把配置里的
token 换成新值。不要把这种 token 当作长期凭证。

## 无会话设计 { #stateless-by-design }

MCP 端点在服务端**不保存任何会话状态**：

| 方面 | 行为 |
|---|---|
| `Mcp-Session-Id` | 从不签发、从不校验——过期的头（比如重启前留下的）直接被忽略 |
| kailash 重启 | 没有服务端 MCP 会话需要恢复；客户端仍需处理连接中断 |
| `initialize` | 幂等——每次调用都返回完整结果 |
| `GET /api/mcp`（服务端推送流） | `405`——kailash 从不推送服务端主动发起的消息 |
| `DELETE /api/mcp`（关闭会话） | `405`——没有会话可关 |
| `logging/setLevel` | 不支持（那是按会话生效的能力，kailash 从未暴露过） |

每次工具调用独立认证，不依赖之前的握手。你不需要保存或恢复服务端 MCP 会话。

## 工具 { #tools }

工具对应以下 REST 资源操作，不覆盖全部端点：发现类（`list_categories`、`describe_category`）、slot
生命周期（`acquire_slot`、`release_slot`、`provision_slot`、`snapshot_slot`、
`restore_snapshot`、`delete_snapshot`），以及只读查询（`list_slots`、`get_slot_health`、`get_slot_logs`、
`get_slot_stats`、`list_snapshots`、`get_slot_history`、`search_audit_events`、
`list_instances`）。不确定某个 category 怎么 acquire 时先调 `describe_category`——它
返回 spec 字段清单和一份可直接复制的 acquire 示例。

工具级错误以 `isError: true` 的结果返回，文本载荷形如 `ERROR <code> (<messageKey>):
<message>`——错误码与 REST API 相同。

`acquire_slot` 的参数：`category` 与 `timeoutSeconds`（都必填）、`specJson`
（只放 category 专属字段——未知字段会被 `400 SYS-3007` 拒绝且消息点名字段）、`callerRun`、
`whenFull`（`FAIL_FAST`/`WAIT`）、`snapshotId`（模板流程）、`idempotencyKey`
（可选）——只要超时后可能重试 acquire 就把键带上：同键 + 原样 spec 重发返回既有 slot
而不是建第二个，slot 释放后键随之释放可复用。键是工具的顶层参数，不是 `specJson`
里的字段——放进去会被 `400 SYS-3007` 拒绝。见[幂等 acquire](../concepts/slots-lifecycle.zh.md#idempotent-acquire)。

## 排障 { #troubleshooting }

- **每次调用都 401**：检查 Bearer token 是否已过期（有效期 12 小时），或是否已通过
  logout 吊销。这两种情况都要重新登录，并更新 MCP 配置里的 `Authorization` 头；
  同时确认头里的形态是 `Bearer <token>`。
- **400 提到 "Accept"**：客户端必须同时发送 `application/json` 和 `text/event-stream`。
- **所有工具都无法连接**：先检查 URL、端口和网络，再访问 `GET /actuator/health` 检查服务。
- **"Session not found"**：此端点不保存 MCP 会话。检查错误是否来自客户端、代理或其他服务，
  不要仅凭该消息判断 Kailash 已停止。
