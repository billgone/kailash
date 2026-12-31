> 中文翻译版本，仅供 review 对照；可加载的 skill 真源是同目录的 **SKILL.md（英文）**，两者内容保持一致，改英文时同步本文件。

---
name: kailash-plugin-dev
description: 编写或修改 kailash 插件（新增一种资源 category）——sdk+driver 两个 jar、SpecModule/SlotDriver 注册、23 方法两阶段 driver 契约（19 个抽象方法 + supportsAgent/performsInlineSeedProvision/validateInstanceDeclaration/reconcile 四个 default；ShellRequest 管理员凭证 vs SeedRequest slot 凭证）、打包与 /plugins 加载（Kailash-Sdk-Version manifest、启动对账）、四级测试。新增 kailash category 或修改插件的 acquire/provision/snapshot/restore/probe/reconcile 行为时使用。
---

# kailash-plugin-dev

如何教 kailash 一种新资源 category（或改一个既有插件的行为）。插件是一对进程内 jar，引擎通过两个标准
注册机制发现它——kailash core 永远不变。本 skill 是工作契约；权威参考是 docs site 的
[Plugin Development](https://billgone.github.io/kailash/plugin-development/anatomy/) 章节（解剖 → SPI 契约
→ 打包与挂载 → 测试）和第一方源码，尤其是 `plugins/kailash-plugin-demo`（内存态、零容器——照抄的模板）。

## 你要建的东西

一个 Maven 聚合模块、两个嵌套子模块、两个 jar：

```text
your-plugin/                              # 聚合 pom（packaging=pom，无 jar）
├── pom.xml                               # modules = sdk + driver
├── your-plugin-sdk/                      # 契约 jar：DTO + SpecModule 报到单
│   └── src/main/
│       ├── java/.../YourSlotSpec.java        # @JsonTypeName("yourcat") extends SlotSpec
│       ├── java/.../YourSeedSpec.java        # @JsonTypeName("yourcat") extends SeedSpec
│       ├── java/.../YourSpecModule.java      # implements SpecModule（+ 翻译器）
│       └── resources/META-INF/services/
│           └── com.wxcount.kailash.sdk.spi.SpecModule
└── your-plugin-driver/                   # 运行时 jar：SlotDriver + 自动配置
    └── src/main/
        ├── java/.../driver/YourSlotDriver.java
        ├── java/.../driver/YourPluginAutoConfiguration.java
        └── resources/META-INF/spring/
            └── org.springframework.boot.autoconfigure.AutoConfiguration.imports
```

- **sdk jar** 只依赖 `kailash-sdk`；消费方（client、IT）依赖它来写正确的 `spec.category` 载荷。
- **driver jar** 依赖 sdk jar + 你的基础设施客户端库；引擎只是编译期的看门（`@ConditionalOnClass`
  名字符串），实践中是 test scope。
- 命名：聚合模块 `kailash-plugin-<cat>`，子模块 `-sdk` / `-driver`；sdk 类在
  `com.wxcount.kailash.plugin.<cat>`，driver 类在 `...<cat>.driver`；`categoryId()` 和
  `@JsonTypeName` 带同一个 category 字符串。

## 两个发现通道（没有第三个）

| 面 | Jar | 发现方式 | 注册什么 |
|---|---|---|---|
| `SpecModule` | sdk | `ServiceLoader`（`META-INF/services/com.wxcount.kailash.sdk.spi.SpecModule`，每行一个全限定类名） | spec 类 + 翻译器 + 文档 |
| `SlotDriver` bean | driver | Spring Boot 自动配置（`AutoConfiguration.imports`） | 行为 |

不在 services 文件里的 `SpecModule` 不存在（旧的 `@Bean SpecModule` 接线已删除）。两个 driver 用同一个
`categoryId` 启动即失败。

## 两阶段请求模型

引擎从不把消费方的原始 spec 直接递给你的 driver——它把每个操作拆成两类请求，让管理员凭证和消费方内容
永远不可能出现在同一个方法里（方向写错是编译错误）：

- `ShellRequest`——**管理员凭证**（携带解析好的 `InstanceHandle`）。第一阶段：`acquire`、
  `deprovision`、`snapshot`、`restoreSameNamespace(ShellRequest, ref)`、
  `restoreCrossNamespace(ShellRequest, ref)`、`probeLogs`。它的 `ShellSpec` 只带 shell 参数
  （`precreateResource` / `requestedCredentials` / `version` / category 选项）——没有任何字段能携带
  SQL、JSON 文档或其他消费方内容。
- `SeedRequest` + `SeedPayload`——**slot 凭证 + 消费方内容**。第二阶段：
  `provision(SeedRequest, SeedPayload)` 和两对 restore 的 `SeedRequest` 半边。

经验法则：吃 `ShellRequest` 的方法以实例管理员身份跑；吃 `SeedRequest` 的方法以 slot 自己的用户身份跑。

## DTO

`SlotSpec` 子类带 `@JsonTypeName("yourcat")`（discriminator 的唯一来源）、`resourceName(slotId)` 给初始
资源名、`seed()` 返回你的 `SeedSpec`（null = 没有 seed）。消费方都能设的基础字段——要么支持，要么
fail-fast 报 400，绝不静默忽略：

- `requestedCredentials`——加入一个凭证组
- `precreateResource`——三态（null = driver 默认，true/false = 消费方覆盖）
- `version`——对照 `supportedVersions()` 校验，同时是放置过滤条件
- `timeoutSeconds`（必填）/ `callerApp` / `callerRun`——引擎元数据，driver 里永远不读
- `seed()`——null 表示该 category 没有 seed

## SpecModule

纯元数据、零容器依赖：`slotSpecType()` / `seedSpecType()`（默认 null）、`connectionType()`——本
category 的 driver 在 acquire 时写回的 `ResourceConnection` 具体子类（标 `@JsonTypeName`；engine、
agent、slot 行 JSON converter 三处都从它注册）——`urlsOf(connection, credentials)`，在出口给消费方
现算 `urls` 键集（委托你子类的 `deriveUrls`；拼装/编码/脱敏走 sdk 共享的 `ConnectionUrls` 工具——
绝不自写编码器；无密键不含凭证，`Auth` 后缀键带凭证）、
`toShellSpec(SlotSpec)` / `toSeedPayload(SlotSpec)` 翻译器（非法标识符在这里拒——翻译期就 fail-fast，
永远到不了 driver）、`payloadType()`（默认 null：在两个 JSON mapper 上注册的二阶段 payload
子类）、`resourceSlotCount()`（默认 0：位化资源域大小；正数 `n` 声明资源位为 `[0, n)`，引擎据此
挑最小空闲位）、`requiresBareHttpEndpoint()`（默认 false：本 category 只接受裸
`http(s)://host:port` 时覆写为 true——scheme 小写、端口显式 1-65535、无 userinfo、无 path/query/fragment（单个尾斜杠容忍）；`agent.register` 会以带 `httpStatus`、`messageKey`、`message` 的 JSON-RPC 错误响应整次拒绝坏形态。控制面约 5 秒后关闭连接；agent 将原因打一条 WARN、停止注册，进程继续运行且健康端点只返回 `DOWN`，修正后重启（MinIO 即如此））、`description()` / `usage()`——这两个喂给
`GET /api/categories/{cat}` 和 `describe_category` MCP 工具，所以是写给消费方看的。

connection 子类是值对象：`equals`/`hashCode` 必须**全字段**实现（`getClass()` 判型，基类
`scheme`/`host`/`port` 三字段经 getter 比较——基类两个方法都不声明），且必须带与 spec 鉴别名一致的
`@JsonTypeName("yourcat")`。

## SlotDriver——契约（23 个方法，四个 default）

19 个抽象方法 + 恰好四个接口 default（`supportsAgent()`、`performsInlineSeedProvision()`、
`validateInstanceDeclaration()`、`reconcile()`）。前三个声明能力/校验行为，`reconcile()`
默认拒绝。每个 default 都是明确答复，绝不是静默兜底。抽象方法那边，"这个 category 没有这一步"要用带注释的
空方法体显式声明，绝不是静默继承的空操作。

身份与容量：

- `categoryId()`——必须等于 DTO 的 `@JsonTypeName`（启动对账会查）
- `maxCapacity()`——单实例容量上限（注册时校验 1 ≤ capacity ≤ maxCapacity；redis 固定 16，即数据库个数）
- `supportedVersions()`——精确或 `N.*` 模式（`"8.*"` 匹配 `"8.4"`，不匹配裸 `"8"`）；空清单 = 无版本
  概念。引擎校验 spec.version 并按它过滤放置候选实例。

能力声明（全部抽象）：

- `requiresInstances()`——仅无实例 category（demo）返回 false；此时 `slot.instance()` 为 null，你的
  `AcquireResult` 必须自己写 connection（demo 即基础字段全 null 的子类）
- `requiresAdminCredentials()`——仅接受无认证实例时返回 false（driver 把 null 当无认证）
- `pickResourceSlot(Collection<String>)`——纯函数，在引擎事务内调用，传入该实例上已被占用的资源名；
  `OptionalInt` = 要分配的空闲槽位（redis：db 序号），空 = 资源名随机派生
- CDP 能力**不再是** `SlotDriver` 的方法——relay 改写钩子由 driver jar 里经
  `META-INF/services`（ServiceLoader）注册的 `CdpRelayHooksProvider` 提供；没有 provider 时
  relay websocket 端点对该 category 答 501。chrome 插件是唯一的第一方实现
- `probeInstanceHealth(InstanceHandle)`——实例级探测，供注册校验链和实例列表消费（Elasticsearch
  `GET _cluster/health`、PostgreSQL `SELECT 1`、redis `PING`，或普通端口用 sdk 助手
  `InstanceTcpProbe.probe(endpoint, 2000)`）。复用按实例缓存的连接——每次探测新建连接是连接泄露的成因。

四个接口 default（明确答复，绝不静默兜底）：

- `validateInstanceDeclaration(InstanceHandle)`——default 只校验 instance 非 null，无 category 额外规则。agent
  启动时、首次 register 前在本地调用；坏申报抛 `BadRequestException`，让启动 fail-fast，
  不进入重连循环。MinIO 覆写它，要求裸 `http(s)://host:port` endpoint：scheme 必须小写、端口
  显式且在 1-65535、不带 userinfo，path 为空或只有 `/`，不带 query/fragment；driver 在探测前也做同一检查。
- `supportsAgent()`——default `true`（"欢迎 BYOC 实例"，既有 driver 零改动）。仅当 slot 交付在 agent
  申报的裸实例上真的跑不通时才覆写为 `false`（redis-pinned/redis-ns 就是——它们的交付依赖栈内 proxy
  及其管理面）。该覆写如今只是声明性的：注册闸门不再读它（agent-only 拓扑下 `agent.register` 是唯一
  注册通道），注册照样成功——申报错的裸实例会在 acquire 时 fail-fast，因为 driver 在那里要求栈内
  管理面属性（`CamelliaInstanceAttributes`），裸 agent 宿主给不出来。
- `performsInlineSeedProvision()`——default `false`，第一方全量契约（进程内 driver、内嵌 kernel、远端 agent
  dispatcher 都按它运行）：裸 acquire 后由引擎续调显式 `provision`。远程 ACQUIRE 只建壳并回报真实写回，引擎先把
  真实 resourceName/credentials/connection 持久化到 ALLOCATING 行，再派发独立 PROVISION——PROVISION 在飞时崩溃
  sweeper 仍能按真实资源名清理。只有 acquire 自身内联灌数的 driver 才覆写 `true`，引擎对该实现跳过续调（防双灌）。
- `reconcile(InstanceHandle, Collection<Slot>)`——default 抛 `InternalErrorException`
  （`sys.illegal_state`，"本 category 不支持对账"）。覆写它来实现实例级对账：引擎**启动时跑一次、
  之后周期性跑**，把该实例全部未删的 slot 行交给你。你检查基础设施侧，把事实装进 `ReconcileResult`
  返回（`missingResourceSlotIds` / `deletedRouteSlotIds` / `deletedAclUsernames` /
  `helperUserRestored`）。规则：只报告——把上报的 slot 翻成 FAILED 的是**引擎**（条件更新，只动
  ALLOCATED/PROVISIONED 行；缺失的凭证不重建），绝不是 driver；**幂等**（引擎会循环调用）；
  **数据源 fail-closed**（任一数据源读不出来 → 抛异常中止本轮——残缺的存活清单会让引擎删掉活的基础
  设施）；**单写者**（引擎保证该实例上没有 acquire/release 与之交错）；孤儿数据清理必须跳过活 slot
  仍占用的资源。

生命周期第一阶段（管理员，`ShellRequest`）：

- `acquire(ShellRequest)`——先清掉同名的残留资源，建空壳（index/schema/数据库/bucket/vhost）+ slot
  凭证。返回 `AcquireResult(credentials, resourceName, connection)`——`connection` 是本 category 完整的
  `ResourceConnection` 子类，由你自己从 `req.instance().endpoint()` / `req.instance().managementUrl()`
  构造（engine 不解析实例地址、不知道任何 category 的连接规则；record 上 connection 可空的形态只给测试
  夹具用）。
  **失败自清理**：抛异常前，拆掉本次已建的全部半成品资源——引擎的事务回滚只能撤销 meta DB 行。
- `acquireWithSnapshot(ShellRequest, SeedPayload, snapshotRef)`——模板分发；标准实现是一行委托给
  `SlotDrivers.acquireWithSnapshotComposition(...)`（建壳 → 跨命名空间 restore 管理员步 → 跨命名空间
  restore slot 步 → 有 seed 内容再 provision；任何失败先 deprovision 壳再抛）
- `deprovision(ShellRequest)`——release / 超时回收 / sweeper 对账 / provision 失败清理时都会调。
  **必须幂等**：对已删除的资源重复调用要作为无操作成功。
- `snapshot(ShellRequest)`——管理员、纯读；返回引擎会持久化、restore 时原样传回的引用串。故意不支持的
  category 抛 `UnsupportedOperationException`——这是合法的契约形态。
- `restoreSameNamespace(ShellRequest, ref)`——回滚的管理员步：用硬编码命令（`TRUNCATE` / `FLUSHDB` /
  ...）重置 slot 自己资源的数据面。你的 category 没有管理员步 → 带注释的空方法体。

生命周期第二阶段（slot 凭证，`SeedRequest`）：

- `provision(SeedRequest, SeedPayload)`——建结构（幂等）+ 灌种子；`payload == null` 是无操作。引擎保证
  每个 slot **最多一次**，只经由三条互斥路径：裸 acquire 后由引擎独立调用（真实写回已持久化；driver 声明
  `performsInlineSeedProvision() == true` 时跳过）、slot 处于 ALLOCATED 时经 provision 端点（重复调用被引擎
  409 拒，根本到不了你）、或 `acquireWithSnapshot` 组合在快照恢复后调用。
- `restoreSameNamespace(SeedRequest, ref)`——回滚的 slot 步：从自包含的快照载荷重建结构 + 重载数据。
  没有 slot 步 → 带注释的空方法体。引擎总是先调管理员步，再调 slot 步。
- `restoreCrossNamespace(ShellRequest, ref)` / `restoreCrossNamespace(SeedRequest, ref)`——分发两步，
  只被 `acquireWithSnapshot` 调用，往一个刚建好的空资源里填。不支持 → 抛
  `UnsupportedOperationException`，引擎把它翻译成明确的 501 `SLOT-1020`——绝不伪装成内部错误。

探测（只读、按需）：

- `probeHealth(Slot)`——基础设施侧失败（不可达、命令报错）→ 返回**不健康结果，不要抛**；slot 的实例
  解析不出来 → 让 `InstanceCatalog` 的 `BadRequestException` 原样传播（吞掉它等于把运维损伤伪装成正常健康态）
- `probeLogs(ShellRequest, page, size, query)`——分页、可过滤；多数第一方 driver 返回空页或有限页；
  没有日志的 category（chrome）抛 `UnsupportedOperationException`
- `probeStats(Slot)`——docCount/大小等；哨兵式（失败时 `docCount = -1`）或抛异常式；两种式子里解析
  失败都传播

## 消费已注册的实例

实例由部署方拉起并注册；driver 只消费——插件 jar 里根本没有容器生命周期代码。

- 每个 `ShellRequest` 都带 `req.instance()`——完整的 `InstanceHandle`（name/category/version/
  endpoint/managementUrl/adminCredentials/attributes）。用 endpoint + adminCredentials 建你的 client；
  handle 永远不出服务端进程。
- `slot.instance()` 是脱敏的 `InstanceDescriptor`（无凭证；出站视图里 `healthy`/`activeSlots` 是固定
  占位值）——只用于名字和展示。
- slot 级探测自己解析真 handle：`catalog.require(category, slot.instance().name())`。无兜底——实例没
  注册就抛 `BadRequestException`，引擎把该 slot 标 FAILED 等人工重试。`find` 是 `Optional` 变体；
  `list(category)` 枚举一个 category 的全部注册。
- 放置（引擎侧，你的 `acquire` 之前跑）：快照源钉住 → 凭证组亲和 → 健康过滤 → 版本过滤 → 活跃 slot
  最少。没有健康的合格实例 → 503 `NO_AVAILABLE_INSTANCE`，不留 slot 行。
- 凭证组按 `(category, instanceName, tenantId, username)` 四维键——同名组在不同实例或租户上是*不同*的组。
  注入 `CredentialGroupMembership`，不要在 driver 内建注册表。共享组调用
  `join(credentialGroupId, slotId, requestedPassword)`；只有 `CREATE` 分支调 `confirm(...)`；删净本 slot
  资源后调 `leave(credentialGroupId, slotId, accountCreated)`。`IN_PROGRESS` 转成
  `ConflictException(SLOT_TRANSITIONAL)`。派生组（`credentialGroupId == null`）三次都不调。
- client 缓存按 `InstanceHandle` 记录本身键（它是全字段值类型——用新 endpoint/凭证重新注册会产生新
  handle → 缓存自愈）。按名字缓存会在重新注册后继续用旧 client：健康探测撒谎、活 slot 一直打旧连接直到
  重启。连接池 `minimumIdle = 0` + 短 `idleTimeout`（第一方插件用 60s），让被换出的条目真释放连接。

## Spring 接线

```java
@AutoConfiguration
@ConditionalOnClass(name = "com.wxcount.kailash.engine.KailashEngineAutoConfiguration")
public class YourPluginAutoConfiguration {
  @Bean
  YourSlotDriver yourSlotDriver(InstanceCatalog catalog) {
    return new YourSlotDriver(catalog);
  }
}
```

`@ConditionalOnClass` 用引擎类的**名字符串**（无编译期引擎依赖；只拉你 sdk jar 的消费方自然跳过自动
配置）。driver 暴露为 `@Bean`，绝不 `@Component`。`InstanceCatalog` / `CredentialGroupMembership` bean 由
引擎在时提供——无需额外接线。

## 打包与加载

- **Manifest**：每个插件 jar 声明 `Kailash-Sdk-Version`（maven-jar-plugin `manifestEntries`，在根 pom 的
  `pluginManagement` 里统一注入）；引擎拒绝在 different **major** 版本上启动。该值作为 `sdkVersion`
  暴露在 `GET /api/categories` 上。
- **Thin jar**：与 kailash 共享的库（spring/jackson/wxcount/...）用 `provided` scope 或经
  `kailash-sdk` 传递——镜像已提供且按文件名去重，不要再打包一遍。插件自有的第三方库作为 runtime jar
  放进挂载的插件目录（整个目录上 classpath）。私有依赖与镜像内库版本冲突会在启动时被拒（第 3 阶段）——
  逃生门是 maven-shade-plugin **relocation**（保留 manifest 项并用 transformer 合并
  `META-INF/services`）。
- **部署**：构建 jar → 把 jar（含私有 runtime 依赖）丢进 compose 文件旁的插件目录 → 解开 kailash 服务上
  的 `#- ./plugins:/plugins:ro` 注释 → 重启栈（down + up）。只在重启时加载：无热加载、无热卸载。绝不要
  往 `/plugins-builtin` 上挂载——docker mount 会遮住镜像内置插件。
- **重启后**：新 category 默认 disabled——设 `kailash.plugin.<cat>.enabled` env 基线或翻 enable 端点
  （ROOT）；用 `GET /api/categories` 验证插件加载成功（出现 = 启动对账全过）；除非无实例 category，
  注册实例（`PUT /api/categories/{cat}/instances/{name}`，ROOT：endpoint/managementUrl/
  adminCredentials/capacity/version/attributes）。

## 启动对账（fail-fast，三阶段）

| 阶段 | 规则 | 结果 |
|---|---|---|
| 1 契约 | category id 撞号（两个 driver，或两个 SpecModule，同 id）/ driver 没有 SpecModule 报到单 / `categoryId()` ≠ `@JsonTypeName` | 拒绝启动 |
| 1 降级侧 | SpecModule 注册了但没有 driver bean（例如只挂了 sdk jar） | warn——category 可见但 acquire 失败 |
| 2 manifest | driver jar 的 `Kailash-Sdk-Version` major ≠ 引擎的 sdk major | 拒绝启动 |
| 3 classpath | 同一 artifact 在一条 classpath 上多个版本 | 拒绝启动 |

把"启动即绿"当交付门禁；拒启动会点名抓住问题的那条规则。

## 测试（四级）

**第一级——driver 单元测试。** driver 就是普通类：`new YourSlotDriver(...)` 配 Mockito 的
`InstanceCatalog`（或一个小小的固定 handle 实现）+ `new InMemoryCredentialGroupMembership()`（来自
`kailash-test`）。照抄
`DemoSlotDriverTest` 和 sdk 模块的 `DemoSlotSpecJsonTest`（`@JsonTypeName` 过 mapper 的往返）。

**第二级——sdk harness 的 driver 契约 IT。** 纯 JUnit 5 + 真 Testcontainers，零 Spring 注解：
`DriverContractHarness.builder()...build().run()` 按引擎真实两阶段调用序（11 步：元数据 → acquire
→ provision → 探针 → 快照 → 回滚两步 → 分发 → 幂等 deprovision → 毒 seed 的 abort 腿）驱动你的
driver，每步之后做通用契约断言；类目专属的数据面检查放进 `onProvisioned` / `onRestored` /
`onDeprovisioned` 钩子（签名 `(slotId, AcquireResult)`——数据面连接由你自己打开）。harness 在
`kailash-sdk` 的 test jar 里（`<classifier>tests</classifier>`，包
`com.wxcount.kailash.sdk.test.harness`）；完整用法见 docs-site 的 testing 页；pg 插件的
`PgDriverContractIT` 是参考实现。无引擎、无 Spring context、无 meta DB、无 REST——这是 driver
作者的快速反馈环。

**第三级——引擎集成 smoke。** 每 driver 恰一个 smoke 类：`<Cat>SlotLifecycleIT` 继承
`AbstractKailashRestIT`——随机端口起全引擎、你的插件被自动发现（与生产同一套 classpath
自动配置）、`rest` `TestRestTemplate` 以每套件用户认证（ROOT 专用端点用 `rootRest()`）、
`@BeforeEach` 里 `enableAllCategories()`、`@AfterEach` 里 `resetMetaDb()`、真 SQLite
meta DB（Flyway + JPA——完整持久化路径，不是假货）。只钉第二级看不到的东西：装配/发现、引擎对
driver 返回值的处理（资源名写回、connection 落库 + 出口现算 urls、状态机、REST 状态码）、acquire-abort 失败腿
（零 meta 行 + 零基础设施残骸）、sweeper/超时清扫时序、引擎侧持久化与日志脱敏。用
`@Import(RecordingDriverConfiguration.class)` 钉引擎调用序（把每个 driver bean 包成记录代理——
driver 必须按**接口**注入，代理只实现 `SlotDriver`），按 slot id 过滤记录，与 harness 用的同一组
`TwoPhaseSequence` 常量比对。池支持的 category 用
`KailashInstanceFixtures.register(rootRest(), cat, name, registration(version, endpoint, credentials,
capacity))` 注册实例（幂等 upsert；注册信息在 `resetMetaDb()` 后存活）；真实基础设施是 IT fixture 的
事——第一方插件在 `src/it` 里起一次性 Testcontainers。想零容器起步，demo 的 instance-mode 在测试里把
无实例 driver 翻成池支持模式，练放置、容量和健康门控。

**第四级——黑盒 e2e**（可选）：每个第一方插件都带一套，用纯 HTTP 打容器化栈。

```bash
# 单元测试（driver + sdk 模块）——:artifactId 坐标形态不受目录位置影响
./mvnw test -pl :kailash-plugin-yourcat-driver,:kailash-plugin-yourcat-sdk

# driver 契约 IT（第二级——经 harness 直调 driver，无引擎）
./mvnw test-compile failsafe:integration-test -pl :kailash-plugin-yourcat-driver \
  -Dit.test=YourCatDriverContractIT failsafe:verify

# 引擎集成 smoke（第三级——必须 test-compile 先行；failsafe 不重编译，旧 class 会给出假绿）
./mvnw test-compile failsafe:integration-test -pl :kailash-plugin-yourcat-driver \
  -Dit.test=YourSlotLifecycleIT failsafe:verify
```

IT 需要本地 Maven 仓库里有 `kailash-app` / `kailash-test`（harness 还需要 `kailash-sdk` 的 test
jar）：clone 后对这些模块跑一次 `./mvnw install -DskipTests`。

## 边界

- driver 绝不在生产代码里起容器、管容器——测试层才干这事。
- 无热加载：jar 变更要重启栈。
- 不支持的操作抛 `UnsupportedOperationException`（引擎 → 501 `SLOT-1020`）；绝不假成功或静默无操作。
- 不支持的 spec 非空值 fail-fast 报 400——绝不静默忽略。
- 管理操作（实例注册、enable/disable、用户管理）是 ROOT REST 端点——插件绝不代替部署方执行它们。
