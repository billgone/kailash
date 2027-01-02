---
tags: [plugin-dev]
---

# SPI 契约 { #spi-contract }

实现插件时，最常需要查的是：请求里有哪些字段、操作用谁的凭证、失败后谁负责清理。
这些约定集中在两个接口：sdk 的 `SpecModule` 声明类型和翻译入口，driver 的
`SlotDriver` 执行操作。下面按实际编写顺序说明。

`SpecModule` 是元信息对象，不是注册文件；sdk jar 的 ServiceLoader 文件列出实现类，
宿主据此加载它。模块怎么拆见[插件结构](anatomy.zh.md)，怎么加载见[打包与加载](packaging-loading.zh.md)。

两个 SPI 面、两条发现通道——刻意不同：

| SPI 面 | jar | 发现方式 | 登记 |
|---|---|---|---|
| `SpecModule` | sdk | `ServiceLoader`（`META-INF/services/...`） | spec 类 + 翻译器 + 文案 |
| `SlotDriver` bean | driver | Spring Boot auto-configuration（`AutoConfiguration.imports`） | 行为 |

## 两段式请求模型 { #the-two-phase-request-model }

先分清哪一步是管理资源，哪一步执行 slot 内容。两个请求类型帮你表达这个分工，
**但不会在编译期强制权限隔离**；driver 仍要校验输入，并选择正确的执行身份：

- `ShellRequest` 用于 `acquire`、`deprovision`、`snapshot`、
  `restoreSameNamespace(ShellRequest, ref)` 和 `probeLogs` 等管理操作。其 `ShellSpec spec`
  只描述资源创建参数；另一个 `consumerSpec` 字段携带完整消费方 spec，用于调度传输。
  不得因为它可读就用 admin 身份直接执行其中的 SQL、文档等内容。
  `credentialGroupId == null` 表示派生组，不调用任何凭证组成员操作；只有非 null 的 id 才会
  启用 `CredentialGroupMembership`。`credentialGroupId` 与 `slotId` 是两个独立标识，
  不能互相推导。5、6、7 参构造器保持原有参数，并把 `credentialGroupId` 默认为 `null`；
  规范构造器是 8 参，在 `tenantId` 之后增加该字段。共享组且 `tenantId == null` 时，
  显式使用 8 参构造器同时传入这两个值。
- `SeedRequest` + `SeedPayload` 用于 `provision` 和恢复的 slot 步，消费方内容用
  `slotCredentials` 执行。`SeedRequest.instance` 也可以包含完整实例句柄，供 driver
  执行经过校验的管理代办操作，例如 Elasticsearch 先校验 index template，再用管理连接安装；
  索引配置与文档仍通过 slot 连接执行。

完整的 `InstanceHandle` 由 agent 从本地实例目录补入。管理凭证留在 agent，
不由控制面持有，也不通过消费者 REST 响应公开。两种请求类型明确职责，但权限安全仍依赖
可信 driver 遵守校验和执行身份约定。

## DTO：`SlotSpec` / `SeedSpec` { #dtos-slotspec-seedspec }

```java
@JsonTypeName("yourcat")               // 鉴别名单一源——engine 注册、消费方
                                       // 写 spec.category 都读它
public class YourSlotSpec extends SlotSpec {

  @Override public String category() { return "yourcat"; }

  @Override public String resourceName(String slotId) {
    return "yourcat-" + slotId;        // 初始资源名；acquire 可经
  }                                    // AcquireResult.resourceName 覆盖

  // 你的参数字段（getter 要让 Jackson 可见）+ seed 子规格：
  @Override public YourSeedSpec seed() { return seed; }   // null = 无 seed
}

@JsonTypeName("yourcat")               // seed 鉴别名可与 slot 同名
public class YourSeedSpec extends SeedSpec {   //（defaultImpl 对齐）
  // 你的 seed 字段（如 seedSql / entries / documents）
}
```

公共字段已由 `SlotSpec` 提供，不需要在每个插件重复声明。逐项决定你的 driver 支持什么；
不支持的字段传了非 null 值时，返回明确的 400，而不是忽略后继续：

- `requestedCredentials`——加入凭证组（可选，见
  [凭证组](../guides/credential-groups.zh.md)）。
