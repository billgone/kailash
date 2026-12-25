# 部署自己的实例

给团队部署共享服务，先选你真正需要的资源类型。`deploy/` 里有三套现成的 Compose 栈，
不必从头拼配置：

| 栈 | 服务 | 宿主端口 | 适用场景 |
| --- | --- | --- | --- |
| `deploy/full/` | 全部 11 类 + 独立 CDP relay + 反向隧道 server + 公共数据面 agent | `4xxxx` | 需要完整参考部署 |
| `deploy/standard/` | PostgreSQL、Elasticsearch、redis-pinned、MinIO、MySQL 8、RabbitMQ、Chrome | `12xxx` | 常用类别，不要 Hatchet/直接 Redis/redis-ns/MySQL 9/Demo |
| `deploy/embedded/` | kailash（内嵌 agent）+ 仅 PostgreSQL | `14xxx` | 单 JVM 的演示/内嵌形态 |

## full 完整参考栈

```bash
git clone https://github.com/billgone/kailash.git
cd kailash/deploy/full
cp .env.example .env
python3 init.py
docker compose --env-file .env --env-file .env.local pull
python3 check.py
python3 up.py
python3 check.py --smoke-slot
```

- `init.py` 生成 `.env.local`（随机凭证 + 本机地址 + `KAILASH_META_ENCRYPTION_KEY`），预建
  `data/`、`logs/`，初始化隧道用户文件。密钥等已有键不覆盖；缺失键交互式生成。`KAILASH_TUNNEL_UID/GID` 是唯一自动校正的既有键，每次 init 按当前宿主 UID/GID 更新
  （`--non-interactive` 把必须手填的缺值变成报错而不是提示）。
- `check.py` 做 preflight（必填键、本地镜像、端口空闲）；栈在跑时校验健康/enabled/实例数，
  `--smoke-slot` 再执行一次真实 slot acquire/use/release。
- `up.py` 渲染 `configs/agent.yml` 到 agent 运行时文件、修数据目录属主、起 compose，然后等
  `kailash-init` 退出码 0。`down.py` 停栈，数据保留在 `./data`。

`configs/agent.yml` 声明 12 个实例（11 个类别；MySQL 两个大版本，Redis 三种类别各一个实例）。
最小权限运维账号由一次性 init 容器在 agent 连接实例前创建。

## standard 精简栈

`deploy/standard/` 保留 PostgreSQL、Elasticsearch、redis-pinned、MinIO、MySQL 8、RabbitMQ 和
Chrome——agent 声明 7 个实例。明确不含 Hatchet、直接 Redis、redis-ns、MySQL 9、Demo。宿主
端口在 `12xxx` 段；控制面元数据库是独立的 `mysql-meta` 服务（不是 slot 资源）。standard 同样
带独立 agent、独立 relay、两个一次性 init 容器和 `mysql-meta`；redis-pinned 由 `redis-b` +
`proxy-a` 承载。流程相同：

```bash
cd kailash/deploy/standard
cp .env.example .env
python3 init.py
docker compose --env-file .env --env-file .env.local pull
python3 check.py && python3 up.py
python3 check.py --smoke-slot
```

## embedded 内嵌演示栈

`deploy/embedded/` 把 agent 装在 kailash 引擎自己的 JVM 里（`KAILASH_AGENT_EMBEDDED=true`），
只挂一个 PostgreSQL 实例，元数据库用默认 SQLite。没有独立 agent、CDP relay、隧道，也没有公共 agent 账号。内嵌
agent 归属系统 PROVIDER 池，固定身份 `agent-embedded`；它的 `configs/agent.yml` **不得申报
`site`**，`default` 租户经 PROVIDER 兜底使用它的实例。

组合镜像在本地构建：app 镜像 + 从 agent 镜像提取的 PostgreSQL driver（app 镜像已带 PG SDK，不重复复制）；`up.py` 会先跑
`docker compose build`。两个 init 容器都带显式 `--no-relay`，在该模式发布进 init 镜像之前，
init 镜像必须本地构建：

```bash
cd kailash
mkdir -p kailash-init/target/docker && cp LICENSE kailash-init/target/docker/LICENSE
docker build -t kailash-init-local:dev kailash-init

cd deploy/embedded
cp .env.example .env
python3 init.py
python3 up.py              # 先本地构建 init/组合镜像并拉基础镜像；不要先跑要求镜像齐全的 check
python3 check.py --smoke-slot   # PostgreSQL slot，实例归属必须是 agent-embedded
```

SQLite（`./data/kailash/kailash.db`）与 agent 快照（`./data/agent-snapshots`）都是 bind
mount，均纳入备份。

## 拿到第一个 slot

所有 `/api/*` 调用都要认证。用 `.env.local` 里设置的 ROOT 密码，或先建普通用户：

```bash
python3 user.py create alice '<password>'
```

下面的 curl 命令需要 `curl` 和 `jq`。把 `<password>` 换成刚设置的密码，再以
`alice` 登录换取 Bearer token。token 有效 12 小时；到期后重新登录并使用新 token。

