---
date: 2026-12-14
slug: why-kailash
tags: [design]
---

# AI 编程时代，测试成了瓶颈

## 代码可以并行写，测试为什么还在排队？

AI 编程时代，我们的日常已经是这样：同一个项目上，一组编程 agent 同时开工，代码互不
干扰（比如各领一个 git worktree，或各自一份 git checkout）。譬如：一个给
订单接口加分页，一个修那个偶发失败的测试，一个给管理台换图表组件。

代码已经写得飞快，但麻烦在测试。测试一跑，一个 agent 刚写好的数据，被
另一个的清理脚本删了；各自单跑都通过，放在一起却时好时坏。原因往往就一个：
代码隔离没问题，但它们都连着同一个测试数据库、同一个索引，互相踩踏。

应对通常有两条路。一条是补隔离的漏洞：给库名加后缀，给索引加时间戳，再约定
谁能清理什么。几个任务时还管得过来，agent 一多，约定就开始漏，什么时候漏
不知道，撞上没撞上全看“运气”。另一条是绕开：单测随写随跑——内存库、mock，
不碰真环境；集成测试和端到端测试要么排队串行，要么干脆全推给 CI。这也是
传统的路——本地环境保住了清净，代价是完整验证被挪到了流水线末尾，agent 改完
代码，得等下一轮 CI 才知道对不对。

