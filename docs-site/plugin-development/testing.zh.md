---
tags: [plugin-dev]
---

# 测试你的插件 { #testing-your-plugin }

写插件时，先尽快验证 driver，再检查它通过 REST 工作是否正确，不必每次都启动整套服务。
这里把测试分为四层：普通单测、直接调用 driver 的契约集成测试、完整 REST smoke、可选
黑盒 e2e。第二层适合反复调实现，第三层检查与引擎集成。

可以参考 demo 的 `plugins/kailash-plugin-demo/kailash-plugin-demo-driver/src/it/java`；
sdk 的 spec 和 mapper 测试在相邻模块。

## 测试依赖集 { #the-test-dependency-set }

driver pom 带这些测试依赖（与所有第一方插件同一套）：

```xml
<dependency>
  <groupId>com.wxcount</groupId>
  <artifactId>kailash-app</artifactId>
  <scope>test</scope>
</dependency>
<dependency>
  <groupId>com.wxcount</groupId>
  <artifactId>kailash-test</artifactId>
  <scope>test</scope>
</dependency>
<dependency>
  <groupId>com.wxcount</groupId>
  <artifactId>kailash-sdk</artifactId>
  <version>${kailash.version}</version>
  <classifier>tests</classifier>
  <scope>test</scope>
</dependency>
<dependency>
  <groupId>org.springframework.boot</groupId>
  <artifactId>spring-boot-starter-test</artifactId>
  <scope>test</scope>
</dependency>
<dependency>
  <groupId>org.testcontainers</groupId>
  <artifactId>testcontainers-junit-jupiter</artifactId>
  <scope>test</scope>
</dependency>
```

