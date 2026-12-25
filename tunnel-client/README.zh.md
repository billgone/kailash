# Kailash 隧道 Client

[English](README.md) | 简体中文

Kailash 隧道 client 是一组用户级小程序，为 kailash chrome slot 打一条回到
你机器的路：一个命令行程序（`kailash-tunnel-client`）、一个可选的桌面托盘
程序，以及内置的 `chisel` 二进制（带拨号白名单的 fork）。

它和 kailash 的关系：测试在 kailash 服务器上 acquire 一个 chrome slot 时，
slot 里的远程 Chrome 要打开的往往是 `http://127.0.0.1:<port>` 这类只存在于
测试者机器上的地址。隧道 client 从你的机器向外连上 kailash 隧道（chisel）
server，并在 kailash 侧反向注册一个 SOCKS 端口；远程 Chrome 被配置成
`socks5://<kailash-host>:<your-port>`，于是每个请求都穿过隧道、由你的机器
发起连接。

两种运行方式：

1. **原生安装（推荐）**——从 GitHub Releases 下载对应平台的包；按用户
   安装、登录后后台常驻，可选托盘图标。Linux、macOS、Windows 都支持。
2. **Docker Compose**——仅 Linux；见[以 Docker 运行](#以-docker-运行)。

默认 client 只拨回环目标（`127.0.0.0/8` 和 `::1`，任意端口）——kailash 的
用例 URL 永远是 `127.0.0.1:*`，这样已经够用。更多目标可显式加入白名单
（见[配置](#配置)）。

## 你需要准备什么

- 一个启用了隧道（chisel）server 的 kailash 部署，和一个 kailash 账号——
  同一账号同时用于 kailash API 和隧道。
- 一个分配给你的 SOCKS 端口。每个并发在线的隧道 client 都要独占一个端口；
  两个 client 共用一个端口会撞（见[排障](#排障)）。

## 安装（原生，推荐）

安装包发布在本仓的 GitHub Releases 页面
（`https://github.com/billgone/kailash/releases`）。一次完整发布包含：

| 文件 | 是什么 |
|---|---|
| `kailash-tunnel-client-<version>-linux-amd64.tar.gz` / `...linux-arm64.tar.gz` | Linux，按用户安装（推荐） |
| `kailash-tunnel-client_<version>_amd64.deb` / `..._arm64.deb` | Linux 系统级包：CLI + chisel + systemd 服务 |
| `kailash-tunnel-client-ui_<version>_amd64.deb` / `..._arm64.deb` | Linux 系统级包：托盘程序（可选，依赖基础包） |
| `kailash-tunnel-client-<version>-win-amd64.msi` / `...win-arm64.msi` | Windows 安装器（按用户） |
| `kailash-tunnel-client-<version>-macos-amd64.dmg` / `...macos-arm64.dmg` | macOS 应用（amd64 = Intel，arm64 = Apple Silicon） |
| `SHA256SUMS.txt` | 上面所有文件的 SHA-256 校验值 |

`<version>` 是不带 `v` 前缀的发布版本号，例如 `0.10.4`。

### Linux，按用户安装（无需 root）

解开压缩包，在解出来的目录里运行安装器：

```bash
tar xzf kailash-tunnel-client-<version>-linux-<arch>.tar.gz
cd kailash-tunnel-client
./kailash-tunnel-client install --user
```

`<arch>` 是 `amd64` 或 `arm64`。这条命令把三个程序拷进 `~/.local/`
（`~/.local/bin/kailash-tunnel-client`，托盘程序和 chisel 在
`~/.local/share/kailash-tunnel-client/` 下），写入 systemd user unit 和
两个 desktop entry，注册登录时自动启动的后台服务。桌面会话里运行时还会
打开托盘的配置窗口。

可选：想让隧道开机即可用（登录之前），显式加 `--linger`：

```bash
kailash-tunnel-client install --user --linger
```

（`--linger` 仅限 Linux；部分发行版不允许普通用户启用它。）

### Linux，系统级 `.deb`（服务器场景，可选）

`.deb` 包面向「隧道开机即起、先于任何登录」的服务器场景。系统级安装、
需要 root：

```bash
sudo dpkg -i kailash-tunnel-client_<version>_<arch>.deb
```

基础包含 CLI、chisel 和一个 systemd system unit；无 GUI 依赖，以动态系统
用户运行。托盘 UI 包（`kailash-tunnel-client-ui_<version>_<arch>.deb`）
可选，要求同版本的基础包，并依赖 `libgtk-4-1 (>= 4.14)`——Ubuntu 24.04
或 Debian 13 及更新。Debian 12 只装基础包。

系统级配置放在 `/etc/credstore/kailash-tunnel-client.env`（root 所有、
`0600`）。写完后执行 `sudo systemctl restart kailash-tunnel-client`。
控制系统服务（`configure`、`start`、`stop`、`restart`）需要 root。

### macOS

1. 下载与你芯片对应的 DMG（amd64 = Intel，arm64 = Apple Silicon），打开，
   把 **Kailash Tunnel Client.app** 拖进个人 Applications 目录
   （`~/Applications`）。
2. 应用只有 ad hoc 签名（无 Developer ID、无 notarization），Gatekeeper
   会拦第一次启动：在 Finder 里右键应用点**打开**，或到**系统设置 →
   隐私与安全性**点**仍要打开**。
3. 注册后台服务（无需 `sudo`）：

   ```bash
   "$HOME/Applications/Kailash Tunnel Client.app/Contents/MacOS/kailash-tunnel-client" install --user
   ```

会注册两个 LaunchAgent：后台隧道和托盘程序，都在登录时启动。配置：
`~/Library/Application Support/Kailash Tunnel Client/client.env`。
日志：`~/Library/Logs/kailash-tunnel-client/client.log`。

### Windows

下载与你架构对应的 MSI（amd64 或 arm64；支持 Windows 10 和全部 Windows 11
版本），双击安装。安装器按用户运行——不弹管理员确认（UAC）——欢迎页显示
许可文本，许可文本也会作为 `LICENSE` 安装进安装目录。

文件装到 `%LOCALAPPDATA%\Programs\Kailash Tunnel Client\`；该目录会加进
你的用户 `PATH`（已经开着的终端要重开才能看到）。后台隧道是登录时启动的
按用户计划任务；托盘程序经注册表 `Run` 项自启。

配置：`%LOCALAPPDATA%\Kailash Tunnel Client\client.env`。
日志：`%LOCALAPPDATA%\Kailash Tunnel Client\client.log`。

### 安装之后

安装不会创建配置文件。首次启动时后台程序会等一份配置（托盘图标显示红色；
不会循环重启）。接下来看[配置](#配置)。

## 配置

原生 client 从用户自己的目录读 `client.env`：

| 平台 | 路径 |
|---|---|
| Linux（按用户） | `~/.config/kailash-tunnel-client/client.env` |
| Linux（系统 `.deb`） | `/etc/credstore/kailash-tunnel-client.env`（root，`0600`） |
| macOS | `~/Library/Application Support/Kailash Tunnel Client/client.env` |
| Windows | `%LOCALAPPDATA%\Kailash Tunnel Client\client.env` |

五个键、四个必填：

```text
# 隧道 server 地址，host:port（chisel server 控制口）。
KAILASH_TUNNEL_SERVER=<host:port>
KAILASH_CLIENT_USER=<你的 kailash 用户名>
KAILASH_CLIENT_PASSWORD=<你的 kailash 密码>
# 在 kailash 侧注册的 SOCKS 端口；每个隧道 client 一个端口。
KAILASH_SOCKS_PORT=<1-65535>
# 可选：额外拨号目标，逗号分隔（见下文）。
KAILASH_EXTRA_DIAL_TARGETS=
```

文件语法：UTF-8 无 BOM，每行一个 `KEY=VALUE`，`#` 开头的行是注释。值按
字面取用——不带引号、没有转义序列、不支持行内注释。密码里出现空格、
`#`、`\`、`=` 等字符时原样保留。

### 拨号目标

默认 client 只拨回环地址（`127.0.0.0/8` 和 `::1`，任意端口）。要让远程
Chrome 访问你机器上其他地址的服务（比如局域网地址），往
`KAILASH_EXTRA_DIAL_TARGETS` 里加逗号分隔的条目，例如：

```text
KAILASH_EXTRA_DIAL_TARGETS=198.51.100.7,myhost.example.com
```

每个条目对应 chisel fork 的一条 `--dial-allow`（主机名、地址或
`host:port` 对）。拨号策略在隧道启动时固定；改了要重启（见下文）。

### 应用变更

- 手改 `client.env` 后执行 `kailash-tunnel-client restart`。文件内容与
  运行中隧道所用配置不一致时，`status` 会报 `"restartPending": true`。
- 托盘程序的配置窗口会校验、保存并替你重启。
- 脚本场景用 `configure --stdin`：从标准输入读一个 JSON 对象（凭证走
  stdin，永不走命令行参数），校验、保存，后台程序在运行则重启它：

  ```bash
  kailash-tunnel-client configure --stdin <<'EOF'
  {"server": "tunnel.example.com:49100", "user": "alice",
   "password": "…", "socksPort": 11081, "extraDialTargets": []}
  EOF
  ```

- 只想校验配置并试连 server、**不保存也不碰运行中的隧道**，用
  `check --stdin`：读同样的 JSON，退出码 `0`（有效且可达）、`20`（无效）
  或 `24`（连不上 / 认证失败）。

### 开机自启动

三个平台的客户端都会在登录时自动启动（Windows：计划任务 + 注册表
`Run` 值；macOS：两个 LaunchAgent；Linux：systemd 用户单元 + XDG
autostart 条目）。配置窗口里有**开机自启动**开关，命令行也有对应命令：

```bash
kailash-tunnel-client autostart          # 查询：输出 "on" 或 "off"
kailash-tunnel-client autostart off      # 关闭
kailash-tunnel-client autostart on       # 开启
```

开关只改变**下次登录**的行为——不会启动或停止当前正在运行的隧道。
停止客户端（`stop` 或托盘的停止）也会一并撤销自启；启动则恢复。两者
驱动的是同一份底层状态，开关显示的永远是真实状态。重装或升级都会
保留你的选择。

## 以 Docker 运行

Docker 形态**仅限 Linux**：容器用 `network_mode: host`，因为拨号目标是
你机器上的回环地址——在 bridge 网络里 `127.0.0.1` 是容器自己。

写一个与 `client.env` 同样五个键的 env 文件（见[配置](#配置)），然后：

```bash
# 启动（容器名：kailash-tunnel-client）
docker compose -f tunnel-client/docker-compose.yml --env-file <你的-env-文件> up -d

# 停止
docker compose -f tunnel-client/docker-compose.yml down

# 日志——出现 "Connected (Latency …)" 即隧道已通
docker logs kailash-tunnel-client
```

镜像与原生包内置的是同一个 chisel fork，发布为
`ghcr.io/billgone/kailash-chisel`。

**Docker 里的拨号策略。** 容器与原生 client 的默认一致：只允许回环目标。
compose 文件里设了

```text
CHISEL_DIAL_ALLOW="loopback${KAILASH_EXTRA_DIAL_TARGETS:+,$KAILASH_EXTRA_DIAL_TARGETS}"
```

所以不在 env 文件里设 `KAILASH_EXTRA_DIAL_TARGETS` 时，`CHISEL_DIAL_ALLOW`
就是 `loopback`；要放宽就在 env 文件里设它（逗号分隔的 `--dial-allow`
条目），然后重新 `up -d` 重建容器。

## Windows 注意事项

三个值得知道的行为：

1. **`kailash-tunnel-clientw.exe` 不是第二个程序。** 它是同一个 CLI 编译成
   GUI 子系统二进制的产物，让计划任务启动它时不闪控制台黑窗。它是给任务
   计划器用的；你自己永远不需要跑它——终端里用 `kailash-tunnel-client.exe`。
2. **升级失败回滚后，隧道不会自己回来。** 跑一次
   `kailash-tunnel-client start`，或者等下次登录（任务在登录时启动隧道）。
3. **手工拷贝的旧版本会让升级失败。** 安装器替换文件前会调用已安装 CLI 的
   `prepare-upgrade` 命令来停掉运行中的程序。如果你手工往机器上拷过旧版本
   程序，那份拷贝不认识这个命令，升级会失败并回滚。升级前先停掉手工拷贝的
   那份（`kailash-tunnel-client stop`）或卸载它，再跑新安装器。

## 升级

升级保留配置，也保留隧道当时是运行还是停止的状态：

- **Linux（tar.gz）**：下载新压缩包，解开，再跑一次
  `./kailash-tunnel-client install --user`。
- **Linux（.deb）**：`sudo dpkg -i` 新基础包（装了 UI 包的一起装）。
- **macOS**：打开新 DMG，把应用拖到 `~/Applications`（覆盖旧的），再跑一次
  `install --user` 命令。
- **Windows**：跑新 MSI；原地升级，依旧不弹管理员确认。升级前在运行的
  隧道，升级后继续运行。升级失败回滚的情况见
  [Windows 注意事项](#windows-注意事项)。

用 `kailash-tunnel-client version` 确认新版本。

## 卸载

原生安装：

```bash
kailash-tunnel-client uninstall
```

这会停止并禁用后台服务、删除注册的程序文件。**配置和日志保留。** 加
`--purge` 一并删除。

各平台的补充：

- **Windows**：经**设置 → 应用 → 安装的应用 → Kailash Tunnel Client**
  卸载（移除 MSI 产品）。配置保留；之后想手工清干净，删掉
  `%LOCALAPPDATA%\Kailash Tunnel Client\` 目录（配置、日志和运行状态文件）。
- **macOS**：跑 `uninstall` 命令，然后自己删掉
  `~/Applications/Kailash Tunnel Client.app`。
- **Linux（.deb）**：`sudo apt remove kailash-tunnel-client kailash-tunnel-client-ui`
  保留配置文件；`sudo apt purge ...` 连配置和日志一起删。

## 从 Docker 形态迁移

1. 停掉 Docker 形态：`docker compose -f tunnel-client/docker-compose.yml down`
   （或停掉你原来用来跑它的脚本）。
2. 把 compose env 文件里的值抄进原生 `client.env`（服务器地址、用户名、
   密码、SOCKS 端口；额外拨号目标挪进 `KAILASH_EXTRA_DIAL_TARGETS`）。
3. 安装原生形态（见[安装](#安装原生推荐)）。

注意：

- `install` 不会替你停掉还在运行的 `kailash-tunnel-client` 容器；检测到时
  会打印警告和迁移步骤。
- 给每个隧道 client 分配各自的 SOCKS 端口。

## 语言

CLI、后台诊断输出和托盘 UI 自动跟随系统语言（中文或英文）。设
`KAILASH_LANG=zh` 或 `KAILASH_LANG=en` 可以覆盖，例如：

```bash
KAILASH_LANG=zh kailash-tunnel-client status
KAILASH_LANG=en kailash-tunnel-client status
```

覆盖只对当次进程生效。Windows 用用户首选 UI 语言；macOS 在无 locale 启动时
（比如经 launchd）用 `AppleLocale`；Linux 依次用 `LC_ALL`、`LC_MESSAGES`、
`LANG`。安装器按钮和许可文本保持英文——MSI 只带一套内置 UI 语言，
`.deb`/DMG 安装没有向导。

## 排障

**查看当前状态。** `kailash-tunnel-client status` 输出一个 JSON 对象，关键字段：
`configState`（`client.env` 是否存在且有效）、`serviceState`（后台程序是否
在运行）、`connectionState`（`connected` = 隧道已通）、`lastError`、
`deniedDials` 和 `restartPending`。`status --watch` 每次变化都会打印；
`kailash-tunnel-client logs` 打印最近的日志行。

**`lastError` 是 `server rejected the client configuration`（中文：
`服务器拒绝了配置`）。** 隧道 server 拒绝了这个 client 的注册，且刻意不告诉
client 原因。最常见的原因：SOCKS 端口已被另一个隧道 client 注册——每个
并发在线的 client 都要独占端口。在 `client.env` 里换个端口再重启。
`kailash-tunnel-client check --stdin` 会在这类错误后附常见原因提示。

**认证失败。** `connectionState` 是 `disconnected` 且 `lastError` 是
`认证失败`——检查 `client.env` 里的 `KAILASH_CLIENT_USER` /
`KAILASH_CLIENT_PASSWORD`。

**GNOME 上没有托盘图标。** 没装 AppIndicator 扩展的 GNOME 设计上就没有
托盘图标。用应用网格里的 **Kailash Tunnel Client** 入口——它直接打开配置
窗口——或者用 CLI。KDE、Xfce 等环境托盘图标正常。

**日志在哪？**

| 安装形态 | 日志文件 |
|---|---|
| Linux，按用户 | `~/.local/state/kailash-tunnel-client/client.log` |
| Linux，系统 `.deb` | `/var/log/kailash-tunnel-client/client.log` |
| macOS | `~/Library/Logs/kailash-tunnel-client/client.log` |
| Windows | `%LOCALAPPDATA%\Kailash Tunnel Client\client.log` |
| Windows 安装器（MSI 钩子） | `%LOCALAPPDATA%\Kailash Tunnel Client\installer.log` |

## 端到端验证隧道（可选）

`tunnel-client/tests/probe_loopback.py` 验证整条链路真的能用：它起一个含
随机标记的本地 HTTP 页面，acquire 一个远程代理指向你 SOCKS 端口的 chrome
slot，经 CDP 驱动远程 Chrome 打开 `http://127.0.0.1:<port>` 穿过隧道，断言
标记出现。随后断言非回环目标被拨号策略拒绝（`deniedDials` 增加、隧道保持
连接），以及重新配置放行后，额外白名单目标变为可达。

前置条件：

- Python 3，装好 `kailash-client` 包（**0.10.x 或更新**）、`playwright`
  （含 Chromium）和 `requests`。
- 一个在跑的隧道 server，和一个能与它完成握手的 kailash 账号。
- kailash server 启用了 `chrome` category。
- 一个**没有被本机隧道 client 注册**的 SOCKS 端口（一个 client 一个端口；
  撞了会报 `server rejected the client configuration`（中文：
  `服务器拒绝了配置`），见[排障](#排障)）。
- **本机没有安装隧道 client。** 探针驱动自己的临时实例，检测到
  `kailash-tunnel-client` 安装会拒绝运行。
- 凭证只走环境变量——永不走命令行参数。

用法：

```bash
python3 tunnel-client/tests/probe_loopback.py \
  --cli <被测 kailash-tunnel-client 二进制的路径> \
  --chisel <chisel 二进制的路径> \
  [--server <host:port>]      # 缺省：$KAILASH_TUNNEL_SERVER
  [--api-base <url>]          # 缺省：$KAILASH_BASE_URL，或 $KAILASH_HOST + $KAILASH_API_PORT
  [--socks-port <port>]       # 缺省：$KAILASH_SOCKS_PORT
  [--timeout <seconds>]       # 单步等待上限；缺省 120
  [--work-dir <dir>]          # 缺省：系统临时目录下新建目录
  [--extra-target-ip <ip>]    # 拒绝/放行步骤用的非回环目标；
                              # 缺省：自动探测的本机局域网 IP
  [--keep]                    # 保留工作目录（诊断用）；
                              # 缺省：结束时删除
```

环境变量：`KAILASH_CLIENT_USER` 和 `KAILASH_CLIENT_PASSWORD` 必填；
`KAILASH_TUNNEL_SERVER`、`KAILASH_SOCKS_PORT` 和 `KAILASH_BASE_URL`（或
`KAILASH_HOST` + `KAILASH_API_PORT`）是对应旗标的缺省值。

退出码：`0` 七步全过；`1` 探针失败（步骤号、等待的条件和最后观察到的状态
快照打印到 stderr）；`2` 参数错误。

## 从源码构建

在装了 Python 3.11 或更新版本的 Linux 机器上（只用标准库——外部工具自动
下载）：

```bash
python3 tunnel-client/build-packages.py
```

一次构建全部三个平台的包（六个交叉编译目标）。`--linux`、`--macos`、
`--windows` 限定平台；`--version` 覆盖版本号（缺省读 `.mvn/maven.config`）。
构建工具由 kailash 仓的 `envtools` 供给：Go、nfpm、zapp、resvg、rsrc 钉在
`tools/` 下的固定路径（在 kailash 仓跑一次 `venv/bin/python env.py` 供给，
sha256 全程钉验；构建脚本只消费固定路径，缺件时 fail-fast 并指引跑 env.py），
chisel fork 六平台二进制由构建脚本自己按钉值常量下载校验。
构建 Linux 包额外要求构建机有 `systemd-analyze`（Debian 和 Ubuntu 的
systemd 自带；容器里装 `systemd` 包）。没有 systemd 的机器用 `--windows`
和 `--macos` 只构建另外两个平台。

构建已在 Debian 12 和 Ubuntu 26.04（GitHub 托管 runner 用的发行版）上
验证；其他发行版不承诺。最小化容器镜像既没有 `python3` 也没有
`ca-certificates`——在里面构建时两个都要装（真机和 CI runner 本来就有）。

细节见 [PACKAGING.md](PACKAGING.md)。
