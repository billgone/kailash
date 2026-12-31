---
tags: [guide]
---

# 凭证组

应用只接受一套用户名密码，但测试要用几个资源时，不必改应用配置方式。
通过 `requestedCredentials` 指定凭证，让符合条件的 slot 共用账号即可。
组按 category、实例名、租户和用户名区分；下面先看例子，组状态与成员关系细节在
[spec 与凭证](../concepts/specs-credentials.zh.md)。

## 什么时候需要组 { #when-you-need-a-group }

默认情况下，每个 slot 使用独立生成的账号。如果被测应用只配置**一套**用户名和密码，
却要同时连接 PostgreSQL 和 MinIO，可以在两次 acquire 中传入相同的
`requestedCredentials`。两个 category 会各自创建凭证组，并使用相同的用户名和密码；
它们不是同一个组。应用可以用这一对凭证连接两个资源。

## 怎么写 { #how-to-write-it }

在每个要共享登录的 spec 里加 `requestedCredentials`，带 `username` + `password`：

调用 Kailash API 的 curl 示例需要 `curl` 和 `jq`。把 `<user>` 和 `<password>` 换成你的 Kailash 账号信息。token 有效 12 小时；到期后重新登录。

```bash
TOKEN=$(curl -sS -X POST http://<your-host>:48080/api/auth/login \
  -H 'Content-Type: application/json' \
  -d '{"username":"<user>","password":"<password>"}' | jq -r .token)

curl -sS -H "Authorization: Bearer $TOKEN" -X POST http://<your-host>:48080/api/slots \
  -H 'Content-Type: application/json' \
  --data @- <<'JSON'
{"spec":{"category":"postgresql","schemaSuffix":"app",
          "callerApp":"my-suite","callerRun":"run-001","timeoutSeconds":900,
          "requestedCredentials":{"username":"it-suite","password":"<group-password>"}}}
JSON

curl -sS -H "Authorization: Bearer $TOKEN" -X POST http://<your-host>:48080/api/slots \
  -H 'Content-Type: application/json' \
  --data @- <<'JSON'
{"spec":{"category":"minio","bucket":"uploads",
          "callerApp":"my-suite","callerRun":"run-001","timeoutSeconds":900,
          "requestedCredentials":{"username":"it-suite","password":"<group-password>"}}}
JSON
```

两个响应都会返回 `credentials.username = "it-suite"` 和你指定的密码。分别把它们的
URL 配给应用：PostgreSQL URL 设置对应 schema 的 `search_path`，MinIO 请求则指定对应
bucket。凭证值可以相同，但资源地址和名称仍按各 slot 使用。

## 要紧的规则 { #rules-that-matter }

- **建组时确定密码。** 第一次使用这个组的 username 时，acquire 用请求中的密码创建账号。
  后续加入同一组要传相同密码，不一致会返回 `400`，不会替换组密码。
- **组按 category、实例、租户与用户名四维区分。** PostgreSQL 上的 `it-suite` 和 MinIO 上的
  `it-suite` 是两个组，只是恰好共用 username 和密码——这正是你要的「一套登录」
  效果。同 category 两台实例上、或不同租户之间（平台 ROOT 独占空租户命名空间）的同名
  username 也是彼此隔离的组：跨租户既不能加入对方组，也不会泄露对方组的密码校验信号。
- **共享物理实例上，底层账号名全局唯一。** 组账本按租户隔离，但在实例上建出的真实
  账号没有租户维度——单台物理实例上一个账号名只有一份。若某个 username 已被他租户
  （或基础设施）在同一台共享实例（如多租户共用的资源池实例）上占用，用该名字
  acquire 会被 `400 ... already exists on the instance` 拒绝，而不是覆写既有账号。
  该报错只说明「这个名在这台实例上已被占用」，不读取、也不泄露对方组的密码；各自
  用自己专属实例的租户之间互不影响，同名随便用。
- **弱口令与暴力猜测会被拦截。** 新建组拒绝内置 top-100 弱口令名单中的密码，返回 `400`。
  对同一 `(租户, category, 实例, 用户名)`，最近 5 分钟内累计 5 次密码错误后，加入组的请求
  被锁定。锁定前成功加入会清空错误计数；锁定后即使密码正确也拒绝，直到滑动窗口内错误
  数少于 5。锁定返回与密码不符相同的 `400`，不是从第五次错误起固定再锁 5 分钟。
- **保留账号名与内部前缀禁止占用。** `requestedCredentials.username` 拒绝基础设施保留名
  （如 `root`、`admin`、`elastic`、`postgres`、`kailash`、`default` 等，
  大小写不敏感）以及内部派生前缀（`ku_`、`kr_`、`kg-`、`ku-`、`kp-`、`kg_`），直接
  返回 `400`。
- **组内 slot 使用同一实例。** 共享账号只创建在该实例上，组内 slot 都分配到该实例。
  组的容量受该实例容量限制。见[实例池与放置](../concepts/instances-placement.zh.md)。
- **不是每个 category 都支持组。** `postgresql`、`elasticsearch`、`minio`、`mysql`、
  `rabbitmq` 支持；`redis`、`hatchet`、`chrome`、`demo` 对任何非 null 的
  `requestedCredentials` 直接 `400`——绝不会静默忽略。
- **组状态、slot 外键与退组时间共同记录成员关系。** 控制面保存组状态，以及每个 slot 指向组的外键，
  不再单独维护成员计数。`leave` 通过写入 `credential_group_left_at` 标记 slot 已退组，不会清空
  `credential_group_id`；只有删除 slot 行时，外键才消失。末位判断只统计仍指向该组、退组时间为空且状态不是
  `FAILED` 的 slot。新组在创建者建设账号期间是 `PENDING`，创建者调用 `confirm` 后变为 `ACTIVE`。
  账号正在创建或回收时，新 acquire 收到可重试的冲突，需要稍后重新申请。
- **成功释放最后一个 slot 时删除组账号。** acquire 时 driver 加入共享组，只在账号创建成功后确认；
  release 时 `leave` 写入当前 slot 的退组时间。还有其他成员时，组保持 `ACTIVE` 并保留共享账号；
  当前 slot 是最后一个成员时，组进入 `RELEASING`，拒绝新成员加入，driver 删除共享账号或角色，
  随后删除 slot 行与空组。若 slot 退组后 release 失败，slot 置为 `FAILED`，组保持 `RELEASING`，
  由 sweeper 重试清理。整个过程没有成员计数的加减或归零判断。

## 清理 { #cleaning-up }

清理时逐个 release slot，或交给 client fixture 的 teardown。释放非末位 slot 只写入它的退组时间，
slot 行删除前外键仍然保留。成功释放最后一个 slot 时，组进入 `RELEASING`，删除共享账号后再删除 slot 行与组。
若退组后 release 失败，slot 置为 `FAILED`，组保持 `RELEASING`，由 sweeper 重试清理。
不需要额外调用一个“删除组”操作。

## 接下来 { #whats-next }

测试之间重置共享状态的方法见 [Seed 与快照](seeds-and-snapshots.zh.md)；与组
联动的逐 category 权限开关（如 PostgreSQL 的 `createSchemaPrivilege`）在
[资源类型](../categories/postgresql.zh.md)各页。
