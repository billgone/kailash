---
tags: [category]
---

# Chrome

要跑浏览器测试，先申请 `chrome` slot，再让 Playwright 等客户端连接返回的 CDP relay。
acquire 通过 CDP（Chrome DevTools Protocol）调用 `Target.createBrowserContext`，
创建独立 context；里面还没有页面，连接后由你新建。relay 负责认证和过滤命令，
客户端不能直接访问其他 slot 的 context。

自带 Compose 栈默认使用 agent 内嵌 relay（宿主口 `48082`）。也可部署独立的
`kailash-cdp-relay`，让已建立的连接不随控制面重启断开。

## spec 字段

`ChromeSlotSpec` 只有一个 category 专属字段：

| 字段 | 类型 | 必填 | 默认 | 含义 |
| --- | --- | --- | --- | --- |
| `proxyPort` | integer | 否 | `null` | 这个浏览器 context 的 SOCKS5 代理端口——经 kailash 隧道的 per-context 出口。非空时 driver 把 `socks5://<tunnel-host>:<proxyPort>` 传给 `Target.createBrowserContext`；host 部分是部署侧配置（`kailash.plugin.chrome.tunnel-host`），不由你携带。`null` 表示**不配置代理**，不保证能直连。自带 `internal: true` 隔离栈里，不传 `proxyPort` 不能访问外部 HTTP；自定义部署只有显式给 Chrome 接入可出外网的网络，才可直连。校验范围 1–65535，越界 `400`。放行走按租户白名单（fail-closed）：chrome 实例必须申报 `proxy-port-allowlist` attribute（JSON map：租户 ID → 允许的端口数组，`"*"` 是无租户/平台级 slot 的键）；你的 slot 租户没在列、或端口不在该租户的数组里——乃至实例压根没申报这个 attribute——一律 `400 kailash.slot.spec_field_invalid`。 |

再填上公共必填字段 `callerApp`、`callerRun`、`timeoutSeconds`，请求就具备基本信息了。
它们的说明在 [spec 与凭证](../concepts/specs-credentials.zh.md)。Chrome 不接受下面这些资源类型选项：

- `requestedCredentials`——**不支持**：任何非 null 值直接 `400`。浏览器 context 没有凭证语义，不存在共享模型。
- `precreateResource`——**不支持**：浏览器 context 就是 slot 本体（acquire 就是 `Target.createBrowserContext`——没有 context 就没有这个 slot），不存在「先不建」的形态；任何非 null 值（`true` 或 `false`）都是 `400`。只有缺省（`null`）被接受。
- `version`——driver 没有声明任何版本模式，所以 `version` 必须是 `null`；传任何值都是 `400`。

也没有 `seed`：`ChromeSlotSpec` 不带 seed 字段——浏览器 context 不接受初始化数据。（非空 seed 到达 driver 即契约违规，直接失败。）

## 凭证与连接

acquire 响应里有：

- `resourceName`——chrome 分配的浏览器 contextId（32 个十六进制字符）。
- `connection`——结构化连接字段：`scheme`（`http`/`https`）、`host`/`port`（**为该 slot 服务的 CDP relay**，不是 chrome 自己的端口；基址是 agent 侧配置——`KAILASH_AGENT_PUBLIC_BASE_URL`，参考栈统一配成 `http://${KAILASH_PUBLIC_HOST}:${KAILASH_AGENT_RELAY_PORT}`——发布宿主端口 full 为 `48082`、standard 为 `12082`，chrome 实例的 `public_base_url` 属性可逐实例覆盖——把它配成消费方实际能拨的宿主地址和端口）、`path`（`/api/slots/<slotId>/cdp`，两条 url 键都完整携带）。
- `urls`——同一 authority + path 上的两个键：`ws`（WebSocket CDP 端点——主流客户端用这个）和 `http`（调试与 HTTP 发现用——Playwright/Puppeteer/chromedp 的 HTTP 自动发现与 relay 的路径不兼容）：

  ```text
  ws://<your-host>:48082/api/slots/slot-V1StGXR8-Z5jdHi6B-myT/cdp
  ```
- `credentials`——`null`。CDP 没有凭证语义；认证改在 relay 上做，用你的 kailash 账号（见下）。
- `status`、`expiresAt`——常规的 slot 账目字段。

连接分两步：

