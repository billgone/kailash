---
tags: [administration]
---

# 实例与开关

要把现有数据库接进 Kailash，或停发某一类资源，操作位置不一样：实例写在 agent 的
配置里，category 开关通过 API 修改。下面分别说明，也解释参考栈启动时谁负责建账号、
注册和检查就绪。实例怎么被选中，见[实例池与放置](../concepts/instances-placement.zh.md)。

## 栈启动申报：agent.yml + init 容器 { #stack-startup-registration-the-init-container }

本节描述**分离式形态**——`full`、`standard` 两套参考栈，数据面是独立的
`kailash-agent` 容器。这个形态下三个组件分摊这件事，缺一不可：

- **`kailash-agent`**（数据面）读自己的 `agent.yml`——agent 名下实例的声明式完整清单
  （name、category、endpoint、capacity、site、admin 凭证）——用它的 AGENT 账号连控制面，
  把整份清单以全量替换语义上报。这是**唯一**注册通道：没有实例注册 REST API、没有
  CLI。改清单 = 改 `agent.yml` + 重启 agent。
- **`kailash-init-accounts`**（一次性）只做账号建号，跑完即退：消费方用户（设了
  `KAILASH_CLIENT_PASSWORD` 才建；`KAILASH_CLIENT_USER` 覆盖默认用户名）、relay 的
  AGENT 账号、栈内 agent 的 AGENT 账号（`KAILASH_PUBLIC_AGENT_USERNAME` /
  `KAILASH_PUBLIC_AGENT_PASSWORD`）——这些操作均幂等。它在控制面健康后创建账号，
  并且必须先于 relay/agent 首次 login 完成（晚了会撞控制面登录限速器的锁定窗口）。
- **`kailash-init`**（一次性）负责 ops 建号（条件触发）与就绪门。`up` 期间跑完即退出：

  1. **ops 建号**（条件触发）——对声明了 `<P>_OPS_USERNAME` 的实例，用 superuser 凭证
     建该实例声明的最小权限 ops 账号（幂等）；没有任何实例声明时整段跳过。
  2. **就绪校验**——轮询 `GET /api/categories` 直到各 category 实例计数达到
     `KAILASH_EXPECTED_INSTANCES`（与 `agent.yml` 申报的清单同源维护；计数来自 agent 的
     register），并等独立 relay 健康。然后以退出码 0 退出。

运维语义：

- **退出码 0 = 全栈就绪。** 非零说明某个具体步骤失败——用 `docker logs kailash-init`
  排查（账号建号失败查 `docker logs kailash-init-accounts`）。
- 控制面健康后 agent 与 init 并行启动（账号已由 accounts 容器先行建好；agent 的首次
  login 若撞上账号缺失，会由 restart 重试）；init 的就绪门把「全部注册完」串行化给
  `docker wait kailash-init`。
- **重复 `up` 会重跑 init**——init 各步全幂等，重跑安全且秒级完成。agent 每次
  （重）连都重新注册；重注册 = upsert + 摘除不再申报的实例。
- 实例搬家或凭证轮换后：改 `agent.yml` 并重启 agent（走一轮 `down` / `up` 也行，与
  运维约定一致）。
- 建号/就绪逻辑装在 init 镜像里——要和 app、agent 镜像一起升（见
  [Compose 栈参考](compose-stack.zh.md)）。

## embedded 栈：进程内注册 { #embedded-stack-in-process-registration }

`deploy/embedded/` 不跑独立数据面容器。agent 内核直接装配进引擎所在 JVM
（`KAILASH_AGENT_EMBEDDED=true` + `KAILASH_AGENT_EMBEDDED_CONFIG=/agent/agent.yml`），
应用启动完成后在进程内注册自己的实例——`agent.yml` 的声明式 schema 与全量替换 upsert
语义不变，但没有独立 agent 进程、没有独立 CDP relay、没有反向隧道、也没有公共 agent
账号。因此：

- 两个 init 容器都带 `--no-relay`（`kailash-init-accounts` 另带 `--accounts-only`）：
  不建 relay 的 AGENT 账号，就绪门只轮询各 category 实例计数
  （`KAILASH_EXPECTED_INSTANCES: "postgresql=1"`）——没有 relay 健康检查；
- 内嵌 agent 归系统 PROVIDER 池、固定身份 `agent-embedded`；它的 `configs/agent.yml`
  不申报 `site`，租户经 PROVIDER 兜底使用它的实例；
- 本栈没有 ops 建号段（没有任何实例声明 ops 凭证）。

本页其余内容——改清单、enable/disable 热开关、摘除语义——行为完全一致，差别只在
agent 内核的宿主是谁。

## 外部实例：栈外的资源 { #external-instances-resources-outside-the-stack }

另一台机器上的数据库、托管 Elasticsearch，也可以使用同样的申报方式。
在能访问这些 endpoint 的位置运行 `kailash-agent`，用 `agent.yml` 列出实例，并连接到
你的控制面。一个环境使用一个 agent，下面是配置示例：

```yaml
# agent.yml（节选）——完整样例见 kailash-agent/src/main/resources/agent-example.yml
agent:
  control-plane-url: http://<your-host>:48080
  username: <agent账号>          # role=AGENT；agentId = username
  password: <agent账号密码>
  snapshot:
    dir: /data/agent-snapshots
  instances:
    - name: pg-remote-1
      category: postgresql
      version: "18"
      endpoint: jdbc:postgresql://<your-host>:45432/kailash
      capacity: 50
      site: site-a               # TENANT 池 agent 必须申报 site
      admin-username: kailash
      admin-password: <password>

    - name: minio-remote-1
      category: minio
      # 只接受裸 http(s)://host:port：scheme 必须小写、端口显式且 1-65535、不带 userinfo、
      # 不带 path/query/fragment。
      endpoint: http://<your-minio-host>:9000
      capacity: 100
      site: site-a               # TENANT 池 agent 必须申报 site
      admin-username: <minio-admin-user>
      admin-password: <password>
```