`kailash-app` 以 test scope 把 engine 放上测试 classpath，你的 `@ConditionalOnClass`
auto-configuration 在测试里的装配方式与生产完全一致（编译期保持无 engine——守卫用的是类[名字字符串](spi-contract.zh.md#spring-wiring)）。`kailash-test`
永不依赖 engine，只承载 fixture。带 `tests` classifier 的 `kailash-sdk` 条目是 **driver
契约 harness**——`DriverContractHarness`、`DriverContractProfile`、`SequenceRecorder`、
`TwoPhaseSequence`、`RecordingDriverConfiguration`，全在
`com.wxcount.kailash.sdk.test.harness` 包（见下面层级 2）。版本钉到你其它 kailash
artifact 所用的同一版本；test jar 自身的 test scope 依赖不传递，但 JUnit 与
Testcontainers 已被上面两条依赖覆盖。

`kailash-test` 与 `kailash-sdk` 的 `tests` jar 都是发布出去的 artifact，不是只能本地
构建：每个 kailash release 都会把它们发布到公共 Maven 仓库。你的构建解析不到它们时，
按 [Maven 仓库](../clients/maven-repository.md) 的说明配置仓库即可。

## 层级 1：driver 单测 { #level-1-driver-unit-tests }

driver 是普通 Java 类，可以直接 new，不必为了测一个分支启动 Spring。协作者这样准备：

- `InstanceCatalog`——Mockito mock，或一个返回你测试构造的 `InstanceHandle` 的固定句柄小实现。
- `CredentialGroupMembership`——来自 `com.wxcount.kailash.test` 的
  `new InMemoryCredentialGroupMembership()`；这个内存成员操作 fake 只用于测试。

demo 插件的 `DemoSlotDriverTest`（driver）与 sdk 模块测试
（`DemoSlotSpecJsonTest`——`@JsonTypeName` 经 mapper 的序列化往返——加 spec/module 测试）是各自形态的最小正确示范。

## 层级 2：sdk harness 的 driver 契约 IT { #level-2-driver-contract-its-with-the-sdk-harness }

单测能检查分支，却不能告诉你 SQL 到服务器后是否真能执行。契约 IT 用
Testcontainers 启动真实服务，再按引擎的两阶段顺序调用 driver。测试仍是普通 JUnit 5，
没有 Spring context、meta DB 或 REST，适合边写 driver 边验证。

### 四层定位 { #the-four-layers }

| 层级 | 跑什么 | 有什么 | 没有什么 | 位置 |
|---|---|---|---|---|
| 1 driver 单测 | driver 的纯逻辑分支 | Mockito catalog、内存成员操作 fake | 容器、Spring、网络 | `src/test`（surefire） |
| 2 driver 契约 IT | 按引擎两阶段序列直调 `SlotDriver` + 数据面断言 | 真容器（Testcontainers）、真凭证与权限 | 引擎、Spring context、meta DB、REST | `src/it`（failsafe） |
| 3 引擎 smoke | 每 driver 一个类走真全链 | 全链：Spring context + meta DB + REST + 真容器 | —— | `src/it`（failsafe） |
| 4 黑盒 e2e | 容器化整栈经纯 HTTP | compose 栈 | —— | 可选，不进 Maven 构建 |

判断一个断言该放哪层，可以把引擎换成测试自己构造的请求对象：仍能验证的行为放
契约 IT；必须经过请求处理、持久化或 REST 才能看到的行为放 smoke。这样失败时也更
容易判断是 driver 本身，还是集成方式出了问题。

### `run()` 执行什么 { #what-run-executes }

`DriverContractHarness.run()` 复刻引擎真实调用序（镜像的三个引擎调用点在 harness
javadoc 里逐步标注）跑一段 11 步序列，每步之后断言通用契约形状：

1. 元数据——`categoryId` / `supportedVersions` / `requiresInstances` /
   `requiresAdminCredentials` / `maxCapacity` 的形状与 profile 一致性；
2. `pickResourceSlot`——纯函数幂等；永不返回已占用的槽位；
3. `probeInstanceHealth`——容器健康时 up（instanceless 类目跳过）；
4. `acquire`——非空**终值** `resourceName`、凭证形状（connection 的字段形状是 category
   专属事实——在你的 `onProvisioned` 钩子里按自己的 connection 子类断言）；
5. `provision`——seed 轮（触发 `onProvisioned` 钩子）加一个必须是 no-op 的
   null-payload 轮；
6. 只读探针——`probeHealth` / `probeStats` / `probeLogs` 按 profile 断言；
7. `snapshot`——非空 ref；profile 声明不支持时断言抛
   `UnsupportedOperationException`；
8. 快照后的数据变更（你的 `mutationSeed`）→ `restoreSameNamespace` 管理员/slot 两步——
   调用顺序必须与 `TwoPhaseSequence.RESTORE_SAME_PAIR` 一致，随后执行 `onRestored` 钩子（数据
   真复位）；
9. `acquireWithSnapshot` 分发——四步序对照
   `TwoPhaseSequence.ACQUIRE_WITH_SNAPSHOT_COMPOSITION` 校验，随后执行 `onProvisioned`
   钩子（新资源真含快照内容）；
10. `deprovision` → `onDeprovisioned` 钩子（资源真消失）→ 第二次 `deprovision`
    必须不抛（幂等契约）；
11. 执行预期失败的 `poisonSeed`——见下文「acquire 失败后的清理流程」。

断言失败不会中断执行：每个失败连同步骤名与根因记进报告，验收断言就是一句：

```java
assertThat(report.failures()).as(report.toString()).isEmpty();
```

### 能力声明：`DriverContractProfile` { #declaring-capabilities-drivercontractprofile }

profile 决定 harness 检查哪些能力。未支持的项目会断言抛出
`UnsupportedOperationException`，并省去依赖该能力的步骤；引擎会把这种明确的不支持
转换为 501。按你的实现填写，而不是为了让测试执行更多步骤都设成 true：

| 声明项 | 缺省 | 含义 |
|---|---|---|
| `snapshot(boolean)` | `false` | 快照 + 恢复支持；`false` 断言 `snapshot` 抛 UOE 并裁剪依赖 ref 的步骤 |
| `templateDistribution(boolean)` | `false` | 跨命名空间模板分发（`acquireWithSnapshot`）；`false` 断言它抛 UOE（需要 `snapshot = true`） |
| `logs(LogsSupport)` | `UNSUPPORTED` | 日志探针形态：`PAGED` 真实内容 / `EMPTY_PAGE` 恒空页 / `UNSUPPORTED` 抛 UOE |
| `statsFailure(StatsFailureStyle)` | `EITHER` | `probeStats` 失败语义：`SENTINEL`（docCount −1）/ `THROW` / `EITHER`（只断言成功形状） |
| `instanceless(boolean)` | `false` | 无实例概念（demo 形态）：传 `null` 句柄；此时 `requiresInstances()` 必须为 false |
| `credentialsNullable(boolean)` | `false` | `acquire` 可返回 null 凭证（无认证资源） |

默认声明为“不支持”的项目会执行对应的 UOE 断言；实现能力后记得同时更新 profile。

### 一个完整的契约 IT { #a-full-contract-it }

以 pg 插件的 `PgDriverContractIT`（参考实现）为蓝本，用假想的 `yourcat` 类目写：

```java
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class YourCatDriverContractIT {

  private SharedYourCatContainer cat;   // 你的 Testcontainers 夹具
  private InstanceHandle instance;
  private YourCatSlotDriver driver;

  @BeforeAll
  void setUp() {
    cat = SharedYourCatContainer.getInstance();
    cat.start();
    instance = new InstanceHandle(
        "it-yourcat", "yourcat", "1",               // 名字、类目、版本
        cat.getEndpoint(), null,                    // endpoint、managementUrl
        new SlotCredentials("admin", "admin-password", null), Map.of());
    driver = new YourCatSlotDriver(fixedCatalog(), new InMemoryCredentialGroupMembership());
  }

  @Test
  void fullContractSequence() {
    DriverContractProfile profile = DriverContractProfile.builder()
        .snapshot(true)
        .templateDistribution(true)
        .logs(DriverContractProfile.LogsSupport.EMPTY_PAGE)
        .statsFailure(DriverContractProfile.StatsFailureStyle.THROW)
        .instanceless(false)
        .credentialsNullable(false)
        .build();

    DriverContractReport report = DriverContractHarness.builder()
        .driver(driver)                       // 直调——无引擎、无 Spring
        .catalog(fixedCatalog())              // 固定句柄 catalog（或 Mockito mock）
        .instance(instance)                   // instanceless 类目传 null
        .profile(profile)
        .specModule(new YourCatSpecModule())  // spec 翻译，与 engine 装配器同构
        .specFactory(n -> new YourCatSlotSpec(    // n：1 主轮、2 分发轮、3 毒 seed 轮
            "harness" + n, new YourCatSeedSpec(List.of("CREATE TABLE t (id INT)"))))
        .mutationSeed(n -> new YourCatSeedSpec(List.of("INSERT INTO t VALUES (2)")))
        .poisonSeed(n -> new YourCatSeedSpec(List.of("INSERT INTO missing VALUES (1)")))
        .onProvisioned((slotId, out) ->
            assertThat(rowCount(out.resourceName())).isEqualTo(1))
        .onRestored((slotId, out) ->
            assertThat(rowCount(out.resourceName())).isEqualTo(1))     // 变更被回滚
        .onDeprovisioned((slotId, out) ->
            assertThat(resourceExists(out.resourceName())).isFalse())  // 资源真删
        .build()
        .run();

    assertThat(report.failures()).as(report.toString()).isEmpty();
  }
}
```

钩子签名是 `(slotId, AcquireResult)`——harness 在 sdk 里，不能依赖任何基础设施客户端库，
所以**数据面连接由你自持**：在钩子闭包（或夹具）里打开连接，对着真实服务器断言。上面的
`rowCount` / `resourceExists` 就是测试侧基于你自己的 client 写的普通辅助方法。

### 容器由测试侧自备 { #containers-come-from-the-test-side }

harness 永不起容器、也不管理容器——它只接收你的夹具构造的 `InstanceHandle`。容器用
Testcontainers 自己起，把 endpoint 与管理员凭证交给 harness，容器生命周期归
Testcontainers。第一方插件复用 `Shared*Container` 夹具，其镜像 tag 来自共享的 digest
钉版本机制而非硬编码 registry 引用——你自己的夹具遵循同一原则。

### acquire 失败后的清理流程 { #failure-cleanup-is-the-engines-abort-leg }

acquire 请求后续的独立 `provision` 失败时，由引擎编排调用 `deprovision` 清理已创建的资源；清理成功后才删除
slot 元数据记录，清理失败则保留给 sweeper 重试。不要把这套失败清理流程重复写进 driver 的 `provision`。
步骤 11 使用预期失败的 `poisonSeed` 检查该流程：创建资源 → 执行 seed → 确认 provision
抛出异常 → deprovision → `onDeprovisioned` 断言资源已删除。资源仍存在时测试失败。

跑法与任何 IT 相同（必须先 `test-compile`——failsafe 不重编译）：

```bash
./mvnw test-compile failsafe:integration-test -pl :kailash-plugin-yourcat-driver \
  -Dit.test=YourCatDriverContractIT failsafe:verify
```

## 层级 3：引擎集成 smoke { #level-3-engine-integration-smoke-tests }

一个 `<Cat>SlotLifecycleIT` smoke 类就负责检查 driver 接进引擎后的流程。每个 driver
保留一个这样的类，把这里看不到的细节留给契约 IT，避免两套测试重复维护：

- 装配与发现：auto-configuration 真的装配了、类目通过了启动对账；
- 引擎对 driver 返回值的处理：资源名和完整 `connection` 持久化并返回，
  `urls` 由 `connection` 与凭证生成；同时检查 slot 状态机和 REST 状态码；
- 失败清理：acquire 失败后，断言 slot 元数据和本次创建的资源已删除；
- 清扫时序：sweeper 与超时回收；
- 持久化：控制面的凭证组成员关系与状态、快照元数据，agent 的快照文件，以及日志脱敏。

契约行为——命名形状、权限边界、快照保真、deprovision 幂等——归
[层级 2](#level-2-driver-contract-its-with-the-sdk-harness)；smoke 类不再重测。

`AbstractKailashRestIT` 在同一 JVM 启动**控制面和内嵌 agent**，REST 服务使用随机端口，
通过 classpath 发现插件，注入 `TestRestTemplate`，并使用 SQLite meta DB。driver 仍由
agent 内核执行，不是控制面业务直接调用。smoke IT 可参考 `DemoSlotLifecycleIT`：

```java
class YourCatSlotLifecycleIT extends AbstractKailashRestIT {

  @Test
  void fullLifecycle() {
    YourCatSlotSpec spec = new YourCatSlotSpec(/* ... */);
    spec.setCallerApp("yourplugin-it");
    spec.setCallerRun("lifecycle-" + System.currentTimeMillis());
    spec.setTimeoutSeconds(600);

    ResponseEntity<Slot> resp =
        rest.postForEntity("/api/slots", new AcquireRequest(spec), Slot.class);

    assertThat(resp.getStatusCode()).isEqualTo(HttpStatus.OK);
    Slot slot = resp.getBody();
    assertThat(slot.status()).isEqualTo(SlotStatus.PROVISIONED);
    // ... probe → snapshot → restore → release，全部走真 HTTP
  }
}
```

基类替你做的事：

- **`rest`**——带测试用户认证的 `TestRestTemplate`；category 启停、用户管理等 ROOT
  专属操作使用 `rootRest()`。实例不通过 REST 注册，使用下文的 `embeddedAgent().register(...)`。
- **`enableAllCategories()`**（`@BeforeEach`）——把全部 category 翻成
  enabled，生命周期测试不用跟 disabled 缺省基线较劲。
- **`resetMetaDb()`**（`@AfterEach`）——清理本轮测试的 slot、快照、审计及其他相关记录，
  保留 `root`、`it-runner` 固定测试账号和基础设施注册；不是清空全部元数据。
- meta DB 是真 SQLite 文件 + Flyway + JPA——跑的是完整持久化路径，不是内存假件。

### 检查引擎的调用顺序 { #pinning-the-engines-call-order }

`@Import(RecordingDriverConfiguration.class)` 把测试 context 里的每个 `SlotDriver`
bean 包成记录代理——`BeanPostProcessor` **原位**包装（引擎按 List 注入收集 driver，多加
一个 bean 或 @Primary 都可能导致启动失败）。driver 必须**按接口类型**注入——代理只实现
`SlotDriver` 接口——然后 REST 生命周期结束后按 slot id 过滤记录，与 harness 用的同一组
`TwoPhaseSequence` 常量比对：

```java
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@Import(RecordingDriverConfiguration.class)
class YourCatSlotLifecycleIT extends AbstractKailashRestIT {

  @Autowired private SlotDriver driver;   // 按接口注入：bean 已是代理
  @Autowired private RecordingDriverConfiguration.RecordingDriverPostProcessor recorders;

  @Test
  void fullChain_callSequenceMatchesHarness() {
    // ... acquire → provision → release 全走真 HTTP ...
    SequenceRecorder recorder = recorders.recorderOf("yourcat").orElseThrow();
    assertThat(recorder.callNamesForSlot(slotId))
        .containsExactlyElementsOf(TwoPhaseSequence.ACQUIRE_PROVISION);
  }
}
```

无 slot id 的后台调用（实例健康探测、sweeper 的 deprovision）过不了过滤器。引擎哪天改了
调用序，这个 smoke 当场红而 harness 还是绿——两层钉同一组常量，漂移藏不住。

demo 模块额外在它的零容器 driver 上承载引擎级回归套件（并发、归属隔离、TTL 清理、
热切换、spec 列冲刷）——那是引擎语义，不是 driver 契约。想要零容器的引擎回归就照抄这个
模式，并把它挡在你的 driver smoke 类之外。

## 实例池型插件：测试里注册实例 { #instance-backed-plugins-registering-instances-in-tests }

实例池型插件在 `acquire` 前需要已注册实例。REST IT 基座以**内嵌 agent** 形态起
引擎；经 `AbstractKailashRestIT` 的 `embeddedAgent()` 帮助方法注册，放在
`@BeforeEach` 里（幂等 upsert；`resetMetaDb()` 不清实例注册，固定名重注册永远不会触发
活跃 slot 409）：

```java
@BeforeEach
void registerInstance() {
  embeddedAgent().register(
      "yourcat", "yourcat-1",
      KailashInstanceFixtures.registration(
          "16.4",                                         // version（须匹配上报的 supportedVersions 清单）
          "jdbc:postgresql://localhost:5432/warehouse",   // endpoint
          new SlotCredentials("admin", "<admin-password>", null),
          20));                                           // capacity
}

@AfterAll
void deregisterInstance() {
  embeddedAgent().deregister("yourcat", "yourcat-1");     // teardown；容忍 404/409
}
```

`registration(...)` 覆盖常见形态；需要 `managementUrl` 或 `attributes` 时直接构造
`InstanceRegistration`。（实例注册 REST 面已退役——`KailashInstanceFixtures` 的直连
JDBC helper 保留，服务不起 agent 的白盒引擎 IT。）

注册 endpoint 背后的真实基础设施是 IT 设施的事——第一方插件在 `src/it` 里用 Testcontainers
起一次性容器并注册其地址，这就是预期形态：**生产代码里的 driver 永不起容器；起容器的是测试层。**

要零容器先行，demo 的 `instance-mode` 展示了另一个方向：在测试里把你的 instanceless driver
翻成实例池 backed 形态，不起任何真实基础设施就能演练放置、容量、健康门控。

## 层级 4：黑盒 e2e { #level-4-black-box-e2e }

黑盒 e2e 套件对插件作者是可选设施（不进 Maven 构建）：除 hatchet 外的每个第一方插件都带一份，经纯 HTTP
驱动容器化的 kailash 栈。想在 IT 之上再加部署形态校验时照抄。

## 命令速查 { #command-cheat-sheet }

```bash
# 单测（driver + sdk 两模块）
./mvnw test -pl plugins/kailash-plugin-yourcat/kailash-plugin-yourcat-driver,plugins/kailash-plugin-yourcat/kailash-plugin-yourcat-sdk

# driver 契约 IT（层级 2——经 harness 直调 driver，无引擎）
./mvnw test-compile failsafe:integration-test -pl :kailash-plugin-yourcat-driver \
  -Dit.test=YourCatDriverContractIT failsafe:verify

# 引擎集成 smoke（层级 3——REST 全链；必须先 test-compile，failsafe 不重编译）
./mvnw test-compile failsafe:integration-test -pl plugins/kailash-plugin-yourcat/kailash-plugin-yourcat-driver \
  -Dit.test=YourSlotLifecycleIT failsafe:verify
```

IT 需要 `kailash-app`/`kailash-test` artifact（harness 还需要 `kailash-sdk` 的 test
jar）在本地 Maven 仓库——克隆后先对这几个模块跑一次
`./mvnw install -DskipTests`。
