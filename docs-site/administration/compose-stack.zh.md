---
tags: [administration]
---

# Compose 栈参考

服务启动后，接下来通常是查端口、换镜像、备份，或确认某个容器为什么要运行。
下面按这些操作说明 `deploy/full/` 的服务和配置。首次启动请看
[部署自己的实例](../getting-started/deploy-your-own.zh.md)；standard 和 embedded 用同一套
运维脚本，只是服务更少。

## 服务清单 { #service-inventory }

一个 Compose 项目（项目名 `kailash-full`），五组服务：

| 服务 | 组 | 职责 |
| --- | --- | --- |
| `kailash` | 核心 | kailash 控制面——REST API + 内嵌管理 UI；零 driver（一切 driver IO 派发给 agent） |
| `kailash-agent` | 数据面 | 栈内公共数据面 agent——读渲染后的实例清单（`runtime/agent-runtime.yml`），一条反向 JSON-RPC WebSocket 连控制面，注册实例、执行一切 driver 操作，并内嵌 CDP relay（宿主口 48082） |
| `kailash-cdp-relay` | 数据面 | 独立 CDP relay，端口 48081；默认启用，并通过健康检查后才算全栈就绪——已建 WebSocket 桥不随控制面重启断开 |
| `kailash-init-accounts` | 核心 | 一次性容器：账号建号（relay AGENT、公共 agent AGENT）后即退出——赶在 relay/agent 首次 login 之前 |
| `kailash-init` | 核心 | 一次性容器：ops 建号（条件触发）、就绪校验，跑完即退出 |
| `pg-1` | slot 资源 | PostgreSQL |
| `es-1` | slot 资源 | Elasticsearch |
| `redis-1` | slot 资源 | Redis（category `redis`） |
| `redis-b` | slot 资源 | `redis-pinned` 的后端 Redis；不发布宿主端口——消费方经 `proxy-a` 访问 |
| `redis-c` | slot 资源 | `redis-ns` 的后端 Redis；不发布宿主端口——消费方经 `proxy-b` 访问 |
| `proxy-a` / `proxy-b` | slot 资源 | `redis-pinned` / `redis-ns` 的数据面 proxy，宿主口分别为 46400 / 46401；容器内 18081 是仅栈内可达的管理 API |
| `minio-1` | slot 资源 | MinIO |
| `hatchet-1` | slot 资源 | Hatchet 工作流引擎 |
| `mysql-meta` | 内部 infra | kailash 自己的元数据库（MySQL）——不是 slot 资源，零宿主端口 |
| `mysql-8` / `mysql-9` | slot 资源 | MySQL 8.4 / 9.x（多版本路由） |
| `rabbitmq-1` | slot 资源 | RabbitMQ（AMQP + 管理 UI） |
| `chrome-1` | slot 资源 | 无头 Chrome——**零宿主端口**，栈网络内直连 |
| `demo-1` | （申报项） | demo category 的放置锚——在 `agent.yml` 里申报（无容器；demo 资源是内存态） |
| `hatchet-meta-pg` | 内部 infra | Hatchet 自己的 meta 数据库（引擎的，不是 kailash 的） |
| `kailash-tunnel` | 隧道 | chisel server，承载 chrome slot 出口（仅控制口） |
| `hatchet-log-rotate` | 运维 | Hatchet 引擎日志文件的 copytruncate sidecar |

几条值得知道的约定：

- **实例名 = 服务名。** agent 的 `agent.yml` 把每个 slot 资源按它的 compose 服务名申报——
  `pg-1` 容器就是 `pg-1` 实例。
- **agent 的实例清单是「模板 + 渲染」两步。** `configs/agent.yml` 是进 git 的静态模板；
  endpoint 里有 `${KAILASH_PUBLIC_HOST}` 占位符，由 `up.py` 用 `.env.local` 里的部署机地址
  替换后写 `runtime/agent-runtime.yml`——agent 容器挂载的是渲染件。chrome 是例外：保持栈内
  服务名（`http://chrome-1:9222`），不参与渲染。
- **状态库与 slot 资源使用不同实例。** `hatchet-meta-pg` 保存 Hatchet 运行状态，
  `mysql-meta` 保存 Kailash 元数据，不用于存放 slot 测试数据。agent 的
  快照 payload 落在 `./data/agent-snapshots`——`kailash-agent` 服务把它 bind mount 到 agent
  容器内的 `agent.snapshot.dir`（`/data/agent-snapshots`），目录由启动脚本在 `up` 前预创建
  并对齐属主；备份时要和 `./data` 一并带走（丢了它，meta 数据库里只剩快照元数据、没有
  payload，不可恢复）。