- `precreateResource`——三态（`null` = driver 缺省，`true`/`false` = 消费方覆盖）；只有可物化主资源的 driver 有意义。
- `version`——期望的资源版本，按注册版本清单（各 agent 上报的自己本地 driver `supportedVersions()`）校验并作放置过滤
  （[版本](#capability-declarations)）。
- `timeoutSeconds`（必填）、`callerApp`、`callerRun`——消费方必填的审计元数据；driver 里永远不读它们。
- `seed()`——seed 子规格；`null` 表示该 category 无 seed。
- `pool`——可选的 `{ "empty": Boolean, "initialized": Boolean }`。每个值三态：`null` 跟随服务端和
  agent 配置，`false` 本次明确不用该层，`true` 本次明确要求使用且不得静默退回同步路径。
  `pool` 不参与幂等等价判定。

## `SpecModule` 元信息声明 { #the-specmodule-report }

`SpecModule` 是纯元数据——「category → spec 类」加翻译入口——零容器依赖。engine 经
**ServiceLoader** 发现它，这是**唯一**通道：旧的 `@Bean SpecModule` 装配已删除；不在 services 文件里的
SpecModule 等于不存在。

```java
public class YourSpecModule implements SpecModule {

  @Override public Class<? extends SlotSpec> slotSpecType() { return YourSlotSpec.class; }

  @Override public Class<? extends ResourceConnection> connectionType() {
    return YourConnection.class;   // 本 category 的 ResourceConnection 具体子类，@JsonTypeName("yourcat")
  }

  @Override public Map<String, String> urlsOf(ResourceConnection connection, SlotCredentials credentials) {
    // urls 在出口由持久化 connection + 本次凭证现算；委托本插件子类：
    // return ((YourConnection) connection).deriveUrls(credentials);
    //（拼装/编码走 sdk 共享的 ConnectionUrls 工具——不自写编码器）
  }

  @Override public List<GaugeFieldDoc> gaugeFields() {
    // 缺省为 List.of()；需要文档化 InstanceHealth.gauges 上报的键时覆写
    return List.of();
  }

  @Override public Class<? extends SeedSpec> seedSpecType() { return YourSeedSpec.class; }

  @Override public ShellSpec toShellSpec(SlotSpec spec) {
    // 消费方 spec → 阶段一壳参数；非法标识符在这里拒绝
    //（翻译这步 fail-fast——到不了 driver）
    return YourSpecTranslator.toShellSpec((YourSlotSpec) spec);
  }

  @Override public SeedPayload toSeedPayload(SlotSpec spec) {
    return YourSpecTranslator.toSeedPayload((YourSlotSpec) spec);  // null = 无内容
  }

  @Override public String description() { /* 一句话：这个资源是什么、什么时候用 */ }
  @Override public String usage()      { /* 可照抄的 acquire JSON + 凭证怎么用 */ }
}
```

注册文件放 **sdk** jar 内——
`src/main/resources/META-INF/services/com.wxcount.kailash.sdk.spi.SpecModule`，每行一个实现类全限定名：

```text
com.example.yourplugin.YourSpecModule
```

契约要点：

- 鉴别名**不**在 SpecModule 里声明——单一源是 DTO 类上的 `@JsonTypeName` 注解。engine
  注册你的类进 JSON mapper 时从类注解建「鉴别名 → 类」对照。
- **connection 子类**（`connectionType()`）：`ResourceConnection` 的子类，标
  `@JsonTypeName("yourcat")`，带公共字段 `scheme`/`host`/`port` 加本 category 专属字段。它是值对象：
  `equals`/`hashCode` 必须**全字段**自实现（`getClass()` 判型、基类三字段经 getter 比较——基类刻意两个方法都不声明）。
  注册它（engine、agent、slot 行 JSON converter 三处都读 `connectionType()`）是 `AcquireResult` 能往返还原成你的具体子类的前提。
- `urlsOf(connection, credentials)` 在出口（acquire 响应与 slot 列表行）由持久化 connection + 本次凭证现算该
  category 的 `urls` 键集——永不落库、不自写编码器：拼装/编码/脱敏归 sdk 共享的
  `com.wxcount.kailash.sdk.dto.ConnectionUrls` 工具。无密键不含凭证；`Auth` 后缀键带凭证。没有 URL 的 category（demo）返回空 map。
- `default List<GaugeFieldDoc> gaugeFields()` 缺省返回 `List.of()`。需要文档化 driver 在实例探测时写入
  `InstanceHealth.gauges` 的键就覆写它。`GET /api/categories/{category}` 详情里的
  `gaugeFields` 字段就来自这项报到内容。
- `seedSpecType()` 缺省 `null`——无 seed 的 category（hatchet、chrome）保持缺省。
- `payloadType()` 缺省 `null`——要在两个 JSON mapper 上注册的二阶段 payload 子类；没有
  payload 载体的 category 保持缺省。
- `resourceSlotCount()` 缺省 `0`，表示资源名随机生成。正数 `n` 表示资源按
  `0` 到 `n-1` 编号，引擎从中选择最小的空闲编号。
- `requiresBareHttpEndpoint()` 缺省 `false`。本 category 只接受裸
  `http(s)://host:port` endpoint 时覆写为 `true`（scheme 小写、端口显式且在
  1-65535、无 userinfo、无 path/query/fragment，单个尾斜杠容忍）。引擎在
  `agent.register` JSON-RPC request 里校验形态；校验失败时返回带 `httpStatus`、`messageKey`、
  `message` 的错误响应，约 5 秒后关闭连接。agent 将失败打一条 WARN 并停止注册，修正后重启。
  MinIO 覆写为
  `true`；PostgreSQL 的 JDBC URL 不需要这条约束。
- `toSeedPayload(SlotSpec, SeedSpec)` 是独立 provision 端点的第二个翻译入口：数据取请求体
  seed、结构基座取 slot 行定型 spec。缺省 `null`；provision 同时受两者驱动时才覆写。
- `description()` / `usage()` 供给 category 详情端点与 `describe_category` MCP 工具。

## `SlotDriver` 契约 { #the-slotdriver-contract }

```java
public class YourSlotDriver implements SlotDriver {

  // --- 身份与容量 -----------------------------------------------------------
  @Override public String categoryId() { return "yourcat"; }   // 必须 == @JsonTypeName
  @Override public int maxCapacity()   { return 50; }          // 单实例容量天花板
  @Override public List<String> supportedVersions() { return List.of(); }  // 无版本概念

  // --- 能力声明（全抽象——无 default）-----------------------------
  @Override public boolean requiresInstances() { return true; }
  @Override public boolean requiresAdminCredentials() { return true; }
  @Override public OptionalInt pickResourceSlot(Collection<String> names) { return OptionalInt.empty(); }
  @Override public InstanceHealth probeInstanceHealth(InstanceHandle h) {
    return InstanceTcpProbe.probe(h.endpoint(), 2000);   // 纯端口探测
  }

  // --- 接口 default ---------------------------------------------------------
  // supportsAgent：不覆写 = 「接受 BYOC 实例」。
  // performsInlineSeedProvision：不覆写 = 由调用方续调 provision。
  // validateInstanceDeclaration：不覆写 = 无额外申报校验。
  // reconcile：不覆写 = 「本 category 无对账能力」——default 抛
  //   InternalErrorException（sys.illegal_state 500，见下文）。
  @Override public boolean supportsAgent() { return true; }
  @Override public boolean performsInlineSeedProvision() { return false; }
  @Override public void validateInstanceDeclaration(InstanceHandle instance) { }
  @Override public ReconcileResult reconcile(InstanceHandle instance, Collection<Slot> slots) {
    throw new InternalErrorException(SystemErrorCode.ILLEGAL_STATE, "driver of category '"
        + categoryId() + "' does not support reconcile");
  }

  // --- 生命周期（阶段一：admin）---------------------------------------------
  @Override public AcquireResult acquire(ShellRequest req) { ... }
  @Override public AcquireResult acquireWithSnapshot(
      ShellRequest req, SeedPayload payload, String snapshotRef) {
    return SlotDrivers.acquireWithSnapshotComposition(this, req, payload, snapshotRef);
  }
  @Override public void deprovision(ShellRequest req) { ... }
  @Override public String snapshot(ShellRequest req) { ... }

  // --- 生命周期（阶段二：slot 凭证）------------------------------------------
  @Override public void provision(SeedRequest req, SeedPayload payload) { ... }

  // --- 快照恢复：same = 回滚，cross = 模板分发 ---------------------------------
  @Override public void restoreSameNamespace(ShellRequest req, String snapshotRef) { ... }  // admin 步
  @Override public void restoreSameNamespace(SeedRequest req, String snapshotRef) {
    // 空 = 本 category 的回滚没有 slot 步
  }
  @Override public void restoreCrossNamespace(ShellRequest req, String snapshotRef) { ... } // admin 步
  @Override public void restoreCrossNamespace(SeedRequest req, String snapshotRef) { ... }  // slot 步

  // --- 探测 ------------------------------------------------------------------
  @Override public ProbeResult.HealthProbe probeHealth(Slot slot) { ... }
  @Override public ProbeResult.LogsProbe probeLogs(ShellRequest req, int page, int size, String query) { ... }
  @Override public ProbeResult.StatsProbe probeStats(Slot slot) { ... }
}
```

这就是全部契约面：25 个方法，**20 个抽象 + 五个 default**（四个能力声明：
`supportsAgent()`、`performsInlineSeedProvision()`、`capabilities()`、`reconcile()`，再加申报校验钩子
`validateInstanceDeclaration()`）。除这五个 default 外全部抽象——「本 category
无此步」用带注释的显式空方法体声明，不再有静默继承的
no-op。default 同样必须给出明确答复：`supportsAgent()` 缺省 `true`、
`performsInlineSeedProvision()` 缺省 `false`、`capabilities()` 缺省空集合、`reconcile()` 缺省抛
`InternalErrorException`（sys.illegal_state 500——本 category 声明无对账
能力；reconcile 无客户端面，命中即引擎对账类别清单配超 driver 能力的内部装配
错误）。`validateInstanceDeclaration()` 缺省只校验 instance 非 null、无 category
额外规则，表示明确声明没有额外规则。这些 default 都不是静默成功的兜底。逐方法见下。

### `categoryId()` 与 `maxCapacity()` { #categoryid-and-maxcapacity }

- **`categoryId()` 必须等于 DTO 上的 `@JsonTypeName`**——否则启动对账「名实不符」fail-fast
  （[对账](packaging-loading.zh.md#startup-reconciliation)）。
- **`maxCapacity()`** 是插件声明的单实例容量天花板（文档性契约）。engine 不再拿它压制申报容量
  （该校验随 agent-only 拓扑退役——engine 只校验 `capacity ≥ 1`，容量纪律归写 `agent.yml` 申报的
  那一方）；放置仍按各实例自行申报值计数（pg-1 报 50、pg-2 可报 20）。第一方 driver
  把它做成插件属性（agent 上的 env `KAILASH_PLUGIN_<CAT>_MAX_CAPACITY`，缺省 = 原硬编码值）；redis 恒为 16（数据库数）、demo 恒为 1——两者都不可配。

### `acquire(ShellRequest)`——创建资源 { #acquire-shellrequest-create-the-shell }

这一步用实例 admin 身份清理同名残留、创建空资源（index/schema/database/bucket/vhost），
以及 slot 的 role、user 或 policy。SQL、文档等消费方内容留给 `provision` 执行。

```java
@Override
public AcquireResult acquire(ShellRequest req) {
  // req.slotId() / req.resourceName()  — 占位资源名（来自 YourSlotSpec.resourceName）
  // req.credentialGroupId()            — 共享组 id；派生组为 null
  // req.spec()                          — ShellSpec（precreateResource、requestedCredentials、version 等）
  // req.instance()                      — InstanceHandle：endpoint + adminCredentials（engine 已解析）
  ...
  return new AcquireResult(credentials, finalResourceName, connection);
  // connection = 本 category 完整的 ResourceConnection 子类，由
  // instance.endpoint() / instance.managementUrl() + slot 事实构造
}
```

**`AcquireResult`** 三个字段：`credentials` / `resourceName` / `connection`。三者都归 driver 所有——尤其
connection：engine 不解析实例地址、不知道任何 category 的连接规则，所以每个 driver 自己构造本 category 完整的
`ResourceConnection` 子类（照旧读 `req.instance().endpoint()` 与 `req.instance().managementUrl()`）并返回。

- `connection` 在本 record 里可空，仅为测试/夹具形态（harness 内存 driver）——生产 driver 恒返回本 category 完整
  connection。demo（无网络资源）也有类：基础字段全 `null`。
- category 专属事实是 `ResourceConnection` 子类上的字段——redis 的 channel 前缀、hatchet 的 managementUrl、chrome 的 relay 路径
  都在 connection 子类上；没有需要单独回传的东西。

`acquire` 失败时，数据库回滚不会替你删除已经创建的基础设施资源。抛异常之前，
driver 需要清理本次创建的部分资源；engine 不会把失败的返回值写回 slot。

### `acquireWithSnapshot`——模板分发 { #acquirewithsnapshot-template-distribution }

acquire 请求带 `snapshotId` 时，engine 调

```java
AcquireResult acquireWithSnapshot(ShellRequest req, SeedPayload payload, String snapshotRef)
```

通常直接委托 sdk helper
`SlotDrivers.acquireWithSnapshotComposition(this, req, payload, snapshotRef)` 即可。
它依次调用：**acquire 创建资源 → `restoreCrossNamespace(ShellRequest, ref)` 管理步骤 →
`restoreCrossNamespace(SeedRequest, ref)` slot 步骤 → 有 seed 时执行 `provision(...)`**。
失败时先用 `deprovision` 清理资源，再传播异常。

目标是新建空资源，结构由快照的 cross 恢复步骤重建，不调用 same-namespace 回滚方法。
如果资源本身支持一次完成克隆，例如 LVM 卷，可以直接实现而不使用这个组合 helper。

### `provision(SeedRequest, SeedPayload)`——加载内容 { #provision-seedrequest-seedpayload-deliver-content }

阶段二，以 **slot 自己的凭证**（`req.slotCredentials()`；凭证所属的连接事实在 `req.connection()` 上）执行：payload
带结构则幂等创建结构，再加载 seed。`payload == null` 是 no-op（翻译器已判定无事可做）。

调用次数契约（engine 保证）：**每个 slot 至多一次**，只有三条互斥路径能到达——

1. 裸 `acquire` 后的引擎独立 `provision`：driver 先返回建好的壳，engine 把真实
   `resourceName`/`credentials`/`connection` 持久化到 `ALLOCATING` 行，再调用 `provision`；
   若 driver 声明 `performsInlineSeedProvision() == true`，则跳过这一步；
2. provision 端点：消费方在 slot 处 `ALLOCATED` 态时单独调（之后 slot 翻
   `PROVISIONED`；重复调在 engine 侧被 409 `SLOT_STATE_CONFLICT` 拦下，到不了 driver）；
3. `acquireWithSnapshot` 组合：快照恢复完成后，由组合调用 `provision` 加载 seed 增量，
   engine 不再重复调用。

### `deprovision(ShellRequest)`——拆除，必须幂等 { #deprovision-shellrequest-teardown-must-be-idempotent }

release、超时回收、sweeper 对账、provision 失败清理都会调用。清掉 slot 占用的东西：多数 category
删资源本体（schema/database/index/bucket/tenant/browser context）；位化（资源按编号位分配、位可复用）category 只清数据、资源位留待复用（redis
`FLUSHDB`）。

**幂等契约**：对已拆除/从未创建的资源重复调用必须成功返回（no-op）——engine 的失败重试与 sweeper 对账循环会对卡死在
`RELEASING` 的 slot 重复调用本方法。

### `snapshot` 与恢复方法对 { #snapshot-and-the-restore-pairs }

- `snapshot(ShellRequest)`——admin 身份，**纯读**。返回快照引用字符串；engine 把它持久化在快照行上。恢复时 engine
  把同一字符串作为 `snapshotRef` 传回——任一对恢复方法收到的值就是 `snapshot` 的返回值。设计性不支持快照的
  category（chrome）抛 `UnsupportedOperationException`——这是合法契约形态，不是错误。
- 回滚与模板分发是**两对独立方法**，各自含 admin 步 + slot 步：
  - `restoreSameNamespace(ShellRequest, snapshotRef)`——回滚 **admin 步**：把 slot 自己资源的数据面用写死的命令复位
    （`TRUNCATE`/`FLUSHDB`/...）。本 category 无 admin 步 → 带注释的显式空方法体。
  - `restoreSameNamespace(SeedRequest, snapshotRef)`——回滚 **slot 步**：以 slot 凭证重建结构、重新写入数据。结构定义来自快照
    payload 自身（自包含）。无 slot 步 → 带注释的显式空方法体。engine 恒先调 admin 步、再调 slot 步。
  - `restoreCrossNamespace(ShellRequest, snapshotRef)` /
    `restoreCrossNamespace(SeedRequest, snapshotRef)`——**分发**两步，只在 `acquireWithSnapshot`
    里被调用（见上）：向新建的空资源恢复数据，并从快照 payload 重建结构。尚不支持模板分发的 category（如 chrome/hatchet）抛
    `UnsupportedOperationException`；engine 把它转译为明确的 501 `SLOT-1020` 响应，「不支持」绝不会被伪装成内部错误。

### 三个探测 { #the-three-probes }

都是只读，经 probe 端点按需调用。

- `probeHealth(Slot)`——基础设施不可达或命令失败时返回 unhealthy 结果。实例解析失败
  则必须传播对应项目异常，不得伪装成普通不健康结果。探测是只读操作，不会自动将 slot
  标为 `FAILED`。
- `probeLogs(ShellRequest, page, size, query)`——分页、可过滤的日志。多数第一方实现返回空页或有限页；无日志的
  category（chrome）抛 `UnsupportedOperationException`。
- `probeStats(Slot)`——文档数、大小及额外统计。失败时，有些 driver 返回 `docCount = -1`
  等特殊值，有些直接抛异常；实例解析异常两种实现都应传播。

### 能力声明（全抽象） { #capability-declarations }

下面五个方法都需要实现。先按最小值声明，再按资源实际能力调整，避免把不存在的
能力报告给引擎：

- **`supportedVersions()`**——你支持的资源版本模式，如 `List.of("8.*", "9.*")`。空清单 =
  该 category 无版本概念（实例申报 version 必须为 null、spec 不得设）。匹配语义：精确匹配或 `N.*`
  前缀匹配（`"8.*"` 命中 `"8.4"`、不命中裸 `"8"`）。它是注册版本清单的上报源：各 agent 读自己本地
  driver 的清单、随申报的实例一齐上报；engine 对每次 acquire 的 `spec.version` 按注册清单校验（不匹配
  400），放置按它过滤候选实例——一个 category 可经实例池同时服务多个版本（mysql-8 / mysql-9），driver
  内部不分支。spec 不带 `version` 的 acquire 对全部实例 eligible。categories 端点展示聚合清单。
- **`requiresInstances()`**——声明该 category 是否天生 instanceless（demo）。agent-only 拓扑下
  engine 不再有 instanceless 执行路径——一切 acquire 都落在已注册实例上——天生 instanceless 的
  category 要以 instance mode 跑（demo 的 `kailash.plugin.demo.instance-mode=true`）并申报一个
  锚实例。声明保持真实：它描述 category 的形态。无论哪种形态，slot 的 `connection` 都由 driver
  自写（demo 即基础字段全 `null` 的子类——engine 从不解析实例地址）。
- **`requiresAdminCredentials()`**——只有接受无认证实例时返回 `false`（redis
  无密码形态、instance-mode 的 demo）：实例申报不带 admin 凭证合法，driver 判 `null`
  为「无需认证」。
- **`pickResourceSlot(Collection<String> existingResourceNames)`**——纯函数，传入该实例
  已占用的资源名清单。返回 `OptionalInt` 指定分配的空闲资源位（redis：db
  index）；`OptionalInt.empty()` = 你的资源非位化、名字随机派生。位化 category 还要在
  `SpecModule` 上申报位域大小（`resourceSlotCount()`，sdk 报到）——engine 放置侧经共享 sdk 助手
  `SlotDrivers.pickResourceSlot(existingResourceNames, resourceSlotCount)` 挑最小空闲位，你的
  driver 覆写应委托同一助手（redis 即如此），两边一套算法。
- **`probeInstanceHealth(InstanceHandle)`**——实例级健康，注册校验链与
  instances 列表消费。endpoint 是 URL 形态（JDBC URL、`redis://`）或「端口通」不等于「服务就绪」时，实现 driver
  的真实连接链（先例：ES `GET _cluster/health`、PG `SELECT 1`、redis `PING`）。纯端口实例用 sdk 助手
  `InstanceTcpProbe.probe(endpoint, 2000)`（原 default 体的显式形态）。它与 slot 级
  `probeHealth(Slot)` 是两回事——实例粒度，不是资源粒度。探测内部建议复用 per-instance 的缓存
  连接，不要每次重建——重建即泄漏。

### 五个 default { #the-two-defaults-supportsagent-and-reconcile }

上面这些全是抽象方法。接口里恰好有五个 default：四个能力声明加一个申报校验钩子。
每个 default 都是明确答复，绝不是静默兜底：

- **`supportsAgent()`**（default `true`）——本 category 是否接受经 BYOC 数据面 agent 注册的实例。「没覆写」等于「接受」，存量 driver 零改动；只有 slot 交付确实无法在 agent 注册的裸实例上完成的 category 才覆写 `false`。覆写只是声明——注册门已不读它（agent-only 拓扑后注册唯一通道 = `agent.register`、引擎镜像零 driver，注册面答 `400` 会把栈内 agent 的合法申报一起堵死）：注册会成功，误申报的裸实例在 acquire 期由 driver 缺管理面属性键（`CamelliaInstanceAttributes`）fail-fast——裸 agent 宿主机拿不出这些键。经 proxy 的两个 redis category 覆写为 `false`：它们的交付依赖 proxy 及其管理面，而那两样住在 kailash 栈里、不在 agent 宿主机上。
- **`performsInlineSeedProvision()`**（default `false`）——裸 acquire 后由调用方（引擎）续调一次
  显式 `provision`；这是第一方全量契约（进程内 driver、内嵌内核、远端 agent dispatcher 都按它运行）。
  引擎先把 acquire 写回的真实 resourceName/credentials/connection 持久化到 ALLOCATING 行，再派发独立
  PROVISION——PROVISION 期间崩溃时 sweeper 仍能按真实资源名清理。只有 acquire 自身就内联灌数的 driver
  才覆写 `true`，引擎据此跳过后续 provision，避免重复灌数。
- **`capabilities()`**（default `Set.of()`）——声明可选资源池能力，取值为
  `DriverCapability.EMPTY_POOL` / `INITIALIZED_POOL`。PG 当前只返回 `EMPTY_POOL`；
  已初始化层仅预留枚举，本期不实现。这里与 `performsInlineSeedProvision()` 同用 capability
  一词但含义不同：后者约定 seed 调用顺序，不表示资源池能力。引擎把上报名称写入
  实例元数据行；未上报按不支持处理。
- **`validateInstanceDeclaration(InstanceHandle)`**（default 只校验 instance 非 null，无 category 额外规则）——按 category 校验实例
  申报。agent 启动时、首次 register 前在本地调用它；坏申报必须抛 `BadRequestException` 并
  fail-fast，不进入重连循环。MinIO 覆写它，要求 endpoint 是裸 `http(s)://host:port`：scheme 必须小写、
  端口显式且在 1-65535、不带 userinfo，path 为空或只有 `/`，不带 query 或 fragment。MinIO driver
  在探测前也做同一检查，因为 MinIO Java client 在构造期就拒绝非根路径 endpoint。
- **`reconcile(InstanceHandle, Collection<Slot>)`**（default 抛 `InternalErrorException`，`sys.illegal_state` 500）——实例级对账，engine **启动时一次 + 周期执行**（周期值在服务端配置）。engine 把绑定到该实例的全部未删 slot 行交给你；你核对基础设施侧，把事实装进 `ReconcileResult` 返回：
  - `missingResourceSlotIds`——活跃 slot 的底层资源已缺。你只**报告**；置 `FAILED` 是 engine（绝非 driver）经数据库条件更新做的（只有 `ALLOCATED`/`PROVISIONED` 行可置；影响 0 行 = 状态已被并发改过，放弃本次更新）。缺凭证不重建：消费方重新 acquire。
  - `deletedRouteSlotIds` / `deletedAclUsernames`——本轮实际清掉的孤儿（不在防误删集合——即传入的 slot 行集合——之中的路由与 ACL 用户）。
  - `helperUserRestored`——受限辅助账号（若你的 category 有）本轮是否执行了幂等恢复。

  契约规则：**幂等**（engine 循环调用——重跑一轮必须得出「无事可做」）；**数据源 fail-closed**（你对账依赖的任一数据源——路由控制面、后端 ACL、DB——读不了就抛异常中止本轮；返回残缺的存活清单会让 engine 误删活的基础设施）；**单写入者**（engine 保证同实例上 reconcile 与 acquire/release 不交错——你可以假定执行期间独占该实例写面）；孤儿数据清理不得碰仍被活跃 slot 占用的资源（如已复用的位号留给正常 acquire 路径清）。多 kailash 共管一台 infra 的所有权协议不在本 SPI 范围。

CDP relay 改写策略不再经 `SlotDriver` 声明——`SlotDriver#cdpRelayHooks()` 已删除。
浏览器自动化类 category 的改写策略改经 `CdpRelayHooksProvider` ServiceLoader
报到单注册（报到文件放 **sdk** jar 内：
`src/main/resources/META-INF/services/com.wxcount.kailash.sdk.relay.CdpRelayHooksProvider`，
实现 `category()` / `hooks()` 两方法）。无报到单的 category 在 relay websocket
端点处得到 501；第一方只有 chrome sdk 注册（`ChromeCdpRelayHooksProvider`）。

## 消费注册实例 { #consuming-registered-instances }

实例池是 driver 与基础设施的边界：**实例由部署侧起好并注册；driver 只消费。** 插件 jar
里没有任何容器生命周期代码。

你依赖的 engine 侧语义（无需你实现）：

- **申报**：归属 agent 的 `agent.yml` 逐实例列明（`name` / `category` / `version` /
  `endpoint` / `managementUrl` / `admin-username`+`admin-password` / `capacity` / `site` /
  `attributes`），agent 经注册通道以全量替换语义上报。engine 侧校验链（不探连通性）：category
  存在 → version 匹配 agent 上报的 `supportedVersions` 清单 → `capacity ≥ 1` → endpoint
  SSRF 防护。凭证不出 agent。见
  [实例与开关](../administration/instances-and-enablement.zh.md)。
- **放置**（acquire 时、driver 的 `acquire` 执行前）：快照记录了来源实例名时，固定使用
  该实例；未注册返回 `404 INSTANCE_NOT_FOUND`，不健康返回 `400 INSTANCE_UNREACHABLE`，
  不切换实例。随后按快照所属 agent 过滤；没有候选时返回
  `409 SNAPSHOT_AGENT_UNAVAILABLE`（`SLOT-1021`）。之后再检查凭证组亲和、健康、版本，
  并执行后续实例选择。普通 acquire 没有健康候选时返回 `503 NO_AVAILABLE_INSTANCE`，
  不创建 slot 记录。选定实例与 slot 绑定，此后该 slot 的操作都发往该实例。完整规则见
  [实例池与放置](../concepts/instances-placement.zh.md)。

driver 侧约定：

1. **生命周期请求中的完整实例句柄由 agent 本地补入。** `req.instance()` 包含
   name/category/version/endpoint/managementUrl/**adminCredentials**/attributes。
   driver 用 endpoint 和相应凭证创建客户端；管理凭证不发送给控制面或消费者 REST API。
2. **`slot.instance()` 是脱敏描述，不是连接目标。** `InstanceDescriptor` 十一个字段
   （name/category/version/endpoint/managementUrl/healthy/activeSlots/capacity，加只读归属三字段
   agentId/tenantId/site），
   **无凭证**——只用于取名字和展示。slot 出口视图里 `healthy` 是固定占位 `true`、`activeSlots`
   固定 `0`、归属三字段为 `null`；实时值归 instances 列表端点。
3. **slot 级探测经 `InstanceCatalog` 解析。** `probeHealth(Slot)` 与 `probeStats(Slot)` 收到的是脱敏
   `Slot`，要自己解析真实句柄：`catalog.require(category, slot.instance().name())`。`InstanceCatalog` bean 由
   agent 提供（数据源是 `agent.yml`）——在 auto-configuration 中注入。实例未在本地目录
   声明时，`require` 抛 `BadRequestException`（`INVALID_ARGUMENT`，400）。控制面绑定缺失或
   宿主未装配等内部状态错误则可能是 `InternalErrorException`（`ILLEGAL_STATE`，500）。
   不要吞掉这些异常或将其当作正常探测结果；探测不修改 slot 状态。`find` 返回 `Optional`，
   `list(category)` 列出该 category 的本地实例声明。
4. **控制面负责凭证组的身份与隔离。** 组的键是
   `(category, instanceName, tenantId, username)`，同名账号在不同实例或不同租户里属于不同组。
   控制面负责查组行并校验 slot 属于该组；driver 只收到 `req.credentialGroupId()` 与
   `req.slotId()`，并把这两个值传给 `CredentialGroupMembership`。不要自己构造 registry，
   也不要从一个 id 推导另一个。三个方法分别是：
   - `join(credentialGroupId, slotId, requestedPassword)` 的“进行中”有两种形态：内嵌成员实现
     可以返回 `decision == IN_PROGRESS` 的结果；远程成员实现会在返回前把它转成
     `CredentialGroupInProgressException`（它是错误码为 `SLOT_TRANSITIONAL` 的
     `ConflictException` 子类）。`CREATE` 表示当前 slot 是创建者：先创建账号，
     再调用 `confirm`；`REUSE` 直接使用返回的账号凭证，不重复建账号。两种“进行中”形态都表示
     其他 slot 正在创建或回收账号：不执行任何 DDL，并允许异常直接向外传播，稍后重试 acquire。
   - `confirm(credentialGroupId, slotId, actualPassword, groupHex)` 在创建者真正建好账号后
     确认加入。相同值重复调用是幂等的。
   - `leave(credentialGroupId, slotId, accountCreated)` 记录当前 slot 不再使用该组。
     `accountCreated` 表示本次调用上下文是否能确定账号已在实例上建成。返回值的 `last`
     表示当前 slot 是否为最后一个未退组成员；只有 `last == true` 时，driver 才删除共享账号或角色。
     组行已不存在时，控制面抛 `NotFoundException`。driver 必须按“组已不存在、账号是孤儿”做幂等的
     末位清理。这条规则只适用于 `leave`：`join` 或 `confirm` 时组行不存在属于内部状态错误，
     不能转成孤儿清理。
   加入与离开结果里的 `memberResourceNames` 都是非 null 的不可变列表，只包含尚未退组、
   且已经回写真实资源名的成员。`CREATE` 与 `IN_PROGRESS` 的加入结果返回空列表；不要用 `null`
   表示“没有”。`credentialGroupId == null` 时是派生组，driver 不得调用任何成员方法。
   组账本之下仍有一条边界：底层账号名在单台物理实例上唯一，共享实例上已被其他租户占用的名字，
   由 driver 的实例级存在性检查以 `400 already exists on the instance` 拒绝，不会覆写既有账号。
   语义见[凭证组](../guides/credential-groups.zh.md)。
5. **客户端缓存键用 `InstanceHandle` record 本身**，不要用实例名。record 全字段等值（紧凑构造器把 `attributes =
   null` 归一为空 map），全链路构造的句柄等值。同名重注册换 endpoint/凭证 → 新句柄 → 新键 → 缓存自动重建。若按名缓存，重注册后旧客户端继续被用——健康探测失真、存量 slot
   打旧连接直到重启。连接池配 `minimumIdle = 0` + 短 `idleTimeout`（第一方用 60s），让轮换后的旧条目真实释放连接。

## Spring 装配 { #spring-wiring }

driver bean 经 Spring Boot auto-configuration 装配（**不是** ServiceLoader——ServiceLoader 只用于
SpecModule）：

```java
@AutoConfiguration
@ConditionalOnClass(name = "com.wxcount.kailash.engine.KailashEngineAutoConfiguration")
public class YourPluginAutoConfiguration {

  @Bean
  YourSlotDriver yourSlotDriver(InstanceCatalog catalog, CredentialGroupMembership membership) {
    return new YourSlotDriver(catalog, membership);
  }
}
```

注册文件放 **driver** jar 内——
`src/main/resources/META-INF/spring/org.springframework.boot.autoconfigure.AutoConfiguration.imports`：

```text
com.example.yourplugin.driver.YourPluginAutoConfiguration
```

- `@ConditionalOnClass` 守卫用 engine 类**名字字符串**（driver jar 编译期无 engine
  依赖）：只引你 sdk jar 的消费方天然跳过装配，无需任何 exclude。
- 不要给 driver 标 `@Component`——以 `@Bean` 形式暴露；engine 的 driver
  收集器注入 `List<SlotDriver>` 收集全部 driver bean。**撞号（同 `categoryId` 两个 driver）启动即
  fail-fast**。
- `InstanceCatalog` / `CredentialGroupMembership` bean 在 engine 在场时由 engine 提供——无需额外装配。
  生产环境必须使用 engine 提供的成员操作实现，不能回落到内存测试 fake。

**脱离 engine 场景**（单测、嵌入）：driver 依赖 `kailash-sdk` 契约，engine 只是提供生产实现。
在你自己的测试里 `new YourSlotDriver(...)` 时，自传 catalog（Mockito mock，或返回固定句柄的
`InstanceCatalog`），以及来自 `kailash-test` 的
`new com.wxcount.kailash.test.InMemoryCredentialGroupMembership()`。这个 fake 只用于测试，
不得用于生产环境。完整测试搭建见[测试你的插件](testing.zh.md)。
