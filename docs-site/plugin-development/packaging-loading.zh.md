---
tags: [plugin-dev]
---

# 打包与加载 { #packaging-loading }

jar 编译好了，还要让正确的进程加载它。先检查 manifest 的 SDK 版本和依赖，再把
sdk、driver 放到各自宿主的 `/plugins`，重启后验证一次实际申请。
如果还没拆好两个模块，先看[插件结构](anatomy.zh.md)；方法实现见 [SPI 契约](spi-contract.zh.md)。

## manifest：`Kailash-Sdk-Version` { #the-manifest-kailash-sdk-version }

manifest 要写你**编译时依赖的 kailash-sdk 版本**。engine 启动时会读取
`META-INF/MANIFEST.MF`；major 不同就拒绝启动，避免把针对 1.x 编译的插件运行在 2.x 上。

第一方仓在根 pom 的 `pluginManagement` 统一注入一次：

```xml
<plugin>
  <groupId>org.apache.maven.plugins</groupId>
  <artifactId>maven-jar-plugin</artifactId>
  <configuration>
    <archive>
      <manifestEntries>
        <Kailash-Sdk-Version>${project.version}</Kailash-Sdk-Version>
      </manifestEntries>
    </archive>
  </configuration>
</plugin>
```

第一方 reactor 里项目版本与 SDK 版本一致，所以示例用 `${project.version}`。
你的插件通常有自己的版本号，不能据此推断依赖的 SDK 版本；单独声明属性再写进 manifest：

```xml
<properties>
  <kailash.sdk.version>X.Y.Z</kailash.sdk.version>
</properties>

<Kailash-Sdk-Version>${kailash.sdk.version}</Kailash-Sdk-Version>
```

categories 端点把这个 manifest 值作为 `sdkVersion` 字段展示。

## thin jar 与依赖规则 { #thin-jars-and-dependency-rules }

插件 jar 是 **thin jar**——第三方运行时依赖经插件目录上 classpath（`LOADER_PATH`
整目录加载）。agent 镜像里已有的 jar（`BOOT-INF/lib`：sdk/wxcount/spring/jackson
等）按文件名去重——**不要重复打包**。

- **与 kailash 同源的依赖**（spring/jackson/wxcount 等）：用 `provided` scope，或从 `kailash-sdk`
  传递——镜像已提供。
- **插件专属的第三方库**（如你的私有 SDK 客户端）：作为 runtime 依赖，把它们的 jar 和你的 sdk/driver jar
  一起放进挂载的插件目录——整目录上 classpath。

### 版本冲突：shade relocation { #version-conflicts-shade-relocation }

私有依赖与镜像中的库使用相同 artifact、不同版本时，会造成同一 classpath 上的冲突。
可用 `maven-shade-plugin` 的 **relocation** 将私有依赖的 Java 包重定位到插件自己的
命名空间，避免类名冲突。包重定位不等于修改 Maven artifact 坐标：

```xml
<plugin>
  <groupId>org.apache.maven.plugins</groupId>
  <artifactId>maven-shade-plugin</artifactId>
  <executions>
    <execution>
      <phase>package</phase>
      <goals><goal>shade</goal></goals>
      <configuration>
        <relocations>
          <relocation>
            <pattern>com.conflicting.lib</pattern>
            <shadedPattern>com.example.yourplugin.shaded.com.conflicting.lib</shadedPattern>
          </relocation>
        </relocations>

        <transformers>
          <transformer implementation="org.apache.maven.plugins.shade.resource.ManifestResourceTransformer">
            <manifestEntries>
              <Kailash-Sdk-Version>${kailash.sdk.version}</Kailash-Sdk-Version>
            </manifestEntries>
          </transformer>

          <transformer implementation="org.apache.maven.plugins.shade.resource.ServicesResourceTransformer"/>
        </transformers>
      </configuration>
    </execution>
  </executions>
</plugin>
```

启动期守门：engine 侧扫描 classpath 上同 artifact
多版本共存 → fail-fast（`KailashSpecRegistrar.conflictDetect` 扫的是 engine classpath，含 `/plugins` 挂载目录）。

## 部署：挂载 `/plugins` { #deployment-mounting-plugins }

先按部署方式选挂载位置。分离部署有两个 JVM，需要两份 classpath；内嵌部署共用一个：