- **使用 HTTP 检查应用就绪。** Kailash 的健康检查访问 `GET /actuator/health`；
  TCP 端口可连接不足以证明应用已就绪，docker-proxy 可能先于应用开始监听。
- **kailash 只支持单副本，这是设计。** 不要给 `kailash` 服务扩副本。agent 同理（它的
  WebSocket 身份与快照存储都是进程私有）。
- **CDP relay 同样是有状态单副本。** 已建立的 WebSocket 桥保存在它的内存里。chrome slot 的
  endpoint 缺省指 **agent 内嵌 relay**（`KAILASH_AGENT_PUBLIC_BASE_URL`，本栈宿主口
  48082）；独立 relay 的 48081 是「桥不随控制面重启断」的部署选项。要让 chrome slot 改指
  独立 relay，设 chrome 实例的 `public_base_url` 属性（逐实例覆盖）或 agent 级基址。

## 默认端口表 { #default-port-map }

默认值来自 `.env.example`；端口冲突时修改运行时使用的 `.env`。除注明外均为宿主发布端口：

| 端口 | 服务 |
| --- | --- |
| 48080 | kailash REST API + 内嵌管理 UI |
| 48081 | 独立 CDP relay（Chrome WebSocket 流量） |
| 48082 | 栈内 agent 的内嵌 CDP relay（chrome slot 的缺省 endpoint 基址） |
| 49100 | 反向隧道（chisel）控制口 |
| 45432 | PostgreSQL |
| 45433 | Hatchet 自己的 meta PostgreSQL |
| 46379 | Redis |
| 46400 / 46401 | redis-pinned / redis-ns 数据面 proxy |
| 49200 | Elasticsearch |
| 49000 / 49001 | MinIO API / console |
| 47077 / 48888 | Hatchet gRPC / REST |
| 43306 / 43307 | MySQL 8.4 / 9.x |
| 45672 / 49672 | RabbitMQ AMQP / 管理 UI |

`chrome-1`、`redis-b`、`redis-c`、`mysql-meta` 都**不**发布宿主端口——只在栈网络内可达。

## env 键分层 { #env-key-layering }

找配置时先区分两个文件。每次 compose 都按这个顺序读取，让本机敏感值覆盖团队配置：
`--env-file .env --env-file .env.local`。

- **`.env`**——从 `.env.example` 创建：全部镜像引用、上面的端口表、非密值（数据库用户名、
  Hatchet 管理员邮箱）。改端口或镜像就在这里。可以入 git。
- **`.env.local`**——机器相关值与全部 secrets，由 `python3 init.py` 生成（权限 600，不进
  git）。密钥等已有键不覆盖；`KAILASH_TUNNEL_UID` / `KAILASH_TUNNEL_GID` 是唯一每次
  init 按当前宿主自动校正的既有键。缺键时 compose 以 `missing <KEY>` 在 `up` fail-fast：

| 键 | 含义 |
| --- | --- |
| `KAILASH_PUBLIC_HOST` | 消费方拨号地址；渲染进 agent 注册的实例 endpoint。必须从你的机器可达 |
| `KAILASH_ROOT_PASSWORD` | ROOT 账号种子密码（缺失或短于 12 字符时 kailash 拒绝启动） |
| `KAILASH_META_ENCRYPTION_KEY` | 必填的 Base64 编码 32 字节元数据库加密 key。无默认值；app 与 Flyway 必须拿到同一个值 |
| `KAILASH_CDP_RELAY_AGENT_PASSWORD` | 独立 relay 的 AGENT 账号密码（`kailash-init-accounts` 建号，relay 用同一凭证 login） |
| `KAILASH_PUBLIC_AGENT_USERNAME` / `KAILASH_PUBLIC_AGENT_PASSWORD` | 栈内 agent 的 AGENT 账号——`kailash-init-accounts` 建号，agent 用同一凭证 login（`agentId` = 用户名） |
| 基础设施管理员密码（`PG_ADMIN_PASSWORD`、`ES_ADMIN_PASSWORD`、`REDIS_ADMIN_PASSWORD`、`MINIO_ROOT_PASSWORD`、`MYSQL_ROOT_PASSWORD`、`RABBITMQ_DEFAULT_PASSWORD`、`HATCHET_ADMIN_PASSWORD`） | 与 agent 运行时占位符解析的值同键同源，必须与 compose 服务配置一致 |
| ops 账号密码（`PG_OPS_PASSWORD`、`ES_OPS_PASSWORD`、`REDIS_OPS_PASSWORD`、`MINIO_OPS_PASSWORD`、`MYSQL_OPS_PASSWORD`） | 最小权限实例账号的密码，由 init 容器建号 |
| `CAMELLIA_ADMIN_API_KEY` / `CAMELLIA_HELPER_PASSWORD` | Camellia proxy 管理 key 与 pinned 后端辅助用户密码 |

