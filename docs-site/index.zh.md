# Kailash

**AI 已经在并行写代码了。测试，别再挤同一套中间件。**

开发的并行度被 AI 编程推上了新的量级，测试环境却没有跟上。Kailash 在已有中间件上
分配独立的 schema、索引、存储桶、浏览器上下文等测试资源：测试代码和 AI agent
通过 API、MCP 申请和释放——不必各起一套服务，也不必等人手工准备；未释放的资源
到期回收。

!!! abstract "代码已经并行，测试还没有"
    多个 agent、多个任务同时开发，测试还在共享同一个数据库、同一个索引：单跑
    都绿，一起跑时好时坏；集成测试排队串行，完整验证推到 CI 末尾。Currents 记录
    的团队里，共享数据库的测试运行失败率高达 15–30%——测试环境不够分，AI 编程
    时代把它急剧放大了。[代码可以并行写，测试为什么还在排队？](blog/posts/why-kailash.zh.md)——完整的分析，和另一条路。

## 几篇值得读的讨论

- [50 多个 agent，让 Mac 成了瓶颈](https://thenewstack.io/ai-agents-remote-sandboxes/)：Vercel CTO Malte Ubl 谈并行构建、远端 sandbox，以及为什么不该先 push 才能验证改动。
- [测试多了，共享数据库出了什么问题](https://currents.dev/posts/what-breaks-when-your-test-suite-grows-from-20-to-500-tests)：Currents 记录的团队中，共享数据库的测试运行失败率为 15–30%，隔离后低于 2%。
- [AI 改得快，CI 跟得上吗？](https://thenewstack.io/ci-for-coding-agents/)：开发时的快速反馈与 CI 的完整验证为什么脱节。（Signadot 赞助文章）

## 接进你的开发流程

- **写测试**：[API](api-reference.zh.md) 和[六种语言的客户端](clients/index.zh.md)负责资源生命周期，返回的连接信息直接交给被测程序。
- **用 AI agent**：接上 [MCP](guides/mcp-server.zh.md)，配合[官方 skill](https://github.com/billgone/kailash/blob/master/skills/kailash/SKILL.zh.md)准备测试数据、排查失败，不用来回传凭证。

## 支持的服务

[PostgreSQL](categories/postgresql.zh.md) · [Elasticsearch](categories/elasticsearch.zh.md) ·
[Redis](concepts/redis-isolation-tiers.zh.md) · [MySQL](categories/mysql.zh.md) ·
[MinIO](categories/minio.zh.md) · [RabbitMQ](categories/rabbitmq.zh.md) ·
[Hatchet](categories/hatchet.zh.md) · [Chrome](categories/chrome.zh.md)

还缺你需要的类型？可以[自己写插件](plugin-development/anatomy.zh.md)接入。

[快速开始](getting-started/quickstart.zh.md) · [部署共享服务](getting-started/deploy-your-own.zh.md)