| 宿主 | 需要的 jar | 原因 |
| --- | --- | --- |
| engine（`kailash` 服务，kailash-app 镜像） | **sdk jar** | spec 发现在 engine JVM 里：`SpecModuleRegistry` 用 `ServiceLoader` 加载 `SpecModule`（`META-INF/services/com.wxcount.kailash.sdk.spi.SpecModule`），`KailashSpecRegistrar` 基于这份报到做撞号对账 + Jackson 子类型注册。engine classpath 上没有 sdk jar，控制面就不认识你的 category。 |
| agent（`kailash-agent` 服务） | **driver jar**（+ 它依赖的 sdk jar） | driver 在 agent 里执行（`AgentDriverRegistry` 收集 driver bean；`AgentSpecModules` 在 agent 侧跑同款 ServiceLoader spec 发现供 acquire 路由用）。十一个第一方 driver 是 agent fat jar 的 compile 依赖（`AgentDriverConfiguration` 显式装配）。 |
| embedded（一体式组合镜像） | **两者都要** | 组合镜像以 app 镜像为基底、内嵌 agent 与引擎同 JVM——两条发现路径共用同一 classpath 和同一个 `/plugins` 目录。 |

1. **打 jar**——`mvn package` 产出 sdk jar + driver jar（+ 插件专属 runtime 依赖 jar）。
2. **建插件目录**——compose 文件旁建一个目录（例如 `plugins/`），按上表放入你的拓扑所需的 jar。
3. **挂载**——在栈的 `docker-compose.yml` 里，把目录只读挂到所需服务的 `/plugins`（compose 文件用注释行
   标出了 agent 侧的挂载位）：

   ```yaml
   services:
     kailash:                    # engine——spec 发现（sdk jar）
       volumes:
         #- ./plugins:/plugins:ro
     kailash-agent:              # agent——driver 执行（driver jar）
       volumes:
         #- ./plugins:/plugins:ro
   ```

   各镜像的加载机制：**kailash-app 镜像**自带 Spring Boot `PropertiesLauncher` 且 Dockerfile 已设
   `LOADER_PATH=/plugins`——engine 挂载开箱即用。**embedded 组合镜像** `FROM` app 镜像构建，继承同款
   `/plugins` 加载路径、一个挂载点同时装两份 jar。**kailash-agent 镜像**把第一方 driver 打进自己的 fat jar
   （`BOOT-INF/lib`）；它的 compose 文件带同款 `./plugins` 注释行、即第三方 driver jar 的指定挂载位。
   **重启才加载——不支持热插拔、热卸载。**
4. **重启 kailash**——重启 compose 栈（down + up，见
   [Compose 栈参考](../administration/compose-stack.zh.md)）。
5. **启用你的 category**——新 category 缺省即 **disabled**（`kailash.plugin.<cat>.enabled`
   基线缺省 `false`）：在 compose 文件里设 env 基线，或运行期经 enable 端点打开
   （[实例与开关](../administration/instances-and-enablement.zh.md)）。disabled
   期间 category 可见但 acquire 报 400。
6. **验证控制面发现 sdk**——`GET /api/categories` 应列出你的 category，含 `supportedVersions`、
   `sdkVersion` 和 `enabled`。这一步不证明 agent driver 已可用。
7. **申报实例**——每个 category 都需至少一个健康申报实例才能服务 acquire（没有 instanceless 路径、也没有
   注册 REST）：把实例加进 agent 的 `agent.yml`
   （name/category/version/endpoint/admin 凭证/capacity——schema 见
   [实例与开关](../administration/instances-and-enablement.zh.md)），重启 agent，由它的 register 上报。
   `GET /api/categories/<cat>/instances` 出现且 `healthy=true` 即就绪。

## 启动对账 { #startup-reconciliation }

启动检查由各宿主分别执行。重复 category 和版本冲突会阻止启动；缺少 driver 的结果
取决于实例声明和后续操作，不能统一视为启动校验。具体如下：

| 宿主 | 规则 | 后果 |
|---|---|---|
| engine——spec 报到撞号 | 两个 spec 报到（sdk jar）声明同 category id | 拒启动 |
| engine——classpath 版本分歧 | engine classpath 上同 artifact 多版本共存 | 拒启动 |
| agent——driver 撞号 | 两个 driver bean 注册同一 `categoryId()` | 拒启动 |
| agent——缺少 driver | 有 sdk 元信息但无本地 driver bean | 不统一表现为启动失败。上报版本清单为 `null`；实例声明非空版本时注册可能被拒。版本为空且其他校验通过时可登记，但心跳报告不健康，执行该 category 操作会报错。 |

engine↔agent 的 sdk 一致性是发版纪律而非运行期检查：两镜像同仓同版本构建，配对升级是运维规则
（升级控制面前先停 agent、升完再起新 agent）。

验证插件不能只看进程启动或 category 列表。确认 sdk 和 driver 分别被正确宿主加载，
实例注册且健康，然后实际执行一次 acquire/use/release。启动失败时按错误信息检查
重复 category、版本冲突等具体规则；运行时错误则继续检查 driver 与实例配置。
