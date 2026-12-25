---
tags: [plugin-dev]
---

# 插件结构 { #anatomy }

想让 Kailash 管理一种新资源，不需要修改 core。写一个插件，提供契约 jar 和 driver jar：
前者说明请求长什么样，后者执行资源操作。先按下面的目录拆好模块，再看
[SPI 契约](spi-contract.zh.md)实现方法，最后按[打包与加载](packaging-loading.zh.md)装进服务。

插件是**JVM 内加载的 jar**，不会自行启动独立进程。分离部署时，控制面需要 sdk jar
来解析 spec 和列出 category；agent 需要 sdk jar 与 driver jar 来执行资源操作。内嵌部署时，
两者位于同一 JVM，共用 classpath。第三方 jar 按宿主挂载到 `/plugins`；具体加载配置见
[打包与加载](packaging-loading.zh.md)。控制面镜像不包含 driver，slot 操作由 agent 执行。

!!! note "从示例开始"

    不确定某个方法该怎么写时，先看
    [`kailash-plugin-demo`](https://github.com/billgone/kailash/tree/master/plugins/kailash-plugin-demo)。
    它不需要容器，是本组代码示例的基础；其他第一方插件提供对应资源的完整实现。

## 交付物：两个 jar { #the-deliverable-two-jars }

一个聚合模块下放 sdk 和 driver 两个子模块，各自生成 jar。按第一方插件的结构创建即可：

```text
your-plugin/                              # 聚合 pom（packaging=pom，不产 jar）
├── pom.xml                               # modules = sdk + driver
├── your-plugin-sdk/                      # 契约 jar：DTO + SpecModule 报到单（sdk jar 里声明 spec 类与翻译入口的注册文件，经 ServiceLoader 发现）
│   └── src/main/
│       ├── java/.../YourSlotSpec.java        # @JsonTypeName("yourcat") extends SlotSpec
│       ├── java/.../YourSeedSpec.java        # @JsonTypeName("yourcat") extends SeedSpec
│       ├── java/.../YourSpecModule.java      # implements SpecModule（+ 翻译器）
│       └── resources/META-INF/services/
│           └── com.wxcount.kailash.sdk.spi.SpecModule
└── your-plugin-driver/                   # 运行时 jar：SlotDriver 实现 + 装配
    └── src/main/
        ├── java/.../driver/YourSlotDriver.java
        ├── java/.../driver/YourPluginAutoConfiguration.java
        └── resources/META-INF/spring/
            └── org.springframework.boot.autoconfigure.AutoConfiguration.imports
```

**sdk jar——契约。** 包含 `SlotSpec`/`SeedSpec` 子类（带 `@JsonTypeName`）、
声明这些类型与翻译入口的 `SpecModule` 对象，以及 spec 翻译器。ServiceLoader 注册文件
列出 `SpecModule` 实现类名，供宿主发现该对象。sdk 只依赖
`kailash-sdk`。server 之外的消费方——generated client、集成测试——引 sdk jar
来写对 `spec.category`，见 [spec 与凭证](../concepts/specs-credentials.zh.md)。

**driver jar——运行时。** `SlotDriver` 实现 + 把它暴露成 bean 的 Spring
auto-configuration。依赖 sdk jar、你的基础设施客户端库、engine——engine
依赖编译期只是名字字符串守卫，实际以 `test` scope 引入（见
[Spring 装配](spi-contract.zh.md#spring-wiring)）。

分别把所需 jar 放入对应宿主的 `/plugins`。driver
不自起、不管理容器：基础设施实例由部署侧在归属 agent 的 `agent.yml` 里申报，运行期按名解析
（[实例池与放置](../concepts/instances-placement.zh.md)）。

## 零 core diff 为什么成立 { #why-zero-core-diff-works }

core 不需要写你的插件名，是因为宿主通过两个标准机制找到它：

1. **`SpecModule` 元信息对象**——经 `java.util.ServiceLoader` 从 sdk jar 的
   `META-INF/services/...` 文件发现，**engine** 消费（spec 反序列化、category 存在性、字段内省）——引擎镜像不装
   driver，category 对控制面仍可见靠的就是它。
2. **driver bean**——经 Spring Boot auto-configuration 从 driver jar 的
   `AutoConfiguration.imports` 文件装配。**agent 的**注册表注入 `List<SlotDriver>`
   收集自己 classpath 上全部 driver bean。

各宿主还会执行重复 category 检查和其他一致性检查，见
[启动对账](packaging-loading.zh.md#startup-reconciliation)。控制面发现 sdk 后能列出 category，
但这不证明 agent 已加载对应 driver。还需检查实例健康，并实际执行 acquire/use/release。

第一方 sdk 随控制面镜像分发，sdk 与 driver 随 agent 镜像分发。第三方部署按相同的
宿主分工挂载 jar；内嵌部署则在同一个 `/plugins` 目录提供 sdk 和 driver。

## 包与命名约定 { #package-and-naming-conventions }

沿用这些命名，后面查示例、定位 sdk 和 driver 会更方便：

- 聚合 artifact `kailash-plugin-<cat>`，子模块 `kailash-plugin-<cat>-sdk` 与
  `kailash-plugin-<cat>-driver`。
- sdk 类放 `com.wxcount.kailash.plugin.<cat>` 包；driver 类放
  `com.wxcount.kailash.plugin.<cat>.driver` 包。
- `categoryId()`（driver）与 `@JsonTypeName`（DTO）用同一个 category 字符串，如
  `"postgresql"`、`"yourcat"`。
- sdk 与 driver 子模块共用 reactor 版本号，它同时就是 jar manifest 里申报的
  `kailash-sdk` 契约版本（[manifest](packaging-loading.zh.md#the-manifest-kailash-sdk-version)）。

## 参考实现 { #reference-implementations }

- **`kailash-plugin-demo`**——最小模板：内存状态机、零容器、connection 自写（demo 无网络资源，
  即基础字段全 null 的子类）。driver 经 `kailash.plugin.demo.instance-mode` 开关保留 instanceless 形态
  （缺省关），但 agent-only 拓扑下引擎对一切 acquire 都做注册实例放置——部署形态开 instance-mode 并在
  agent 的 `agent.yml` 里申报一个 demo 实例（full 参考栈申报 `demo-1`；[Demo](../categories/demo.zh.md)）。
- **`kailash-plugin-pg` / `kailash-plugin-es`**——完整实例池范式：`InstanceHandle`
  为键的客户端缓存、凭证组、权限级隔离、`supportedVersions()` 与协议级健康探测
  （[PostgreSQL](../categories/postgresql.zh.md)、[Elasticsearch](../categories/elasticsearch.zh.md)）。
