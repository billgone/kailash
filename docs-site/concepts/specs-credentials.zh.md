# spec 与凭证

大多数时候，你只需选 category，填测试标识和有效时长。需要固定用户名密码、控制资源
是否预建，或指定 MySQL 版本时，再看这里的三个可选字段。
它们都放在 acquire 的 `spec` 中；schema 后缀等资源专属参数仍在各 category 页面。

## 一份 spec，多个 category

`SlotSpec` 是多态类型：JSON 里的 `category` 鉴别字段决定你的 spec 被解析成哪个插件的 DTO（`"category": "postgresql"` → pg 插件的 spec，以此类推）。引擎自己不认识任何具体 spec 类——每个插件在启动时注册自己的 DTO——这就是为什么新增一个 category 完全不动引擎。每份 spec 都带公共基础字段（`callerApp`、`callerRun`、`timeoutSeconds`）加各自的 category 专属字段，以及下面三个**可选**的引擎级字段。

## `requestedCredentials`——加入凭证组

如果应用只能配置一套登录信息，可以在 `requestedCredentials` 中指定 `username` 和
`password`。同一 category、实例和租户内使用该用户名的 slot 会加入同一个凭证组，
共享基础设施账号；不传时，每个 slot 使用新生成的账号。

要紧的规则：

- 某个 username 的**首次** acquire 以你传的密码**建组**；之后同 username 的 acquire 必须出示**同一个**密码，否则请求被 `400` 拒掉——一个组永远不会有两个密码。
- 组按 category、实例**与租户**三重分键（`tenantId`；平台/ROOT 独占自己的命名空间）：同一个
  username 在两台实例上或两个租户里是两个不同的组。租户永远加入不了他租户的组，任何请求也
  不会暴露他租户的密码校验信号。账本之下有一条边界：底层账号在单台物理实例上唯一——共享实例
  （如资源池实例）上已被他租户占用的名字会被 `400 ... already exists on the instance` 拒绝
  （防覆写既有账号），不会被静默共享。因为组的账号物理上只建在某一台实例上，组内 slot 全部钉
  在那台（见[实例池与放置](instances-placement.zh.md)）。
- 新建组拒绝内置 top-100 弱口令名单中的密码（`400`）。同一 `(租户, category, 实例, 用户名)`
  在最近 5 分钟内累计 5 次密码错误后锁定加入请求。锁定前成功加入会清空计数；锁定后即使
  密码正确也拒绝，直到滑动窗口内错误数少于 5。锁定与密码不符返回同样的 `400`。
- 保留基础设施账号名（`root`、`admin`、`elastic`、`postgres`、`kailash`、`default` 等）与
  内部派生前缀（`ku_`、`kr_`、`kg-`、`ku-`、`kp-`、`kg_`）作为 `requestedCredentials.username`
  会被 `400` 拒绝。
- 支持矩阵：`minio`、`postgresql`、`elasticsearch`、`mysql`、`rabbitmq` 五家支持组；`redis`、`hatchet`、`chrome`、`demo` 不支持——给它们传非空 `requestedCredentials` 是 fail-fast 的 `400`，绝不静默忽略。

## `precreateResource`——资源何时创建

一个三态 Boolean，控制 driver 是否在 acquire 时就建好主资源（schema、bucket、index……）：

- `null`（不传）——走 driver 缺省。Elasticsearch 的缺省是"给了 `indexConfig` 才建索引"；MinIO 的缺省是"不建桶"；PostgreSQL/MySQL/hatchet/RabbitMQ 总是建，因为应用直接消费这个资源。
- 显式 `true` / `false`——消费方覆盖缺省。
- 无法满足覆盖的 driver fail-fast 报 `400`，不会装没看见：`redis` 根本没有资源实体；`chrome`、`demo` 没有主资源语义；总是建的那几家则拒绝 `false`。

## `version`——选资源版本

需要指定 MySQL 8.4 等版本时，填写 `version`。引擎用 agent 申报的
`supportedVersions()` 清单校验，并只选择版本匹配的健康实例。传 `null` 表示不做版本
过滤；完整选择规则见[实例池与放置](instances-placement.zh.md)。

## 凭证组的生命周期

你只需正常申请和释放 slot，不必自己维护组成员关系。控制面保存每个 slot 指向组的外键、slot 的退组时间，
以及组状态；driver 按下面的顺序管理账号：

1. **join**——acquire 时 driver 收到 `CREATE`、`REUSE` 或 `IN_PROGRESS`。`CREATE` 表示当前
   slot 是 `PENDING` 组的创建者；`REUSE` 直接复用已有账号；`IN_PROGRESS` 表示其他 slot
   正在创建或回收账号，此时不执行 DDL，稍后重新申请。
2. **confirm**——创建者成功建好账号后调用 `confirm`，组从 `PENDING` 变为 `ACTIVE`。
3. **leave**——release 时 `leave` 写入 `credential_group_left_at`，不会清空 `credential_group_id`；
   外键一直保留到 slot 行被删除。末位判断只统计仍指向该组、退组时间为空且状态不是 `FAILED` 的 slot。
   还有其他成员时保留账号；当前 slot 是最后一个成员时，组进入 `RELEASING`、拒绝新成员加入，driver
   删除账号或角色后再删除 slot 行与空组。若退组后 release 失败，slot 置为 `FAILED`，组保持
   `RELEASING`，由 sweeper 重试清理。

因此，成功释放最后一个 slot 时会删除共享账号和组。失败路径由 sweeper 重试；
在失败与成功清理之间不保证绝对没有孤儿账号。

## 随机资源名与专用凭证 { #随机名-slot-专属凭证范式 }

各数据面插件重复同一套隔离模式：

- driver 生成**随机资源名**——例如 PostgreSQL schema 使用 `kg_<8hex>` 加可选后缀，`<8hex>` 是随机生成的八个十六进制字符；
- slot 拿**自己的凭证**（专属数据库角色、ACL 用户、token），绝不是实例管理员账号；
- 额外权限**默认不授**——driver 暴露显式请求开关（PostgreSQL 和 MySQL 的 `createSchemaPrivilege`），你不请求就一直是关的，slot 恰好只能做测试需要的事。Elasticsearch 已没有这类开关：它的模板能力改为声明式（`templates` 由 kailash 代装，slot user 拿不到任何集群权限）——见 [Elasticsearch 分类页](../categories/elasticsearch.zh.md)。

admin 通道也应遵循最小权限原则。所属 agent 的 `agent.yml` 中，每个实例的 `admin-username`/`admin-password` 应对应**最小权限账号**：只授予管理 slot 前缀下资源以及创建、删除 slot 账号所需的权限（例如 PostgreSQL 使用 `CREATEROLE` + 数据库级 `CREATE`，而非 `SUPERUSER`）。使用 superuser 虽然可行，但会让常驻 agent 持有超出 slot 生命周期所需的权限。Hatchet 和 RabbitMQ 是此规则的例外，上游没有更细的权限模型。

## 接下来

快照会保住这里面的什么——数据、DDL，但不包括凭证——见[快照](snapshots.zh.md)。
