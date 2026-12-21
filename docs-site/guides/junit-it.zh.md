---
tags: [guide]
---

# JUnit 集成测试

JUnit 测试类总要申请资源、准备数据、结束后清理？这些重复代码可以交给
`kailash-client-java` 的 fixture。通常选 `KailashSlotExtension` 接入 JUnit 回调；
需要自己控制时机时，用实现了 `AutoCloseable` 的 `KailashSlot`。
还没安装 client 的话，先看 [Java](../clients/java.zh.md)。

## 声明式：`KailashSlotExtension` { #the-declarative-way-kailashslotextension }

声明一个 `@RegisterExtension` 字段，把 spec 和连接配置交给 extension。创建
extension 时不联网；使用密码凭证时，`beforeAll`（或你调 `acquireNow()` 时）才会
登录，`Credentials.token(...)` 与 `Credentials.none()` 不登录。extension 会在
JUnit 的相应回调中申请、恢复和释放资源：

```java
import com.wxcount.kailash.client.Credentials;
import com.wxcount.kailash.client.test.KailashSlotExtension;
import com.wxcount.kailash.plugin.pg.PgSeedSpec;
import com.wxcount.kailash.plugin.pg.PgSlotSpec;
import java.util.List;
import org.junit.jupiter.api.extension.RegisterExtension;

class OrdersRepositoryIT {

  static PgSlotSpec spec() {
    PgSlotSpec spec = new PgSlotSpec(
        "orders",
        new PgSeedSpec(List.of(
            "CREATE TABLE orders (id INT PRIMARY KEY, status VARCHAR(20))",
            "INSERT INTO orders VALUES (1, 'open')")));
    spec.setCallerApp("orders-it");
    spec.setCallerRun("local");
    spec.setTimeoutSeconds(900);
    return spec;
  }

  @RegisterExtension
  static KailashSlotExtension kailash =
      KailashSlotExtension.forSpec(
          "http://<your-host>:48080", spec(), Credentials.password("<user>", "<password>"));

  // @BeforeAll: build your own JDBC / ES / ... client from kailash.urls(),
  // kailash.credentials() and kailash.resourceName() — the fixtures deliberately
  // do not construct business clients for you.
}
```

各回调依次做的事：

- `beforeAll`——acquire slot（含 provision：seed 在这一步加载），随后立即 snapshot。
  这个快照就是每个测试方法起步的基线。
- `beforeEach`——将快照覆盖的数据恢复到基线。结构变更等限制因 category 而异，
  见[快照说明](../concepts/snapshots.zh.md)。
- `afterAll`——释放（底层 schema/index 等一并删掉）并关闭 HTTP
  client。

在你自己的 `@BeforeAll` 里用的访问器：`urls()`（拿来即用的连接串，按客户端选键）、
`connection()`（结构化连接字段）、`resourceName()`（schema / index / tenant 名）、
`credentials()`（username+password，hatchet 是 token）。其中 `urls()`、`connection()`、
`credentials()` 在 acquire 还没发生（一般是 `beforeAll`）之前返回 `null`。

不需要每个测试都恢复快照时，有两个现成选项：

- `forSpec(baseUrl, spec, restoreEnabled, credentials)`——acquire 时仍 snapshot，
  但跳过逐测试的 restore。给那些自己在 `@BeforeAll` 里制备整类共享 fixture 的套件。
- `forSpecWithoutSnapshot(baseUrl, spec, credentials)`——完全不 snapshot。给只需要
  连接信息和生命周期的套件（比如测管理面本身的测试）。对这种 slot 调 `restore()` 会
  直接报错。

值得知道的行为：

- **失败会直接抛出来。** 服务端响应缺 `slotId`/`snapshotId` 是 `AssertionError`；release
  失败会从 `afterAll` 抛出来。不会在背后吞掉或偷偷重试。
- **`@Nested` 内部类共享外层 slot。** static `@RegisterExtension` 会被嵌套测试类继承，
  extension 只在最外层容器结束时才 release——内部类永远不会撞上一个关了一半的
  client。
- **Spring `@DynamicPropertySource` 早于 `beforeAll` 执行。** 如果某个属性（比如
  数据源 URL）在容器刷新时就需要 slot 连接信息，在 `@DynamicPropertySource` 方法里先调
  `kailash.acquireNow()`——它立即 acquire 且幂等，之后的 `beforeAll` 会跳过。

## 手动式：`KailashSlot` { #the-manual-way-kailashslot }

不走 JUnit 回调，或希望把 fixture 放在自己的静态 holder 中，就直接管理 `KailashSlot`：

```java
import com.wxcount.kailash.client.Credentials;
import com.wxcount.kailash.client.test.KailashSlot;

KailashSlot slot = KailashSlot.acquire(
    "http://<your-host>:48080", spec(), Credentials.password("<user>", "<password>"));
try {
  // slot.urls(), slot.resourceName(), slot.credentials() ...
  slot.restore();   // roll back to the acquire-time snapshot
} finally {
  slot.close();     // 释放 + 关闭 HTTP client
}
```

`KailashSlot.acquireWithoutSnapshot(...)` 对应 extension 的无快照路径；它的
`restore()` 按设计直接报错。

## TTL 怎么取 { #picking-the-ttl }

`timeoutSeconds` 必填，不能超过服务端 `kailash.slot.max-timeout`（默认 1h）。示例使用
**900 秒**，实际应按整个测试类的预期运行时长设置，而不是按单个方法设置。
正常结束时由 extension 的 `afterAll`（或你的 `finally`）释放 slot；进程崩溃而未释放时，
后台任务会在到期后回收。

## 接下来 { #whats-next }

同样的生命周期在 pytest 里的写法见 [pytest fixture](pytest-fixtures.zh.md)；快照抓了
什么、配额怎么算，见 [Seed 与快照](seeds-and-snapshots.zh.md)。
