---
tags: [guide]
---

# Web 界面

临时查看 slot、检查连接或手动申请资源，不用先写脚本。打开
`http://<your-host>:48080/` 就能使用随 Kailash 提供的管理界面，无需另行部署。
它通过 REST API 管理资源，页面使用 hash 路由的单页应用（SPA）。

## 登录 { #signing-in }

![登录页](../assets/images/ui-login.png)

用你的 kailash 账号用户名密码登录。每个页面右上角菜单里有语言切换、深色模式开关，
以及你的个人资料（改自己的昵称/密码）和退出登录。

管理界面面向 **USER 和 ROOT**，不是 AGENT 服务账号的使用入口。两种用户都可访问
**Slots**、**Snapshots** 和 **Instances**，其中 USER 只能查看自己租户的实例。
**Categories**、**Users** 和 **Audit** 是 ROOT 专属页面；USER 直接访问这些页面会被
重定向到 Slots。AGENT 能调用部分只读 API，不代表能使用管理界面。完整规则见
[认证与归属](../concepts/auth-ownership.zh.md)。

## Slots：登录后默认页 { #slots-the-landing-page }

![slot 列表](../assets/images/ui-slots.png)

登录后先看到你的 slot，ROOT 则能看全部。按 id、资源名或连接 URL 搜索，或用 category、
状态、owner、caller app、caller run 缩小列表。每行有 TTL 倒计时，并提供以下操作：

- **probe**——抽屉里看 slot 的健康、日志和统计；
- **provision**——给 `ALLOCATED` 状态的 slot 加载 seed（只在该状态下出现）；
- **snapshot**——把 slot 拍成快照（`FAILED` 状态不提供）；
- **credentials**——凭证弹窗：连接 URL（无密键——带密的 `Auth` 后缀键默认永不展示）、
  username、password，逐项可复制，密码默认打码、点开才显示；
- **history**——该 slot 的事件轨迹；
- **connectivity test**——跑该 slot 的健康检查并报告结果（连接成功，或失败详情）；
- **release**——带确认气泡；底层资源一并删除。

## 在浏览器里 acquire slot { #acquiring-a-slot-from-the-browser }

![acquire 弹窗](../assets/images/ui-acquire.png)

**+ Acquire Slot** 打开一个与 acquire API 对应的表单：`callerApp` 和 `callerRun`
（必填的审计归属）、category（只列出已启用的，且不含 `demo`）、category 专属字段（如 PostgreSQL 的
`schemaSuffix`、Elasticsearch 的 `indexSuffix`/`indexConfig`/`templates`）、`timeoutSeconds`
（1–3600 秒），以及高级字段——`precreateResource`、`version`、
`requestedCredentials` 和内联 JSON `seed`。校验（必填、JSON 合法性）在发送前就地
完成。

## 其他页面 { #the-other-pages }

- **实例页（Instances）**——实例池的只读视图：按 category 选单类，看每台已注册实例的
  已上报健康状态、`activeSlots`（有租约的数量）、容量与数值指标；展开行可查看探测详情。这个计数是
  “没有池资源引用的 slot 数 + 非 `READY` 的 PostgreSQL 池资源数”；`READY` 池资源不计数，
  其他 category 不读取池资源表。
- **Snapshots**——你的快照列表，带来源 slot 和时长；可以把快照 restore 回它的
  slot。删除不在 UI 里——用 `DELETE /api/snapshots/{id}`。默认基线快照会随源 slot
  释放自动删除；模板快照（`autoDeleteOnRelease: false`）不级联删除，需要显式清理（见
  [Seed 与快照](seeds-and-snapshots.zh.md)）。
- **Categories**（ROOT）——全部已注册 category，含启用状态、支持的版本和 sdk 版本；
  开关即热切换（有活跃 slot 的 category 禁用会被 `409` 拒掉）。
- **Users**（ROOT）——建用户（密码最少 8 位）、改任何人密码、删用户（名下有活跃
  slot 时 `409` 拒掉）、跳到某用户的 slot 列表。
- **Audit**（ROOT）——审计轨迹，事件列表 + 统计两个页签。

## 接下来 { #whats-next }

手动试通后，把同样的操作写进测试代码即可。[客户端](../clients/index.zh.md)章节有
各语言的调用示例，界面和代码使用相同的资源管理 API。