## 元数据加密 key 与 V027 { #meta-encryption-key-and-v027 }

真实部署必须自己生成并注入 key：

```bash
openssl rand -base64 32
```

解码后必须恰为 32 字节。存进部署密钥管理服务，并把同一个 `KAILASH_META_ENCRYPTION_KEY` 注入
kailash app 容器。kailash 对 slot 凭证、slot spec、操作 payload/result、凭证组密码使用
AES-256-GCM；用户名保持可读。没有默认值、没有明文读回退：key 缺失/非法、密文校验失败或版本
未知都会阻止启动或让操作失败。

已有部署按以下顺序升级：

1. 停掉所有写方，备份 meta 数据库（以及 agent 快照 payload）。
2. 在启动新镜像前把 key 注入其环境。
3. 启动新镜像；Flyway 在接受流量前跑 **V027**。V027 按 500 行一批加密存量明文，key 缺失、
   密文校验失败或仍有明文时失败。
4. 确认 app 健康，走一遍 acquire/use/release 后再放写方回来。

已有加密数据时，换一个环境变量值并不能完成密钥轮换：`v1` 数据仍需要旧 key 才能解密。
安排维护窗口，保留可验证的备份，用旧 key 解密后再用新 key 加密，并验证恢复过程。

## 镜像升级 { #image-upgrades }

`python3 update-deps.py` 巡检 `.env` 里每个 `*_IMAGE` 钉点，按每个镜像引用独立解析 registry，
列出更新的 tag 并核对已固定的 digest。`--apply NAME=TAG` 先校验全部目标、保持 kailash 业务镜像
lockstep，再实查目标 manifest 并改写 `.env`；不 commit、不 push、不部署。手工等价流程：

1. **改 `.env`**——给相关 `*_IMAGE` 键设新 tag（要可复现拉取就钉 digest）。
2. **拉取**——`docker pull <新镜像>`。
3. **重建**——`python3 up.py`（或 `docker compose --env-file .env --env-file .env.local up -d`）。
4. **验证**——`python3 check.py --smoke-slot`。

`KAILASH_INIT_IMAGE`、`KAILASH_APP_IMAGE` 与 `KAILASH_AGENT_IMAGE` 必须作为一次协同升级——建号与
就绪逻辑在 init 镜像里，agent 的注册/指令通道随控制面发布。本协议在内测阶段硬切，不保留旧
register notify 兼容：先启动升级后的控制面，再启动升级后的 agent。新 agent 配旧控制面会一直
等到 register 超时，随后断开重连、再次超时，如此循环，健康端点一直返回 `DOWN`；新控制面会以
`409 AGENT-1006` 拒绝版本比自己新的 agent。
`KAILASH_CDP_RELAY_IMAGE` 与 `KAILASH_CAMELLIA_IMAGE` 同批发布，也必须一起升。涉及 meta 数据库 schema 的升级会在启动时
跑 Flyway；切镜像前先读 [Meta 与快照存储](meta-and-snapshot-stores.zh.md) 的 Flyway 注意。

## kailash-agent 服务（公共数据面 agent） { #byoc-agentprofile-byoc }

栈内 `kailash-agent` 服务是**默认**数据面执行者：控制面受理的每个 slot 操作都由它执行（或由
你在别处运行的 agent 执行）。它

- 把基础设施管理员凭证**留在本地**（从 env 解析进渲染后的 agent 配置；绝不发给控制面）；
- 只维持一条**出站**反向 JSON-RPC WebSocket（引擎经它派发 driver 操作、agent 经它回结果——
  无队列、无轮询）；
- 连接时以全量替换的 `agent.register` JSON-RPC request 申报实例清单，等待控制面成功响应
  （`engineVersion` 与 `heartbeatIntervalSeconds`），再按控制面下发的节拍以
  `agent.heartbeat` notify 上报逐实例健康；
- 在自己的 `agent.snapshot.dir` 下落快照 payload。

本栈里 agent 与它管理的资源同机——这也正是局域网或 BYOC 部署的形态，只是 agent 进程（以及
凭证、快照）在你这一侧，指向同一个公共控制面。给外部资源写 `agent.yml` 见
[实例与开关](instances-and-enablement.zh.md)；通道线面见
[API 参考](../api-reference.zh.md#data-plane-internal-endpoints)。单 JVM 内嵌形态见
[部署自己的实例](../getting-started/deploy-your-own.zh.md)。

## 接下来

实例如何申报（以及怎么加栈外实例），加上 category 开关：[实例与开关](instances-and-enablement.zh.md)。
