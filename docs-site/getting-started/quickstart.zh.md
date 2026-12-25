# 快速开始

先申请一个 Redis slot，连上它，再释放。下面用 `deploy/full/` 启动完整参考栈，
把这几个步骤实际做一遍；你需要 Docker Compose、`curl` 和 `redis-cli`。

## 前置条件

- Docker + Docker Compose v2
- `curl`、`jq`、`redis-cli`（`apt install curl jq redis-tools` / `brew install curl jq redis`）

## 1. 拿到栈资产

```bash
git clone https://github.com/billgone/kailash.git
cd kailash/deploy/full
```

`deploy/full/` 目录自带完整 Compose 栈：kailash 控制面、承担全部资源 category driver 工作的公共数据面 agent（PostgreSQL、Elasticsearch、Redis、Redis Pinned、Redis Namespace、MinIO、Hatchet、MySQL 8.4 + 9.x、RabbitMQ、无头 Chrome、Demo）、独立 CDP（Chrome DevTools Protocol，Chrome 的远程控制协议）relay、chrome slot 用的反向隧道 server、负责建本地账号的一次性容器 `kailash-init-accounts`，以及负责 ops 建号与就绪门的一次性容器 `kailash-init`（实例注册由 agent 完成）。

## 2. 配置

```bash
cp .env.example .env
python3 init.py
docker compose --env-file .env --env-file .env.local pull
```

运行 `init.py` 时，按提示补齐缺失配置。它把生成的凭证、本机地址和必填的
`KAILASH_META_ENCRYPTION_KEY` 写入 `.env.local`，不覆盖已有密钥。
`KAILASH_TUNNEL_UID` / `KAILASH_TUNNEL_GID` 会按当前宿主更新。
如果端口已被占用，改 `.env`；镜像引用和非敏感标识也在这个文件里。

## 3. 起栈

```bash
python3 check.py          # preflight：必填键、本地镜像、端口空闲
python3 up.py             # 渲染 agent 清单、修属主、compose up、等 init 退出码
python3 check.py --smoke-slot
```

`kailash-init` 退出码非零时 `up.py` 直接失败。`kailash-init-accounts` 建本地账号（relay AGENT 与公共 agent AGENT；ROOT 密码来自 `.env.local`），`kailash-init` 执行条件触发的 ops 建号并校验就绪（每类实例计数达到 agent 申报数、独立 relay 健康）。`check.py --smoke-slot` 额外执行一次真实 slot 的 acquire/use/release。

## 4. 拿到第一个 slot（Redis）

所有 `/api/*` 调用都要认证——匿名请求一律 401。先用 `.env.local` 里的密码以
`root` 登录，再使用返回的 Bearer token。token 有效 12 小时；到期后重新登录并使用新
token。运行命令前把 `<password>` 换成真实密码：

```bash
TOKEN=$(curl -sS -X POST http://<your-host>:48080/api/auth/login \
  -H 'Content-Type: application/json' \
  -d '{"username":"root","password":"<password>"}' | jq -r .token)

curl -sS -H "Authorization: Bearer $TOKEN" -X POST http://<your-host>:48080/api/slots \
  -H 'Content-Type: application/json' \
  -d '{"spec":{"category":"redis","callerApp":"quickstart","callerRun":"first-try","timeoutSeconds":300}}'
```

响应 `200`（字段值有省略）：

```json
{
  "slotId": "slot-V1StGXR8-Z5jdHi6B-myT",
  "category": "redis",
  "resourceName": "3",
  "connection": {
    "category": "redis", "scheme": "redis",
    "host": "<your-host>", "port": 46379, "db": 3
  },
  "urls": {
    "redis": "redis://<your-host>:46379/3",
    "redisAuth": "redis://slot-slot-V1StGXR8-Z5jdHi6B-myT:<password>@<your-host>:46379/3"
  },
  "credentials": { "username": "slot-slot-V1StGXR8-Z5jdHi6B-myT", "password": "..." },
  "status": "ALLOCATED",
  "expiresAt": "2027-01-01T12:05:00Z"
}
```

- `connection` 携带 Redis 的 host/port 和本 slot 的库序号；`urls.redis` 是现成的连接串，`credentials` 是 slot 专属的 ACL（访问控制列表）用户。
- `expiresAt` 是过期时间：acquire 受理时刻 + `timeoutSeconds`。到期后 slot 被后台任务自动回收。
- `timeoutSeconds` **必填**——不传直接 400。上限是服务端 `kailash.slot.max-timeout`（默认 1h）。

## 5. 用一下

把 acquire 响应里的 `urls.redisAuth` 连接串（已含凭证）传给 `redis-cli`：

```bash
redis-cli -u redis://slot-slot-V1StGXR8-Z5jdHi6B-myT:<password>@<your-host>:46379/3 ping
# PONG
```

## 6. 释放 slot

```bash
curl -sS -H "Authorization: Bearer $TOKEN" -X DELETE \
  'http://<your-host>:48080/api/slots/slot-V1StGXR8-Z5jdHi6B-myT'
```

这次 release 会清理底层资源并释放 slot。把它放进测试的清理步骤，资源就不用等到过期
才归还。如果进程崩溃来不及释放，后台任务会在到期后回收。TTL 表示有效时长，不是过期时间点。

## 接下来

- [部署自己的实例](deploy-your-own.zh.md)——full / standard / embedded 三套栈的部署全流程：首次部署步骤、端口表、日常运维。
- [第一个 slot](first-slot.zh.md)——以 PostgreSQL 为例介绍完整生命周期：加载 seed（初始化数据）、创建快照、从快照申请新 slot。
- [认证与归属](../concepts/auth-ownership.zh.md)——用户、角色与 slot 归属（ownership）规则。
