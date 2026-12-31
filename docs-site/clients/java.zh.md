---
tags: [client]
---

# Java

Java 测试可以直接调用生成的 API，也可以让 JUnit 5 fixture 管理申请、恢复和释放。
如果测试类每次都要准备资源，后者能省掉重复的生命周期代码。

请求和响应 DTO 直接复用 `kailash-sdk`，不是重新生成的一份 model；具体资源的 spec
来自对应插件 sdk。下面先装 Redis 的依赖，再试一次申请。

## 安装 { #installation }

Maven 坐标以 client README 的表述为准：

```xml
<dependency>
    <groupId>com.wxcount</groupId>
    <artifactId>kailash-client-java</artifactId>
    <version>X.Y.Z</version>
</dependency>

<dependency>
    <groupId>com.wxcount</groupId>
    <artifactId>kailash-plugin-redis-sdk</artifactId>
    <version>X.Y.Z</version>
</dependency>
```

redis 一族每个 category 一个 sdk artifact——`kailash-plugin-redis-sdk`
（`RedisSlotSpec`，`com.wxcount.kailash.plugin.redis`）、`kailash-plugin-redis-pinned-sdk`
（`RedisPinnedSlotSpec`，`com.wxcount.kailash.plugin.redispinned`）与
`kailash-plugin-redis-ns-sdk`（`RedisNsSlotSpec`，
`com.wxcount.kailash.plugin.redisns`）——按你要 acquire 的 category 选配。

client 版本跟随 kailash 发版版本——用与你服务器一致的那个版本。artifact 发布在公共
Maven 仓库：你的构建需要的仓库配置、以及 Pages 与 Maven Central 的版本差异，
见 [Maven 仓库](maven-repository.md)。

## 最小例子 { #minimal-example }

acquire 一个 `redis` slot、打印连接 URL、在 `finally` 里 release（这种形态会把底层资源一起清掉）：

```java
import com.wxcount.kailash.client.Credentials;
import com.wxcount.kailash.client.KailashClient;
import com.wxcount.kailash.client.api.SlotControllerApi;
import com.wxcount.kailash.plugin.redis.RedisSlotSpec;
import com.wxcount.kailash.sdk.dto.AcquireRequest;
import com.wxcount.kailash.sdk.dto.Slot;
import com.wxcount.kailash.sdk.dto.WhenFull;

KailashClient client = KailashClient.builder(
    "http://<your-host>:48080", Credentials.password("<user>", "<password>"))
    .build();
SlotControllerApi slots = new SlotControllerApi(client);

RedisSlotSpec spec = new RedisSlotSpec(null);
spec.setCallerApp("my-app");
spec.setCallerRun("run-1");
spec.setTimeoutSeconds(600);

Slot slot = slots.acquire(
    new AcquireRequest(spec, null, WhenFull.FAIL_FAST, null, "run-1:redis-main"));
try {
    System.out.println(slot.slotId() + " -> " + slot.urls().get("redis"));
} finally {
    slots.release(slot.slotId());
}
```

具体 spec 类是普通 DTO：构造器收 category 专属字段，基类字段用上面的 setter——比如 `PgSlotSpec` 的 `schemaSuffix` 走构造器。各 category 的 spec 形态见 [Categories 章](../categories/redis.zh.md)。

`AcquireRequest` 是 record，第 5 个组件是可选的 `idempotencyKey`（更短的 1/2/3/4 参构造器把它置 null）：你的键绑定的 slot 还活着时，同键 + 原样 spec 重发返回既有 slot，不会建第二个。一次获取一个键；语义与用法见[幂等 acquire](../concepts/slots-lifecycle.zh.md#idempotent-acquire)。

用 `KailashClient.builder(baseUrl, credentials)` 创建 client。builder 返回
`KailashClient.Builder`，`build()` 返回 `KailashClient`。`KailashClient` 内部持有
共享的 `ApiClient`，不是 `ApiClient` 的子类。生成的 API 类可以直接接收
`KailashClient`，所以 `new SlotControllerApi(client)` 不需要适配层。`build()`
内部固定预挂 kailash 的序列化器，`Slot.connection` 字段因此能反序列化。

## 生成的 api 与测试设施 { #generated-apis-and-the-test-fixtures }

生成层是每个端点组一个 api 类——`SlotControllerApi`、`SnapshotControllerApi`、`CategoryControllerApi`、`InstanceControllerApi`、`AuthControllerApi`、`UserControllerApi` 等——都构造在共享的 `ApiClient` 传输层之上。

不想在每个测试类里重复写 acquire/restore/release，就选下面两个 JUnit 5 fixture 之一：

- `KailashSlot`（手动，`AutoCloseable`）——一次调用完成 acquire + 建快照。复用已有
  client 时用 `acquire(client, spec)`；这种路径的 `close()` 不关闭传入的 client。
  `restore()` 把 slot 回滚到该快照（每个 test 前）。`release()` 只释放 slot：服务端
  失败后回到 `ACTIVE` 供重试；在 `RELEASING` 或 `RELEASED` 状态再调用，则抛带
  `SystemErrorCode.ILLEGAL_STATE` 的 `InternalErrorException`，不发请求。`close()`
  会调 `release()`，并关闭由 fixture 自建的 client，因此自建 client 路径一旦
  `close()` 失败就不能重试；需要重试时用 `acquire(client, spec)` 再单独调
  `release()`。acquire 成功后若校验或建快照失败，工厂会释放该 slot，并保留原异常。
- `KailashSlotExtension`（声明式）——同一套生命周期挂进 JUnit 回调，测试类只需声明：

```java
@RegisterExtension
static KailashSlotExtension kailash =
    KailashSlotExtension.forSpec(
        "http://<your-host>:48080", spec, Credentials.password("<user>", "<password>"));
```

`beforeAll` acquire + 建快照，`beforeEach` restore，`afterAll` release。只需要端点、不需要快照/restore 的套件用 `forSpecWithoutSnapshot`。

## 认证 { #authentication }

除登录端点外，`/api/*` 请求需要认证。用
`KailashClient.builder(baseUrl, credentials).build()` 创建 client：

- `Credentials.password(username, password)` 在 `build()` 时登录一次，之后每个
  请求都带返回的 `Bearer` token。服务端 token 有效期为 12 小时。
- `Credentials.token(token)` 不登录，直接发送给定的 token。
- `Credentials.none()` 不登录，也不发送认证头。

`.timeout(...)` 等配置放在 `builder(...)` 和 `build()` 之间。`client.logout()`
吊销 token 后，client 不再发送认证头；要继续使用，调用
`client.login(username, password)` 重新登录。收到 `401` 不会自动重新登录。

完整模型——ROOT/USER/AGENT 三级角色与 slot ownership——见[认证与归属](../concepts/auth-ownership.zh.md)。

## 错误与超时 { #errors-and-timeouts }

4xx/5xx 响应被映射成异常类型（`UnauthorizedException`、`ForbiddenException` 等），携带 `RemoteErrorCode`（code、messageKey、httpStatus）：catch `BaseException` 后读 `getErrorCode().messageKey()` 做分支或 i18n——与其他 client 归一出的 `status` / `message` / `messageKey` 三个字段相同。

`build()` 出来的 client 缺省使用 10 秒超时（wxcount-common 的
`ApiClient.DEFAULT_TIMEOUT`）。要改就在 `build()` 之前调用
`.timeout(Timeout.ofSeconds(30))`；同一个 builder 还支持
`.defaultHeader(name, value)` 与 `.errorMapper(mapper)`。client 不会自动重试。
