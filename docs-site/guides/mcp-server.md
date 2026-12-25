---
tags: [guide]
---

# MCP Server

Connect your AI agent to Kailash's MCP endpoint to let it acquire resources,
inspect them, and clean up. It provides 16 common resource-management tools over
Streamable HTTP, usable by clients such as ZCode, Claude, and Codex that support
that transport. It doesn't replace every REST endpoint.

Give the agent the bundled [Kailash skill](https://github.com/billgone/kailash/blob/master/skills/kailash/SKILL.md)
for tool descriptions and operating steps. The protocol is documented at
[MCP (Model Context Protocol)](https://modelcontextprotocol.io).

## Connect

- **URL**: `http://<kailash-host>:<port>/api/mcp` (e.g. `http://127.0.0.1:48080/api/mcp` for a
  local stack)
- **Auth**: a Bearer token obtained from `POST /api/auth/login`. Tools run as
  you, with the same ownership checks. HTTP Basic is disabled by default; do not
  configure MCP with Basic.
- **Accept**: every request must carry `Accept: application/json, text/event-stream` (the MCP
  streamable-HTTP spec requires it; mainstream clients send it by default)

Request a token with `curl` and `jq` (both are required). Replace `<user>` and
`<password>` with your Kailash account credentials:

```bash
TOKEN=$(curl -sS -X POST http://<kailash-host>:<port>/api/auth/login \
  -H 'Content-Type: application/json' \
  -d '{"username":"<user>","password":"<password>"}' | jq -r .token)
```

Set the URL and authentication header in your client's MCP configuration. The
surrounding configuration format depends on your client; the header shape is:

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

The token is valid on the server for **12 hours**. After it expires, MCP calls
return `401`: log in again and update the configuration with the new token. Do
not treat this token as a long-lived credential.

## Stateless by design

The MCP endpoint keeps **no server-side session state**:

| Aspect | Behavior |
|---|---|
| `Mcp-Session-Id` | never issued, never validated — a stale header (e.g. from before a restart) is simply ignored |
| kailash restart | no server-side MCP session needs restoration; clients must still handle connection interruptions |
| `initialize` | idempotent — every call returns the full result |
| `GET /api/mcp` (server-push stream) | `405` — kailash never pushes server-initiated messages |
| `DELETE /api/mcp` (session close) | `405` — there is no session to close |
| `logging/setLevel` | not supported (was a per-session capability kailash never exposed) |

Each tool call authenticates independently, without relying on a previous
handshake. You don't need to save or restore a server-side MCP session.

## Tools

The tools correspond to these REST resource operations, not every endpoint: discovery (`list_categories`,
`describe_category`), slot lifecycle (`acquire_slot`, `release_slot`, `provision_slot`,
`snapshot_slot`, `restore_snapshot`, `delete_snapshot`), and read-only queries (`list_slots`, `get_slot_health`,
`get_slot_logs`, `get_slot_stats`, `list_snapshots`, `get_slot_history`,
`search_audit_events`, `list_instances`). Call `describe_category` first when unsure how to
acquire a category — it returns the spec field list and a copy-paste acquire example.

Tool-level errors come back as `isError: true` results with an `ERROR <code> (<messageKey>):
<message>` text payload — the same error codes as the REST API.

`acquire_slot` takes: `category` and `timeoutSeconds` (both required),
`specJson` (category-specific fields only — unknown fields are rejected with
`400 SYS-3007` and the message names the field), `callerRun`, `whenFull`
(`FAIL_FAST`/`WAIT`), `snapshotId` (template flow), and `idempotencyKey`
(optional) — set the key when a timed-out acquire may be retried: resending
the same key with an unchanged spec returns the existing slot instead of
creating a second one, and the key frees up once the slot is released. The
key is a top-level tool argument, never a field inside `specJson` — a key
placed there is rejected with `400 SYS-3007`. See
[Idempotent acquire](../concepts/slots-lifecycle.md#idempotent-acquire).

## Troubleshooting

- **401 on every call**: check whether the Bearer token has expired (12-hour
  lifetime) or was revoked with logout. If so, log in again and update the
  `Authorization` header in the MCP configuration; also verify that the header
  contains `Bearer <token>`.
- **400 mentioning "Accept"**: send both `application/json` and `text/event-stream`.
- **All tools unreachable**: check the URL, port, and network, then request
  `GET /actuator/health` to check the service.
- **"Session not found"**: this endpoint stores no MCP sessions. Check whether the error
  comes from the client, a proxy, or another service rather than assuming Kailash is down.