要知道的事实：

- 先建 agent 账号（ROOT，`POST /api/users`，`role=AGENT`）；一 agent 进程一账号，
  `agentId` 就是 username。
- 注册**刻意不探连通性**：引擎校验 category、版本清单与 capacity 下界、对 endpoint 跑
  SSRF 防护。MinIO 的 endpoint 还必须是裸 `http(s)://host:port`：scheme 必须小写，端口显式且在
  1-65535，不带 userinfo，path 为空或只有 `/`，不带 query 或 fragment；agent 启动时、首次 register
  前先在本地拒绝坏申报。
  `agent.register` 是 WebSocket 上的 JSON-RPC request；控制面校验失败时返回带
  `httpStatus`、`messageKey`、`message` 的错误响应，约 5 秒后关闭连接。agent 将失败打一条
  WARN 并停止注册，健康端点只返回 `DOWN`，修正后重启 agent。其他 category 不受影响。
  引擎从不去拨实例——凭证不出 agent，
  也只有 agent 够得着。连不通的实例不报注册错误，而是以 `healthy=false` 出现在 agent
  的心跳上报里。
- 注册会比较 agent 与控制面的三段数字版本。agent 比控制面新时以 `409 AGENT-1006`
  （`kailash.agent.version_incompatible`）拒绝；版本较低或相同时允许，版本不同则双方各打一条
  info 日志。被拒后修正版本并重启 agent。
- `capacity` 声明该实例可分配的 slot 容量，必须 `≥ 1`；插件的容量配置在 agent 侧
  设置（`KAILASH_PLUGIN_<PREFIX>_MAX_CAPACITY`）。
- 从 `agent.yml` 删掉实例后，下次注册会摘除它——`activeSlots > 0` 时拒绝
  （`409 SLOT-1013`）；PostgreSQL 实例只要还存在任何池资源行也拒绝。PostgreSQL
  实例只剩 `READY` 池资源时，`activeSlots = 0`（`READY` 不占容量），但仍拒绝下线：
  这些可复用凭证必须先销毁，才能删除实例记录。对分离式 agent 来说这是终态拒绝：
  它停止注册，健康端点只返回 `DOWN`；释放 slot、销毁池资源或把实例加回 `agent.yml`
  后，重启 agent。

## 看池子：web 界面的实例页 { #viewing-the-pool-the-web-uis-instances-page }

Web 界面的 **Instances** 页（`/instances`）供 USER 和 ROOT 查看实例注册表，显示
`healthy`、`activeSlots`、容量、`lastProbedAt`、`lastProbeDetail` 和数值指标 `gauges`。
`activeSlots` 是“有租约的数量”：没有池资源引用的 slot 数 + 非 `READY` 的 PostgreSQL
池资源数；`READY` 池资源不计数，其他 category 不读取 PostgreSQL 池资源表。
USER 只见本租户实例，ROOT 可见全部。AGENT 服务账号不能使用管理界面。

只读实例 API 也允许 AGENT 调用：有租户的 AGENT 只见本租户，无租户的 AGENT 可见全部。
指标是最近一次采集值；断连时保留旧值，`lastProbedAt` 可能是断连时间，不等于指标采集时间。
修改实例清单仍需编辑 `agent.yml` 并重启 agent。见 [Web UI](../guides/web-ui.zh.md)。

## category 启用开关：热切换 { #category-enablement-the-hot-switch }

改过运行期开关，却发现重启后 env 不起作用？这是因为 API 修改的 enabled 值会保存到
meta 数据库。`KAILASH_PLUGIN_<NAME>_ENABLED` 只是初始值，没有保存的覆盖值时才使用：

调用 Kailash API 的 curl 示例需要 `curl` 和 `jq`。把 `<password>` 换成 ROOT 密码。token 有效 12 小时；到期后重新登录。

```bash
TOKEN=$(curl -sS -X POST http://<your-host>:48080/api/auth/login \
  -H 'Content-Type: application/json' \
  -d '{"username":"root","password":"<password>"}' | jq -r .token)

curl -sS -H "Authorization: Bearer $TOKEN" -X POST \
  http://<your-host>:48080/api/categories/mysql/disable
curl -sS -H "Authorization: Bearer $TOKEN" -X POST \
  http://<your-host>:48080/api/categories/mysql/enable
```

禁用 category 只停止新的 **acquire**，不会把已创建的资源卸载：

- 从已禁用的 category acquire → `400 SLOT-1008`（`CATEGORY_DISABLED`）；
- 其余一切照常：`GET /api/categories` 里照样可见（spec 内省也在——引擎读 spec 报到单，
  不读 driver）、实例照注册、健康照上报。禁用是「不再发新 slot」，不是「卸载」。

两条护栏：

- 禁用还挂着活跃 slot 的 category → `409 SLOT-1002`——先 release 掉（或等 TTL 到期
  回收）再来；
- 对不存在的 category 名做 enable/disable → `404 SLOT-1009`。

Web 界面的 Categories 页有同一个开关——见 [Web 界面](../guides/web-ui.zh.md)。

## 接下来 { #whats-next }

kailash 把实例注册表与 category 覆盖存到哪里、怎么备份：
[Meta 与快照存储](meta-and-snapshot-stores.zh.md)。