先确认你用的是哪套栈，再把下面的端口和 category 填进请求。
`check.py --smoke-slot` 也使用这些组合，分别来自 `stack.json` 的
`default_smoke_category` 和 `.env.example` 的 `KAILASH_API_PORT`：

| 栈 | API 基址 | 申请的类 |
| --- | --- | --- |
| `deploy/full/` | `http://<your-host>:48080` | `redis` |
| `deploy/standard/` | `http://<your-host>:12080` | `redis-pinned` |
| `deploy/embedded/` | `http://<your-host>:14080` | `postgresql` |

```bash
TOKEN=$(curl -sS -X POST http://<your-host>:<API_PORT>/api/auth/login \
  -H 'Content-Type: application/json' \
  -d '{"username":"alice","password":"<password>"}' | jq -r .token)

curl -sS -H "Authorization: Bearer $TOKEN" -X POST http://<your-host>:<API_PORT>/api/slots \
  -H 'Content-Type: application/json' \
  -d '{"spec":{"category":"<category-from-table>","callerApp":"quickstart","callerRun":"first-try","timeoutSeconds":300}}'
```

拿到响应后，用其中的 URL 和 slot 凭证连接资源。测试结束就释放，不必等 TTL 到期；
释放会清理底层资源。想接着试 seed 和快照，打开[第一个 slot](first-slot.zh.md)。
各资源的默认端口可在所选栈的 `.env.example` 中找到。

## 端口 { #ports }

full 用 `4xxxx` 段（`48080` API、`48081` relay、`48082` agent relay、`49100` 隧道，资源端口见
`deploy/full/.env.example`）。standard 用 `12xxx`（`12080` API、`12100` 隧道，资源见
`deploy/standard/.env.example`）。embedded 用 `14xxx`（`14080` API、`14432` PostgreSQL）。各栈
的 `.env.example` 就是它完整端口表的单一源。

## 运维

建用户、备份、恢复和停栈都用下面这些命令，换栈不用换一套操作方式：

```bash
python3 user.py create|delete|passwd|list ...
python3 backup.py state|infra
python3 restore.py state|infra <archive>
python3 update-deps.py                 # 按 registry 巡检镜像钉点
python3 down.py
```

`update-deps.py --apply` 接受你要升级的钉点键，键集合按栈不同（见各 `stack.json` 的
`image_pins`）：

- **full / standard**——七枚 kailash 业务镜像同号发布、必须同 tag：
  `app=0.10.1 init=0.10.1 agent=0.10.1 cdp-relay=0.10.1 chrome=0.10.1 chisel=0.10.1 camellia=0.10.1`。
  只 apply 组内一部分会被拒。
- **embedded**——只有 `app=… init=… agent=…` 三枚跟同号组（组合镜像由 `up.py` 用它们
  本地重建）。注意 embedded 的 init 钉点是本地构建的 `kailash-init-local:dev`，
  registry 巡检会跳过它、`--apply init=…` 也没有可改写的 registry 引用——init 升级
  走本地重新构建。`postgres` 是第三方镜像、候选 tag 按构建后缀与 major 版本（18）过滤，
  独立于 kailash 组单独升级。

`update-deps.py` 从 `.env` 读镜像引用，按每个引用独立解析 registry host（自建 registry、
GHCR、Docker Hub、Elastic），只改写 `.env`，不 commit、不部署。`backup.py`/`restore.py` 都是
全停式操作：state 覆盖配置/SQLite，infra 覆盖资源数据与 agent 快照。

## 部署到服务器

- 把栈内容拷到部署目录：`docker-compose.yml`、入口脚本、`configs/`、`stack.json`，
  **外加 `.env.example` 与 `.env.local.example`**——`init.py` 靠拷贝 `.env.example` 生成
  `.env`（缺模板直接报错），`.env.local` 的键在模板存在时从 `.env.local.example` 播种。
  再把 `deploy/ops/` 拷成同级的 `ops/`。入口优先用同目录 `ops/`，无需改路径。
- **仅 embedded 栈**：还要拷栈内 `Dockerfile`（组合引擎镜像由 `up.py` 在服务器上经
  `docker compose build` 构建），并且**先在源码仓构建好 init 镜像再搬运**——本栈把
  `KAILASH_INIT_IMAGE` 钉成 `kailash-init-local:dev` 且 `pull_policy: never`：
  `mkdir -p kailash-init/target/docker && cp LICENSE kailash-init/target/docker/LICENSE && docker build -t kailash-init-local:dev kailash-init`。
  full/standard 全部镜像走 registry，两样都不需要。
- 用 `.env.local`（或你的密钥管理服务）提供强凭证。不要复用示例占位值。
- `KAILASH_META_ENCRYPTION_KEY` 必须是 Base64 编码的 32 字节 key；生成一次后必须保留——已
  加密的数据换 key 解不开。
- Chrome slot 页面流量走 per-context SOCKS 端口；`configs/agent.yml` 的白名单是 fail-closed，
  空映射/非法配置时 `up.py` 拒绝启动。
- full 栈的隧道 server 面向自己跑 chisel client 的消费方。完整运维解剖见
  [Compose 栈参考](../administration/compose-stack.zh.md)。