1. **用你的 kailash 账号认证**——先调 `POST /api/auth/login` 传入用户名和密码，再把返回的
   token 放进 WebSocket 握手的 `Authorization` 头，形态为 `Bearer <token>`。
   不能设置请求头的客户端可以改用 `?token=<token>` 查询参数。
2. **通过 CDP 操作浏览器**——relay 改写并过滤命令与事件，将客户端访问限制在该 slot 的浏览器 context 内。

relay 还在同一路径下代理 chrome 的 HTTP 发现端点（如 `GET {urls.http}/json/list`），所以先探测这些端点的工具链照常工作。

## 网络访问与 `proxyPort`

能连上 CDP，不代表浏览器能打开你的应用。页面请求和 relay 连接走不同路径。
自带 Compose 栈的 Chrome 只接 `internal: true` 网络，不能直接访问外部 HTTP，也不能
通过控制面的服务名网络访问应用。给 slot 配 `proxyPort`，按[隧道指南](../guides/chrome-tunnel.zh.md)
让请求从你的宿主机发出；这样也能访问 `http://127.0.0.1:48080` 等宿主发布端口。

不传 `proxyPort` 或设为 `null` 表示不配置代理，不代表一定能直连：隔离栈里直接访问外部
HTTP 会失败。要直连，自定义部署必须显式给 Chrome 接入可出外网的网络。

## 最小例子

调用 Kailash API 的 curl 示例需要 `curl` 和 `jq`。把 `<user>` 和 `<password>` 换成你的 Kailash 账号信息。token 有效 12 小时；到期后重新登录。

```bash
export TOKEN=$(curl -sS -X POST http://<your-host>:48080/api/auth/login \
  -H 'Content-Type: application/json' \
  -d '{"username":"<user>","password":"<password>"}' | jq -r .token)

curl -sS -H "Authorization: Bearer $TOKEN" -X POST http://<your-host>:48080/api/slots \
  -H 'Content-Type: application/json' \
  --data @- <<'JSON'
{"spec":{"category":"chrome","proxyPort":1080,"callerApp":"my-suite","callerRun":"run-001","timeoutSeconds":900}}
JSON
```

响应 `200`（值有省略）：

```json
{
  "slotId": "slot-V1StGXR8-Z5jdHi6B-myT",
  "category": "chrome",
  "resourceName": "A1B2C3D4E5F60718293A4B5C6D7E8F90",
  "connection": {
    "category": "chrome", "scheme": "http",
    "host": "<your-host>", "port": 48082,
    "path": "/api/slots/slot-V1StGXR8-Z5jdHi6B-myT/cdp"
  },
  "urls": {
    "http": "http://<your-host>:48082/api/slots/slot-V1StGXR8-Z5jdHi6B-myT/cdp",
    "ws": "ws://<your-host>:48082/api/slots/slot-V1StGXR8-Z5jdHi6B-myT/cdp"
  },
  "credentials": null,
  "status": "ALLOCATED",
  "expiresAt": "2027-01-01T12:15:00Z"
}
```

用任意支持 CDP 的客户端连 `urls.ws`——比如 Playwright。上面的登录命令导出了
`TOKEN`，供这个 Python 示例读取：

```python
import os
from playwright.sync_api import sync_playwright

ws_url = slot.urls["ws"]
token = os.environ["TOKEN"]

with sync_playwright() as p:
    browser = p.chromium.connect_over_cdp(
        ws_url, headers={"Authorization": f"Bearer {token}"}
    )
    context = browser.contexts[0]  # 你的 slot 的浏览器 context
    page = context.new_page()      # acquire 只建 context，不建页面
    page.goto("http://127.0.0.1:<your-app-port>")  # 由隧道 client 拨号
    print(page.title())
```

用完释放——浏览器 context 连同其中的全部页面一起销毁：

```bash
curl -sS -H "Authorization: Bearer $TOKEN" -X DELETE \
  'http://<your-host>:48080/api/slots/slot-V1StGXR8-Z5jdHi6B-myT'
```

## 注意事项 { #notes }

