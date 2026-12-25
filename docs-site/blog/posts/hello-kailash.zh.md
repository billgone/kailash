---
date: 2026-10-12
slug: hello-kailash
tags: [announcement]
---

# Kailash 文档站上线

准备测试资源，不该占掉你大半开发时间。Kailash 可以按需分配 PostgreSQL schema、
Elasticsearch 索引、Redis 数据库、Hatchet 租户、MinIO 桶、MySQL 数据库、RabbitMQ vhost
和 Chrome context，并管理过期与释放。现在这些用法有了中英文指南：你可以先试一次
申请，再按正在做的事情查资源、client 和部署说明。

## 站点地图

不用从头读到尾。文档分七部分，API 参考和 FAQ 适合随时查阅：

- **[快速上手](../../getting-started/quickstart.zh.md)** —— 三篇短页，介绍如何
  从已运行的服务申请第一个 slot、加载 seed（初始化数据）、创建快照并释放 slot。
- **[概念](../../concepts/slots-lifecycle.zh.md)** —— API 背后的模型：slot
  生命周期、放置 slot 的实例池、spec 与凭证、快照，以及资源的归属规则。
- **[资源类型](../../categories/postgresql.zh.md)** —— 每类资源一页
  （PostgreSQL、Elasticsearch、Redis、Hatchet、MinIO、MySQL、RabbitMQ、
  Chrome、Demo），列全各自的 spec 字段与 seed 选项。
- **[客户端](../../clients/index.zh.md)** —— Java、Python、TypeScript、
  JavaScript、Go、Rust 六语言 SDK，外加裸 REST API。
- **[指南](../../guides/junit-it.zh.md)** —— 按任务说明使用方法：JUnit 集成
  测试、pytest fixture、凭证组、seed 与快照、Web 界面、Chrome 隧道。
- **[运维管理](../../administration/compose-stack.zh.md)** —— 运维者看：
  compose 栈参考、实例与开关、meta 与快照存储。
- **[插件开发](../../plugin-development/anatomy.zh.md)** —— 如何通过插件增加
  资源类型：两个 jar 的结构、driver SPI 契约与测试方法。

## 参与文档贡献

发现错字、缺例子或不好理解的说明，可以直接提 PR。页面都在
[kailash 仓库的 `docs-site/`](https://github.com/billgone/kailash/tree/master/docs-site)，
用 Markdown 编辑。提交前注意三件事：

- **中英文同步。** 每个英文页 `page.md` 都有内容对应的中文页 `page.zh.md`；
  修改其中一个时，在同一个 PR 中同步更新另一个。
- **门禁。** `python3 docs.py check` 以 strict 模式构建站点——坏链和警告都
  会让构建失败——并额外校验双语配对、扫描页面里有没有出现禁用串。
- **内链只链真实存在的页。** 改名或挪动页面时，连同指向它的链接一起改。

勘误、补题、新指南都欢迎提 PR。站点地址：
<https://billgone.github.io/kailash/>——最快的入口是
[快速开始](../../getting-started/quickstart.zh.md)。
