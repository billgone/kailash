---
tags: [client]
---

# Maven 仓库

Maven 找不到 Kailash 构件时，先检查仓库配置和版本。公开的 Pages 仓库地址如下，
不需要账号或 token。这里提供 parent POM、`kailash-sdk`、`kailash-client-java`、
`kailash-test`、除 demo 外各插件的 sdk/driver，以及 `kailash-cdp-relay` 和
`kailash-redis-common`：

```text
https://billgone.github.io/maven/
```

仓库通过 HTTPS 匿名提供 Maven 构件，不需要账号或 token。

## Pages 与 Maven Central 的版本差异

每个 kailash release 都会发布到 Pages 仓库；其后只有人工挑选的部分版本会再发到
Maven Central。Central 上传不从源码重新构建任何东西——它按 Pages release manifest
登记的文件逐个重新下载、逐文件核对 SHA-256，再按同样的字节重新打包——所以两边
都存在的版本字节完全一致。

实际用法：

- **Pages 永远有最新 release**——把它当主仓库。
- **Central 以更慢的节奏收到挑选过的版本**——你的构建恰好钉在其中某个版本时，
  Central 也能用。
- 两个仓库都配上，构建解析到哪个有你要的版本就用哪个。

## 仓库配置

需要在你的构建中显式加仓库；依赖 POM 不带 `<repositories>`，不会自动加进来。
只给当前项目使用时，把下面配置放进 `pom.xml`：

```xml
<repositories>
    <repository>
        <id>wxcount-maven</id>
        <url>https://billgone.github.io/maven/</url>
    </repository>
</repositories>
```

用户级——写在 `~/.m2/settings.xml` 里，对这台机器上的所有构建生效：

```xml
<settings xmlns="http://maven.apache.org/SETTINGS/1.0.0">
  <profiles>
    <profile>
      <id>wxcount-maven</id>
      <repositories>
        <repository>
          <id>wxcount-maven</id>
          <url>https://billgone.github.io/maven/</url>
        </repository>
      </repositories>
    </profile>
  </profiles>
  <activeProfiles>
    <activeProfile>wxcount-maven</activeProfile>
  </activeProfiles>
</settings>
```

Gradle（Kotlin DSL）：

```kotlin
repositories {
    mavenCentral()
    maven { url = uri("https://billgone.github.io/maven/") }
}
```

## 固定版本与动态版本

固定版本（`X.Y.Z`）直接按目录树解析——不经过任何 metadata。动态版本
（`[1.0,2.0)`、`1.+`、Gradle 的 `latest.release`）要读 `maven-metadata.xml`——仓库
按 artifact 各自提供，每次 release 重新生成。Gradle 会缓存动态版本的解析结果：
验证刚发布的 release 时带上 `--refresh-dependencies`，否则缓存可能继续用旧版本
应答。`-SNAPSHOT` 版本一律不发布。

## 验证签名

每个发布构件（POM/JAR，包括 sources、javadoc、tests jar）都有配套的 `<file>.asc`
分离签名。Maven 和 Gradle 不会自动验签；如果你的构建要求验证，按下面步骤处理。
`maven-metadata.xml` 及其 checksum 每次发布都会重建，但不附签名。

签名公钥随仓库工具一起发布：

```bash
curl -fsSLO https://raw.githubusercontent.com/billgone/maven/master/tools/keys/wxcount-release.asc
gpg --show-keys --with-fingerprint wxcount-release.asc
```

指纹必须是：

```text
6C1F 74FA 8C76 8886 1CFD 653F F1D7 6E03 9925 D973
```

导入一次公钥，然后对下载到的 artifact 成对验证：

```bash
gpg --import wxcount-release.asc
gpg --verify kailash-sdk-X.Y.Z.jar.asc kailash-sdk-X.Y.Z.jar
```

发布流水线在文件落进仓库之前会验证每份构件签名——构件文件旁边缺 `.asc` 是发布
bug，不是有意省略。

## URL 不是永久契约

`https://billgone.github.io/maven/` 是当前阶段的消费地址。如果仓库将来迁离
GitHub Pages——预案是容量/带宽吃紧时迁 Cloudflare R2——且前面没有挂自定义域名，
base URL 可能改变，构建侧需要相应更新仓库配置。迁移应保留已发布版本及其内容；
已缓存到本地的构件通常不需要重新下载。

## 发布内容

group 是 `com.wxcount`。Pages 仓库镜像 release bundle：`kailash-sdk`（含
[插件测试 harness](../plugin-development/testing.zh.md) 用的 `tests` classifier
jar）、`kailash-client-java`、`kailash-test`、各层 parent POM、
`kailash-cdp-relay` / `kailash-redis-common` 两个共享库，以及 **demo 插件之外**
各 category 插件的 sdk/driver 对（demo 源码随仓库分发、充当第三方插件参照模板，
其 sdk/driver 刻意排除在发布之外）。不在这里发布的：运行时/应用模块
（`kailash-app`、`kailash-agent`、`kailash-agent-core`、`kailash-cdp-relay-app`、
`kailash-web`、`kailash-camellia`）与非 Java client 的 Maven 模块——这些模块走
各自的发布渠道（Docker 镜像、PyPI、npm、crates.io、Go 模块路径），不经这个
Maven 仓库。