两条路形式不同，指向同一个事实：**测试环境不够分，测试成了瓶颈。** 这堵墙
传统编程时代就在，到了 AI 编程时代被急剧放大，已经有很多人在撞。[Cursor 发布多 agent 界面时](https://cursor.com/blog/2-0)写过：

> "As we use agents more for coding, we've seen two new bottlenecks emerge:
> reviewing code and testing the changes."
>
> 随着 agent 越来越多地用于编码，我们看到了两个新的瓶颈：review 代码，和测试改动。

## 撞墙了，测试变红了，还信不信它

做测试基础设施的 [Currents](https://currents.dev/posts/what-breaks-when-your-test-suite-grows-from-20-to-500-tests)
汇总过他们接触的团队：共享数据库时，15–30% 的运行会失败；每个 worker 用独立
数据库后，降到 2% 以下。

更麻烦的是，绿了也未必是真的。做 agent 工具的
[Agentastic](https://www.agentastic.dev/blog/parallel-claude-code-worktree-problems)
这样复盘 worktree 工作流：两个 agent 文件隔离得再完美，依然可以通过同一个
PostgreSQL、Redis 或对象存储弄脏彼此的测试假设——“一个测试之所以通过，是因为
另一个 agent 插入了那一行数据。”这更糟糕，不是吗？

而且最烦的是，起初我们往往不知道是测试的问题，得先证明自己的生产代码没问题。
查完才知道另一个任务刚执行过清理，或者上一次失败留下了半套数据。实践中，这
意味着 agent 要耗费大量时间回头排查，而且排查的工作量事先没法估。于是先重跑
一遍成了习惯，CI 变红也不再值得立即查看。花了时间维护的测试，就这样失去了
可信度。

[Toby Clemson 的微服务测试文章](https://martinfowler.com/articles/microservice-testing/)
早已讨论过由此造成的端到端测试的不稳定、耗时和维护成本。到了 AI 编程，问题
更频繁了：同时改代码、准备数据、执行清理的，不再只是几位同事，而是成数量级
增加的一批持续工作的 agent。
把“别碰我的数据”写进提示词，并不能让它成为可靠的隔离机制。

## 都交给 CI，反馈就晚了

前面说了，共享测试数据靠不住。那么，把完整测试留给 CI，能解决问题吗？本地先跑
单测和几项集成测试，提交以后再等完整结果。过去这常是合理取舍；agent 并行开发
后，提交量爆炸，CI 的排队和返工也跟着爆炸。

[Anirudh Ramanathan 的文章](https://thenewstack.io/ci-for-coding-agents/)
把开发阶段的快速检查与较慢的 CI 验证称为“two-loop tax”。文中举的是 agent 几秒钟
改完一版，远端验证却要十几分钟的情况。它提出的问题很实际：agent 改完后能否
自己继续验证，还是必须停下来等下一次 CI？

这个缺口已经能在 Anthropic 的公开数字里读出来。他们[重造版本控制系统](https://www.anthropic.com/research/redesigning-source-control)
时披露：2026 年 5 月，平均每天合并约 2,500 次代码改动；到 9 月，超过 30,000 次；
CI 每天执行约 2,500 万次代码 checkout——"还没算开发环境、agent sandbox 和研究
任务"。他们问的问题和 two-loop 是相通的。这个瓶颈传统编程时代就有，那时大家
忍得住；可当几百上千个改动可以在测试还在跑的时候合进来，CI 还有什么意义？
还忍得住吗？

[Vercel CTO Malte Ubl](https://thenewstack.io/ai-agents-remote-sandboxes/) 已经
表达了不耐烦：

> “You shouldn't have to commit and push just to test what an agent is working on.”
>
> 不该为了测试 agent 正在修改的代码，就必须先 commit 和 push。

这不是要取消 CI。提交前能跑更多集成测试和端到端测试，CI 就少接到一些本可提前
发现的失败；main 分支也少一次因为测试失败而挡住后续合并的机会。

但测试挪回开发机也只是缓解。并行开发让 CI 的并发需求同步上涨：多条流水线、多个
分片同时要数据库和索引，CI 对测试资源的争用和对隔离的要求，比开发机更重——
实例就那几个，排队只会更凶。挪回开发机验证，和让 CI 的每个任务都拿到自己那份
隔离资源，缺了哪一头，瓶颈都会出现在另一头。两头都要兼顾，都要解决。

## 测试能跑，还得让 agent 自己跑

Kent Beck 在 [《Augmented Coding: Beyond the Vibes》](https://newsletter.kentbeck.com/p/augmented-coding-beyond-the-vibes)
里强调，他用 AI 写代码，仍然关注复杂度、测试和覆盖率；尤其警惕 agent 通过禁用、
删除测试来制造“通过”。[Claude Code 的官方建议](https://code.claude.com/docs/en/best-practices)
把同一个要求说成了一句话："Give Claude something it can run that comes back
pass or fail. Once it has that, it can keep going on its own and you don't
have to watch."

后端改动的“能跑”，绕不开真数据库。这件事，一手材料已经不少。

### serce：环境必须能从零重建

Canva 的工程师 [serce 的复盘](https://serce.me/posts/2026-02-05-we-are-qa-engineers-now)
把 agent 和测试环境的关系写得很直白：

> "The agents can and will make mistakes, remove tables, drop whole databases,
> leave lots of mess behind. They will leave the environment in a broken state
> and then keep building on top of it. Given these constraints, the environment
> must be recreatable from scratch."
>
> agent 会犯错，会删表、删掉整个库、留下一堆烂摊子，再把环境踩坏了接着往上盖。
> 在这样的约束下，环境必须能从零重建。

他给 agent 定的标准同样不含糊："An agent should be able to spin up the
environment, run the scenario, assert, and tear it down at the end."——自己起
环境、跑场景、断言、收尾拆掉，全程不把人拉回环里。

### Encore：共享的 staging 库会让循环散架

[Encore 的分析](https://encore.dev/articles/best-database-setup-for-ai-coding-agents)
讲清了这背后的循环：agent 改数据库就像改代码——写迁移、跑测试、读报错、再试，
一个会话来回好几轮：

> "That loop only works when the database is something the agent can create,
> migrate, break and recreate without asking anyone, and it breaks down when
> the only Postgres around is a shared staging instance, because a half-applied
> migration from one session becomes the starting state of the next one, and
> a test that passed against yesterday's rows fails against today's."
>
> 这个循环只有在“库是 agent 不用求人就能创建、迁移、弄坏、重建的东西”时才转
> 得动；一旦手头只有一台共享的 staging 实例，它就散架——上一个会话的半截迁移，
> 成了下一个会话的起点；昨天能过的测试，今天挂在今天的行上。

### Databricks 收购 Neon：80% 的库由 agent 创建

这个方向已经有真金白银投过票。[Databricks 收购 Neon 的新闻稿](https://www.databricks.com/company/newsroom/press-releases/databricks-agrees-acquire-neon-help-developers-deliver-ai-systems)披露：

> "Recent internal telemetry showed that over 80 percent of the databases
> provisioned on Neon were created automatically by AI agents rather than by
> humans, underscoring how explosively agentic workloads are growing."
>
> 新闻稿发布时，Neon 近期的内部遥测显示，平台上超过 80% 的数据库由 AI agent
> 自动创建，而不是人——agentic 负载正爆炸式增长。

新闻稿还点出了要害："Agents operate at machine speed and traditional database
provisioning often becomes a bottleneck."——agent 跑得快，传统的建库流程反而
成了瓶颈。Neon 的答案是在 500 毫秒内起一个完全隔离的 Postgres。

编译器的验证跑一遍看输出；Cognition 的 [Devin Bots](https://devin.ai/blog/introducing-devin-bots)
交付 Android 应用时跑了两千多次截图测试。从公开材料看，这两件事都不涉及要
准备、隔离的数据库——16 个 Claude 写出 C 编译器、Devin Bots 交付 Android 应用，
都成立。可订单、支付、
内容这些系统的测试，连不上隔离的数据库就开不了跑。测试放在仓库里还不够：
如果连接信息要找人拿，测试库要管理员手工创建，失败后又要等人清理，agent
仍然只能完成一半工作。人一多就得排期，agent 一多也一样。

## 百万行演示里没有数据库

只看厂商的宣传，容易以为这些麻烦早就被解决了。

[Cursor 展示过](https://cursor.com/blog/scaling-agents)数百个 worker 同时开工，从零写出的浏览器
约 100 万行，Windows 7 模拟器约 120 万行，Excel 约 160 万行。
[Anthropic 的研究员](https://www.anthropic.com/research/building-c-compiler)让 16 个 Claude
并行干了两周，写出约 10 万行的 C 编译器，能编译出可启动的 Linux，也能编译
QEMU 和 SQLite。

这些成果都是真的。但标题里没提的也是真的：它们都是计算密集而非状态密集的软件。
测试就是跑一遍看输出对不对——不用先准备隔离的数据库，也没有别的任务会删掉
测试数据。

现实世界恰好反过来。操作系统和编译器是少数，绝大多数系统——订单、支付、
内容、配置——都要连数据库、索引、缓存、消息队列。演示里省掉的那部分，
正是每天要准备、隔离、清理的那部分。

再翻那些文章，篇幅多半给了架构、协调和行数。Cursor 那篇几乎没提测试；Anthropic
那篇专门讲了一节怎么写测试，但讲的是编译器的测试套件和构建验证，同样不涉及要
准备、隔离、清理的数据库。这不难理解：演示自然挑最能展示并行度的项目。但演示
有一件事是诚实的：并发度本身。数百个 agent 同时写代码是真的；换成订单、支付这类
有状态的项目，就是数百份测试同时要跑，每份都要数据库、索引和缓存——并发度
爆炸，测试资源的争用跟着爆炸。演示恰恰没演的是这一段：agent 会写代码了，谁来
给它们准备测试环境？

## 测试中间件，放在哪儿？

中间件总得有个地方跑。放在开发机上，只有两种放法。共用一套：省事，但回到开头
互相删改数据的局面。各起一套：隔离有了，但数据库、缓存、搜索引擎整套整套地起，
启动要等，CPU、内存、磁盘全按整套算，把 AI 编程带来的效率提升生生吃掉。

那就往外搬？

### 换成远端 sandbox，账单更贵

一种搬法是把 agent 整个搬进远端 sandbox。一位开发者同时运行
50 多个 agent 会话，发现自己的 Mac 成了瓶颈。前面引过 Ubl 的那篇
[报道](https://thenewstack.io/ai-agents-remote-sandboxes/)里，他也谈到几十个 agent
同时跑构建、争用同一台机器，以及把构建和测试移到远端 sandbox 的做法。

远端当然能加机器，但每个 sandbox 仍有自己的资源预算。例如
[E2B 的默认 base 模板](https://docs.e2b.dev/template/base-image)配置是 2 vCPU、512 MiB
内存，可以在构建模板时调整。编程 agent 自家的云端也一样：
[Codex 云端任务](https://learn.chatgpt.com/docs/environments/cloud-environments)的虚拟机，
Plus 档 2 vCPU、8 GiB 内存、8 GiB 磁盘，Pro 档也不过 4 vCPU、16 GiB。
要在里面再跑 PostgreSQL、Elasticsearch 和 Redis，就得给它们另留 CPU 和内存；
而需要的 sandbox 数量往往比传统开发机多得多，单个的规格给高了太贵，给低了又
放不下应用加一整套中间件——瓶颈没有消失。

镜像缓存和快照可以省掉一些安装、下载和启动时间，却不会让运行中的数据库不占内存。
所以，“把 agent 搬到远端”与“怎么供应测试中间件”，仍是两件事。

如果 sandbox 能直接取得共享服务上的独立测试资源，这份复制就没必要发生——
sandbox 里只留应用和测试代码，中间件留在共享服务器，测试要的 schema、索引
按需申请，拿回连接信息就能跑。Windows、macOS 开发者的笔记本同理。

另一种搬法是交给云厂商：直接订阅云托管的数据库，AWS RDS 这一类。可它们不是
为测试而生的，是为生产准备的——高可用、自动扩展、备份——测试多半用不上，
用不上的却照样体现在账单里；多数公司开通它还得走一遍审批，想让 agent 按需
自动开通，基本不可能。

这几条路——开发机上共用、各起一套，搬进 sandbox，或者交给云厂商——思路是一样的：
给服务找一个地方放。可 sandbox 那段的结尾已经露出了另一个方向：中间件留在
共享服务器上不动，测试要的 schema、索引按需申请，拿回连接信息就能跑。服务不动，
把资源分出去。

## Testcontainers：好在哪，卡在哪

按需发资源这件事，现在最常见的做法是 Testcontainers。先说它好在哪。

它把依赖服务写进了测试代码。集成测试连的是真实的 PostgreSQL、真实的 Redis，
不是拿 H2 假装 PostgreSQL；要用哪个服务、哪个版本，声明在仓库里，任何装了
Docker 的机器都能原样跑起来，不依赖某台机器上谁手工装过的库；容器随测试自动
起、跑完自动拆，每次都从干净的状态开始。用不着等人分配数据库，也不用记着回去
清理。数据库、缓存、消息队列、搜索引擎，有镜像就能起。以前靠约定、靠排期、
靠人盯的那一摊事，变成了几行代码。

方向是对的，听上去非常理想，但卡住它的是分出去的粒度：一整套容器。

为什么？因为真要隔离，每个任务就得各起一套。数据互不干扰了，代价是每轮都要
重新启动——Currents 的文章记录过数据库容器冷启动 30–60 秒、镜像预热过也要
5–10 秒——CPU、内存、磁盘也都按整套服务计，一台机器上同时起十几套，就别指望
和单跑一样快。想快一点，就把容器放在测试类、worker 或
[整个测试套件的生命周期](https://java.testcontainers.org/test_framework_integration/manual_lifecycle_control/)
里共用；可共用只是少启动了几次，里面的表、索引和账号并没有因此隔离。隔离就慢，
提速就不隔离，取舍还得测试自己扛，尴尬。

再顺带一提内存这笔账：多数集成测试里，吃 CPU 的是应用和测试代码，中间件占着
内存，却只服务于局部测试路径，实际利用率并不高；每个任务各起一套，等于按份数
复制这份占而少用的内存，集中共享才是高利用率。而内存这轮贵得又很巧，又不是
一时：
[J.P. Morgan](https://www.jpmorgan.com/insights/global-research/artificial-intelligence/dram-memory-shortage-from-ai)
估算 2024 年初至 2026 年末累计涨超 400%；连内存厂商们自己也看不到尽头——
Intel CEO 在 [Cisco AI Summit 上](https://spectrum.ieee.org/dram-shortage)说
"There's no relief until 2028"，[Micron CEO](https://www.tomshardware.com/pc-components/dram/micron-projects-tightening-ram-shortages-through-2028-as-it-generates-record-profit-record-86-25-percent-gross-margin-drives-over-usd53-billion-in-quarterly-profit)
说看不到供需恢复平衡的时点，
[SK 海力士 CEO](https://finance.yahoo.com/technology/articles/sk-hynix-ceo-sees-even-185747698.html)
预期需求超出供给"even beyond 2030"。

Testcontainers 还支持另一种复用，叫
[Reusable Containers](https://java.testcontainers.org/features/reuse/)，跨次运行
保留容器。但它是实验功能，官方注明不适合 CI，部分清理和网络功能尚未完全支持，
隔离问题它也不解决。CI 恰恰是最需要并发的地方，这条路在那儿走不通。

单机撑不住，Testcontainers 还有云端版本 [Testcontainers Cloud](https://testcontainers.com/cloud/)：
容器不在本机起，在云上起，测试代码一行不改。到这一步，“服务不动，把资源分出去”
已经有了雏形：开发机上连 Docker 都不用装，谁要测试，谁领一个容器。它是商业 SaaS，
按云端运行分钟计量，额度和费用见
[官方定价](https://testcontainers.com/cloud/pricing/)。

Cloud 改变的是容器在哪儿起、算力谁出。资源利用率的问题解决了，但速度和隔离
的取舍没解决，还在那里：任务该起多少套还是多少套，只是换了地方起。

所以 Testcontainers 全家——本地加 Cloud——卡在同一个地方：资源是按需发了，
发的却是一整套容器，而不是测试真正要用的那一小份被隔离的数据。

## Kailash：另一条路

前面几条路都在换服务放在哪，Kailash 走的是另一条路：服务不动，把资源分配的
粒度缩到数据本身。

### 服务不动，把资源分出去

**Kailash 是一个测试资源管理器，源码公开、可自托管。** 它把共享服务上可分出去
的资源——PostgreSQL 的 schema、Elasticsearch 的索引、Redis 的库、MinIO 的
bucket、RabbitMQ 的 vhost、Chrome 的浏览器 context——管理成随取随用的一份份。
测试代码或 agent 申请，Kailash 负责创建资源、返回连接信息；任务结束释放，
没执行到清理的由到期回收兜底。

和 Testcontainers 全家（本地 + Cloud）对照：

| 对照点 | Testcontainers（本地 + Cloud） | Kailash |
|---|---|---|
| 分配粒度 | 每个任务一套完整容器 | 共享实例上的一份份数据：schema、索引、库、bucket |
| 服务生命周期 | 容器随测试起停，每轮都要重新启动 | 服务常驻，任务只创建、释放自己的那份数据 |
| 隔离和速度 | 隔离就慢，提速就不隔离 | 两个都要：数据各归各的，服务不用重启 |
| 成本怎么涨 | 随任务数线性堆叠；Cloud 按云端分钟计费 | 随并发占用的份数走，不随任务数复制 |
| 覆盖面 | 有镜像就能起，常见服务有现成模块 | 常见测试中间件在同一套 API 后面，缺的自己写插件 |
| 部署形态 | 本地 Docker；上云是外部 SaaS | 自己部署、自己托管 |

我们实测过：Kailash 分配一个 schema 或索引是百毫秒级；对照从零启动一个
Elasticsearch 实例的分钟级，Kailash 轻量得多。

这个思路也不是 Kailash 独有的。微软的 Cosmos DB 团队给并行 agent 配一次性数据库
环境后总结：一次性环境让测试状态从"碰巧依赖上一个任务写了什么"，变成每个任务
的显式输入。Currents 的文章推荐的也是每个 worker 一个独立数据库，只覆盖 Postgres
一种；Neon 提供的是 Postgres 一种数据库的秒级创建。Kailash 把同样的思路做成
覆盖面更广的通用服务，铺到已有的 PostgreSQL、Elasticsearch、Redis 等一整排
中间件上。

### 测试资源，随取随用

再回头看，一路的瓶颈其实是同一个：测试要的数据库、索引这些资源，准备慢、隔离难、
清理靠人。共享一套，测试互相踩；各起一套，重且慢；塞进 sandbox，放不下；全交给
CI，反馈晚一拍；留给 agent 自己拿，又拿不到。Kailash 把这些资源变成随取随用的
一层：申请即得、用完即走、漏掉的清理由到期兜底，开发机、sandbox、CI、agent 用
的是同一套接口。下面是它具体提供什么。

**支持的服务，和每份资源是什么**

| 服务 | 一份资源是 | 支持 |
|---|---|---|
| PostgreSQL | 独立的 schema，自带专用账号 | 种子数据、快照、凭证组 |
| MySQL | 独立的 database，自带专用账号 | 种子数据、快照、凭证组 |
| Elasticsearch | 独立的索引 | 索引定义、索引模板、种子数据、快照、凭证组 |
| Redis | 独立的 db 或 key；Kailash 提供专门的 Redis Proxy 支持三档隔离，其中两档经代理 | 种子数据、快照 |
| MinIO | 独立的 bucket | 对象种子、快照、凭证组 |
| RabbitMQ | 独立的 vhost | 拓扑声明、快照、凭证组 |
| Hatchet | 独立的 tenant，带专用 token | 快照（只能回滚同一个 tenant，不能当模板分发） |
| Chrome | 独立的浏览器 context，经 CDP 连接 | 隧道回连本机 |

**一份资源的一生**

| 步骤 | 做什么 |
|---|---|
| 申请 | 指定服务类型和这次测试的标识。可以同时带上种子数据或一份快照，拿到手就是可用的状态 |
| 放置 | 按健康、版本、容量挑实例；可以指定版本（如 MySQL 8.4） |
| 拿连接信息 | 返回结构化的主机、端口、库名，以及给各种客户端现成的连接串 |
| 准备数据 | 申请时带种子数据；或在已创建的资源上单独执行种子数据；或存成快照，之后从快照申请新的资源 |
| 释放 | 资源和它的专用账号一起删除 |
| 忘了释放 | 到期自动回收；引擎重启不丢状态 |

**隔离与复用**

| | 做法 |
|---|---|
| 资源隔离 | 每份资源一个随机名字、一套专用账号，客户端拿不到实例的管理员账号 |
| 访问控制 | 权限分开，只能操作自己的资源和快照；别人的资源返回 403，别人的快照返回 404 |
| 多租户 | 按租户放置，一个租户的资源不会落到另一个租户的实例上 |
| 共用登录 | 被测应用只认一组账号时，多份资源可以加入同一个凭证组（这对测试 SaaS 应用很有用） |
| 数据复用 | 快照分两种：随资源一起删的基线，和留作模板、可反复分发的 |

**怎么接进来**

| 使用方 | 方式 |
|---|---|
| 测试代码 | Java、Python、TypeScript、JavaScript、Go、Rust 六种客户端，由 OpenAPI 生成 |
| JUnit、pytest | 现成的扩展和 fixture：申请、准备、释放都接管 |
| 其它语言 | 直接调 REST API |
| AI agent | MCP 服务端（16 个资源管理工具）加官方 skill，申请、查看、清理都能自己做 |

### 插件：官方覆盖不到的，自己接

官方插件目录会持续扩展，但再全也不可能覆盖所有中间件。所以 Kailash 的每一类
资源都是插件，官方那八类用的是同一套插件机制，没有谁是写死在核心里的。

这意味着两种接法。

一种是大家常见的中间件，官方还没做的，谁先用到谁写一个，写完可以分享出来——
AI 时代，这不是难事。

另一种是公司内部专有的中间件。自研的配置中心、内部的消息总线、老系统专用的
存储——这些外人不会替你写，但测试同样需要隔离的环境。写一个只在自己公司里
用的插件，它们就能和 PostgreSQL、Redis 一样被申请、被释放、被到期回收，
不用再靠手工准备。

写一个插件要做什么、能得到什么：

| | |
|---|---|
| 要写的 | 两个 jar：一个 SDK jar 描述申请参数，一个驱动 jar 执行特定类型资源的创建、释放等具体操作 |
| 不用碰的 | 引擎核心；申请、放置、超时回收、访问控制、审计，那些都是引擎的事情，是现成的 |
| 一并得到的 | 统一 API、六种语言客户端、MCP 工具和 skill |
| 要自己写的 | 怎么在这种服务上建资源、加载种子、打快照数据——驱动里的这些操作由插件实现，这类服务不支持的就声明不支持 |
| 从哪开始 | 仓库里带一个不需要任何容器的最小示例插件，照着它改 |

回到开头那组 agent：每个任务拿到自己的 schema、索引，把连接信息交给各自的
被测程序。准备数据不必约时间，清理不会删掉别人的资源，CI 的并发也不再被
数据库实例数卡住。

**AI 把写代码的并行度提了上来。测试环境的并行度，交给 Kailash。** 下一步：
[快速开始](../../getting-started/quickstart.zh.md)。