- **当前 Chrome 插件不支持快照和日志**。对 chrome slot 调快照、restore 端点会失败，返回 `501 SLOT-1020`（driver 抛 `UnsupportedOperationException`，由 engine 转译；acquire-with-snapshot 路径为 `kailash.snapshot.template_distribution_unsupported`）。日志端点返回 `501 SLOT-1023`（`kailash.slot.probe_logs_unsupported`）——同款转译，独立错误码。
- **chrome 重启会清空所有 context。** 浏览器 context 存在 chrome 内存里，实例重启后 slot 账目还在，但探测为 `DOWN`（context 已没了）。release 照常可用——deprovision 遇到「context 不存在」族错误视为目标态已达成。
- **`proxyPort` 是隧道钩子**：设了它，这个 context 的流量就经 kailash 隧道的 SOCKS5 出口出去——共享无头 chrome 正是靠这个访问你自己机器上的服务，loopback 也不例外（driver 强制 loopback 走代理）。不设它就是不配置代理；自带隔离栈没有直连外网的路由。端到端搭建见 Guides 章的 chrome 隧道指南。放行按租户白名单：实例申报的 `proxy-port-allowlist` attribute 决定哪个租户能用哪些端口（fail-closed——实例没申报就一个 `proxyPort` 都不收），你的租户和端口都在列才可用。
- **客户端侧注入代理被拦住**：relay 会拦截来自你客户端的 `Target.createBrowserContext`，所以 per-context 代理只能经 spec 字段进——不能绕过 relay 直接让 chrome 建。
- **CDP 命令面是白名单**：relay 只放行页面自动化域（`Page.`、`Runtime.`、`Network.`、`DOM.`、`CSS.`、`Log.`、`Performance.`、`Emulation.`、`Input.`、`Accessibility.`、`Storage.`、`Database.`、`IndexedDB.`、`ServiceWorker.`、`Fetch.`、`Tracing.`、`Profiler.`、`HeapProfiler.`、`Schema.`、`SystemInfo.`）、六个点名的浏览器级命令（`Browser.getVersion`、`Browser.getWindowForTarget`、`Browser.getWindowBounds`、`Browser.setWindowBounds`、`Browser.setContentsSizes`、`Browser.setDownloadBehavior`）、隔离模型合成或闸控的 target/context 管理命令（`Target.setAutoAttach`/`createTarget`/`createBrowserContext`/`getBrowserContexts`/`disposeBrowserContext`/`closeTarget`/`attachToTarget`/`getTargetInfo`/`getTargets`/`setDiscoverTargets`、`WebMCP.enable`）——其余全部拒绝。漏带 `browserContextId` 的 context 类命令（如 `Browser.grantPermissions`、`Storage` 的 cookie 三件）由 relay 注入本 slot 的 contextId 后按该路径放行。白名单之外的任何方法（如 `Browser.crash`、`Target.exposeDevToolsProtocol`）都会收到 `CDP method <m> is not allowed on a slot bridge` 错误。`Target.createTarget` 另有 `url` scheme 校验：缺省、`http://`、`https://`、`about:` 开头放行；其余 scheme（`file:`、`javascript:`、`chrome:`、`blob:`、`data:` 等）一律拒绝。
- **默认关闭**：产品出厂时 chrome 是 disabled（`kailash.plugin.chrome.enabled` 缺省 `false`）；仓库自带的参考 Compose 栈在编排层显式开启了它。你自己的部署里，可部署时用配置开启（`kailash.plugin.chrome.enabled=true`），或运行期热切换 `POST /api/categories/chrome/enable`（ROOT 权限——见[认证与归属](../concepts/auth-ownership.zh.md)）；disabled 时 acquire 报 `400 SLOT-1008`（`CATEGORY_DISABLED`）。
- **容量**：单实例并发 context 上限缺省 50（driver 护栏 `kailash.plugin.chrome.max-capacity`）；full 与 standard 参考栈申报的 `chrome-1` 容量为 **40**。chrome 实例申报不需要 admin 凭证——CDP 发现端点是匿名可达的。
- **每 slot 的 relay 连接上限**：`kailash.cdp-relay.max-connections-per-slot` 缺省 **4**，且必须 ≥1。已建立的桥和已认证但仍在连上游的握手都占名额。名额满时 WebSocket 握手返回 **429**；关闭桥或上游建连失败会释放名额。无效 WebSocket 升级请求在占名额前拒绝：非 `GET` → 405；`Upgrade` 不是单一 `websocket` 值、`Connection` 不是恰为 `Upgrade` 或 `upgrade`、或 `Sec-WebSocket-Key` 非法 → 400；`Sec-WebSocket-Version` 缺失或不支持 → 426。
