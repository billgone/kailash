---
tags: [administration]
---

# 元数据与快照存储

升级或恢复服务前，先确认要保住哪些数据。Kailash 的记录在 meta 数据库，快照内容在
agent 文件里，受管数据库的数据又是另一部分；只备份其中一个不够。
下面按存储位置、备份恢复和升级故障来说明，方便你准备一致的备份。

## meta 数据库存什么 { #what-the-meta-database-holds }

重启后还能查到 slot、继续释放资源，是因为这些记录不在内存里。meta 数据库保存
slot、快照记录、用户、实例注册表、category 开关覆盖值、凭证组和审计；后台任务也据此
继续回收过期 slot。

## meta store：默认 SQLite，配置切 MySQL { #meta-store-sqlite-by-default-mysql-by-configuration }

`kailash.meta.store` 选引擎；两种方式下 schema 都由 Flyway 在启动时管理（JPA 只跑
validate 模式）。

- **`sqlite`（默认）**——容器内单个嵌入式文件 `/data/kailash.db`
  （`KAILASH_META_DB_PATH` 可覆盖路径）。embedded 演示栈（`deploy/embedded/`）把
  `./data/kailash` bind mount 到 `/data`，文件落在宿主机 `./data/kailash/kailash.db`，
  容器重建不丢。零配置——开箱即用的选择。
- **`mysql`**——在 compose 服务 environment 设 `KAILASH_META_STORE: mysql` 加
  `SPRING_DATASOURCE_URL` / `SPRING_DATASOURCE_USERNAME` /
  `SPRING_DATASOURCE_PASSWORD` 三键，把 kailash 指向专用 MySQL 实例。full 与 standard
  已经这样配好：它们的 `mysql-meta` 服务是 kailash 元数据库，不是 slot 资源。
  状态库使用独立实例，与保存 slot 测试数据的实例分开。
  多台机器并发 acquire 时就该切这个：SQLite 的单写者调优只为一次一个写者设计。

## 快照 payload：文件存储 { #snapshot-payloads-the-file-store }

快照 payload **不在** meta 数据库里，也不再落控制面。它们是文件——每个快照一个
`<snapshot-ref>.snap`，落在**归属 agent** 的 `agent.snapshot.dir` 下（agent 自己的配置；
控制面只留元数据行，并按 ref 清单对账各 agent 的 payload 目录），单文件上限
`agent.snapshot.max-bytes`（缺省 **512 MB**，在写文件的一侧——agent——强制）。数据面 category 的
payload 都按此存，所以只要 agent 的目录持久，快照就活过重启——需要活过容器重建的部署就
给它 bind mount。三套部署栈都把 `./data/agent-snapshots` 挂到容器内 `/data/agent-snapshots`：
full/standard 挂在 `kailash-agent` 服务，embedded 挂在内嵌 agent 宿主（也就是 app 容器）；
两个例外：`demo` 数据和快照在 driver 进程内存中，承载它的 agent 进程重启即丢失
（内嵌部署则是 Kailash 进程重启）；当前 `chrome` 插件不支持快照。

模板快照（`autoDeleteOnRelease: false`）是没有 TTL 的长期对象，超时回收永不触碰，只能由属主（或 ROOT）显式 `DELETE /api/snapshots/{id}` 回收。默认基线快照（`autoDeleteOnRelease: true`）则随源 slot 释放级联删除——显式 release 与 TTL sweeper 回收都一样。生命周期、模板配额和 seed→快照工作流见[Seed 与快照](../guides/seeds-and-snapshots.zh.md)。

## 备份与恢复：全停式 { #backup-and-restore-full-stop }

kailash 自身的状态与受管资源的数据落在栈的 `./data` 目录下（meta 数据库文件、每个
infra 服务的数据树），快照 payload 则在 agent 的快照目录（你挂载在哪就在哪）。三套栈都把
快照放在 `./data/agent-snapshots`，本来就在 `./data` 里面，拷一份全带上。embedded 的 SQLite
在 `./data/kailash`；full/standard 的元数据在 `./data/mysql-meta`。栈自带的全停式备份/恢复
命令按各自 `stack.json` 的目录清单读取（不靠目录名猜栈型）：

```bash
python3 backup.py state    # 配置、用户与 kailash 状态文件
python3 backup.py infra    # 资源数据、元数据库与 agent 快照
python3 restore.py state backups/state/...tar.gz
python3 restore.py infra backups/infra/...tar.gz
python3 check.py --smoke-slot
```

手动备份也可以停栈后复制文件，但别只带走 `./data`。恢复还需要对应的加密 key 和配置。
完整备份包含下面三部分：

1. `./data`——meta 存储、各资源数据树与 `./data/agent-snapshots`；
2. `.env.local`——部署凭证，**内含 `KAILASH_META_ENCRYPTION_KEY`**：meta 行用它加密，
   换了 key 恢复出来的 meta 库解不开；
3. `configs/` 下 init 渲染出的隧道用户文件——首次部署时由 `init.py` 从 `.example` 模板
   播种（栈自带 `backup.py` 的 state 归档也含它）。

```bash
docker compose --env-file .env --env-file .env.local down
cp -a data /path/to/backup-$(date +%Y%m%d-%H%M%S)
cp -a .env.local /path/to/backup-$(date +%Y%m%d-%H%M%S)/
cp -a configs /path/to/backup-$(date +%Y%m%d-%H%M%S)/configs
docker compose --env-file .env --env-file .env.local up -d
```

`backup.py state` 与 `backup.py infra` 产出两个独立归档。每条命令各自停栈拷贝，但两个归档
取自不同时刻——它们**不是**彼此一致的同时点快照。要拿到一致的成对备份，在同一停机窗口里
连着跑两条（或在停栈时按上面三样自己做单份拷贝）。要为此计划停机；没有在线备份这条路。

恢复后验证：`curl -fsS http://<your-host>:48080/actuator/health`，然后真走一遍 slot 的
acquire、使用、release。

## 升级失败时，先检查迁移 { #upgrade-caution-never-hand-edit-the-meta-schema }

Flyway 在启动时核对已执行迁移的 checksum 与 `flyway_schema_history`；不一致时拒绝启动。
手工 `ALTER` 不会更新迁移历史，可能导致后续迁移失败或 JPA 实体与 schema 校验失败。
应通过受支持的迁移修复，而不是手工修改 schema 或将删除 meta 库作为常规恢复方法。

meta 数据库保存用户、token、租户、slot 归属、凭证组、快照索引和审计。agent 重新注册只能恢复实例清单，不能
重建这些记录。**删除 meta 库也可能导致快照文件丢失**：agent 会按控制面提供的快照引用
清单清理孤立文件；空库提供的空清单可能使原有 `.snap` 文件被删除，短暂的文件保护期
不能保证保留它们。

发生迁移或 schema 问题时，先停止受影响的控制面和 agent 服务，保存 meta 数据库、
`KAILASH_META_ENCRYPTION_KEY`、agent 快照目录和受管资源数据，再恢复同一时间点的
一致备份，或使用受支持的迁移修复。确认这些数据和密钥对应后再启动服务，并验证资源
访问、快照恢复和 release。

## 接下来 { #whats-next }

角色与归属规则见[认证与归属](../concepts/auth-ownership.zh.md)。
