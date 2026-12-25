> [!WARNING]
> **尚未准备好公开发布。** 本仓当前公开仅为方便实施（CI、发布基础设施等工程工作），项目尚未正式对外发布——内容随时可能变动，请勿视为已发布版本。

[English](README.md) | 简体中文

# Kailash

Kailash 是可自托管的测试资源管理器。它在
运行中的服务上分出隔离的资源切片——PostgreSQL schema、Elasticsearch 索引、
Redis 库、MinIO 桶、MySQL 库、RabbitMQ vhost、Chrome 浏览器上下文——测试
和编程 agent 随取随用，到期自动回收。

[![CI](https://github.com/billgone/kailash/actions/workflows/ci.yml/badge.svg)](https://github.com/billgone/kailash/actions/workflows/ci.yml)
[![Docs](https://github.com/billgone/kailash/actions/workflows/docs.yml/badge.svg)](https://billgone.github.io/kailash/)

> **[《AI 编程时代，测试成了瓶颈》](https://billgone.github.io/kailash/zh/blog/2026/12/14/why-kailash/)**——Kailash 背后的完整分析。

## 为什么是 Kailash？

AI 编程 agent 并行地在同一个仓库上干活，各领各的 checkout——但测试套件都
连着同一个共享的数据库和索引，互相踩踏：一个 agent 的清理脚本删掉另一个
刚写好的数据，单跑都绿，一起跑时好时坏。要么测试排队串行，要么整个推给
CI、反馈变慢。测试成了瓶颈。

Kailash 服务不动，发的是数据：每次测试运行在共享实例上拿到一个隔离切片——
带独立角色的 PostgreSQL schema、带独立用户的 MySQL 库、Elasticsearch 索引、
Redis 库、MinIO 桶、RabbitMQ vhost、Hatchet 租户、Chrome 上下文——随机命名、
专属凭证、现成连接串；没释放的到期自动回收。

它可自托管（`deploy/` 下三套参考 Compose 栈），经六语言生成客户端和 REST
API 接入，agent 走内建的 MCP 服务端和官方 skill。每类资源都是一个插件——
新类型就是新插件模块，引擎核心零改动。

**AI 把写代码的并行度提了上来。测试环境的并行度，交给 Kailash。**

## 快速开始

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

`init.py` 生成凭证写进 `.env.local`；最后的 `check.py --smoke-slot` 会真实地
申请、使用、释放一个 slot。完整流程——第一个 slot、seed、快照——见文档站的
[快速开始](https://billgone.github.io/kailash/getting-started/quickstart/)。

## 文档

文档在 [billgone.github.io/kailash](https://billgone.github.io/kailash/)。
从[快速开始](https://billgone.github.io/kailash/getting-started/quickstart/)入门。

## 许可证

Kailash 本体按 Business Source License 1.1（源码公开许可）发布：

- 内部使用永远被允许：个人与组织都可以下载、修改、部署 Kailash，包括
  生产环境（同一控制下的关联主体也算）。
- 把 Kailash——原版或修改版——以 hosted、managed 或嵌入式方式提供给
  第三方，需要商业协议。
- 每个版本发布满四年后自动转为 MPL-2.0。

完整条款与商业授权联系方式见 [LICENSE](LICENSE)。六语言生成客户端
（`clients/kailash-client-{java,python,typescript,javascript,rust,go}`）
按 MIT 发布，各自带 `LICENSE` 文件。
