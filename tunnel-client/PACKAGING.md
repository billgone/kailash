# kailash-tunnel-client 打包与构建

> 本文描述当前的真实构建形态：全部构建任务已实施，`python3
> tunnel-client/build-packages.py` 一条命令把源码变成全部 11 个发布产物。
> 构建在 Linux 上完成（不需要 Mac 或 Windows 构建机），外部工具按版本钉点
> 自动下载校验。

## 一、构建入口：build-packages.py

一条命令出全部产物（在仓根或任意目录执行，只用 Python 标准库；Python 不低于 3.11）：

```bash
python3 tunnel-client/build-packages.py
```

参数：

| 参数 | 作用 |
|---|---|
| `--linux` | 只构建 Linux 产物（2 个 tar.gz + 4 个 deb） |
| `--macos` | 只构建 macOS 产物（2 个 DMG） |
| `--windows` | 只构建 Windows 产物（2 个 MSI；打包后做九项内容核对，见第三节） |
| `--version X.Y.Z` | 版本号；不给则从仓根 `.mvn/maven.config` 的 `-Drevision` 读（必须是 X.Y.Z 三段数字） |
| `--compile-only` | 只交叉编译选中平台的目标，不打包（调试用） |

三个平台开关都不传时构建全部平台。

### 前提条件

- Python 不低于 3.11（只用标准库，不装任何第三方包）。极简容器镜像（如
  `debian:12-slim`）连 `python3` 都没有，装的时候把 `ca-certificates`
  一起装上——脚本要按 sha256 校验下载的外部工具；真实的 Debian 12 /
  Ubuntu 26.04 机器和 GitHub 的 runner 都自带这两样，不用装。
- 打 Linux 的包还要求构建机 `PATH` 上有 `systemd-analyze`：`.deb` 里带 systemd
  单元文件，构建脚本在打包后调 `systemd-analyze verify` 核对它。这是除 Python
  之外构建脚本唯一依赖的宿主机程序。这个检查的边界：
  - `systemd-analyze verify` 按构建机上的 systemd 推导单元之间的依赖关系，核对
    结果和构建机的 systemd 版本绑定。
  - 实测通过的是 systemd 252（Debian 12）和 259（`ubuntu:26.04` 容器，包版本
    `259.9-0ubuntu0.1`，和 GitHub Actions 钉定的 `ubuntu-26.04` runner 镜像
    说明里的相同）；其它 systemd 版本没有测过。
  - Debian、Ubuntu 自带 `systemd-analyze`；容器里要另装 `systemd` 这个包
    （`debian:12-slim` 装完 `python3` 之后仍然没有它）。
  - 不带 systemd 的机器打不了 Linux 的包，只能用 `--windows`、`--macos` 打
    另外两个平台的。
- 外部工具不需要预装，供给分两路（2026-12-20 收编，见第二节）：Go、nfpm、
  zapp、resvg、rsrc 取 kailash 仓 `envtools.py` 的固定路径
  （`tools/<工具>/<版本>/`，env.py 一次供给钉验，缺失 fail-fast 指引跑 env.py）；
  chisel fork 六平台二进制仍由构建脚本按模块常量钉值下载校验、缓存在
  `tunnel-client/stage/`。
- 只在 Debian 12 和 Ubuntu 26.04 这两种系统上验证过（见下节）；别的发行版
  不承诺。

实测记录（2026-12-15；做法和构建脚本核对 `.deb` 里单元文件的相同：把 `.deb`
解到一个临时根，把构建机的 `/usr/lib/systemd/system/` 并进这个根，再
`systemd-analyze verify --root=<根>
/usr/lib/systemd/system/kailash-tunnel-client.service`）：

| 环境 | systemd 版本 | 结果 |
|---|---|---|
| 开发机 Debian 12 | 252（252.39-1~deb12u2） | 通过：无输出，退出码 0 |
| `ubuntu:26.04` 容器 | 259（259.9-0ubuntu0.1） | 通过：无输出，退出码 0 |

容器里照做的命令（`<仓库>` 代仓库根；容器要能联网装 `systemd` 包，走代理的
机器给 `docker run` 加 `-e http_proxy=<代理地址>` 等环境变量——大小写两套
都设，并带 `-e no_proxy=localhost,127.0.0.1 -e NO_PROXY=localhost,127.0.0.1`）：

```bash
docker run --rm -v <仓库>/tunnel-client/dist:/in:ro ubuntu:26.04 sh -c '
  apt-get update && DEBIAN_FRONTEND=noninteractive apt-get install -y --no-install-recommends systemd binutils
  mkdir -p /root/k && ar p /in/kailash-tunnel-client_0.10.4_amd64.deb data.tar.gz | tar xz -C /root/k
  mkdir -p /root/k/usr/lib/systemd/system && cp -a /usr/lib/systemd/system/. /root/k/usr/lib/systemd/system/
  systemd-analyze --version | head -1
  systemd-analyze verify --root=/root/k /usr/lib/systemd/system/kailash-tunnel-client.service; echo "退出码=$?"'
```

两个环境各跑一次：`systemd-analyze --version` 的第一行分别是
`systemd 252 (252.39-1~deb12u2)` 和 `systemd 259 (259.9-0ubuntu0.1)`；两次
verify 本身都没有任何输出（没有任何告警），最后一行都是 `退出码=0`。

### 在哪些机器上实测过（2026-12-15）

六个场景全部真实跑完，结果如下。容器场景都从 `stage/` 为空的可写拷贝出发
（只拷源码树，不带任何缓存），证明外部工具确实由构建脚本自己下载、校验；
S0 用开发机真实仓的既有缓存。

| 场景 | 机器 | 先装了什么 | 跑的命令 | 退出码 | `dist/` 产物 | `sha256sum -c` |
|---|---|---|---|---|---|---|
| S0 | 开发机 Debian 12 | 无 | `python3 tunnel-client/build-packages.py` | 0（Linux 因输入指纹未变跳过，macOS、Windows 真实重建，见下注）；再跑一次三个平台全部跳过，退出码也是 0 | 10 个产物 + `SHA256SUMS.txt`，共 11 个文件 | 10/10 OK |
| S1a | `debian:12-slim` 容器 | `python3`、`ca-certificates` | `python3 tunnel-client/build-packages.py --windows --macos` | 0（389 秒） | 4 个产物，没有 `SHA256SUMS.txt`（部分构建按设计不写清单） | 不适用（没有清单可查） |
| S1b | `debian:12-slim` 容器（`stage/` 空） | `python3` | `python3 tunnel-client/build-packages.py --linux` | 1（在开头的前提检查处停下，报错点名 `systemd-analyze`；`stage/` 里 0 个文件，`dist/` 不存在） | — | — |
| S2 | `ubuntu:26.04` 容器 | `python3`、`systemd`、`ca-certificates` | `python3 tunnel-client/build-packages.py --linux --windows --macos` | 0（337 秒） | 11 个文件 | 10/10 OK |
| S2b | `ubuntu:26.04` 容器，构建前把 `/usr/bin/dpkg-deb` 挪走 | 同 S2 | 同 S2 | 0（343 秒） | 11 个文件 | 10/10 OK |
| S3 | `ubuntu:26.04` 容器（Python 3.14.4，与 GitHub 的 ubuntu-26.04 runner 相同） | 同 S2 | `python3 -m pytest tunnel-client/tests/` | 0（320 个测试全过；320 为 review 修复后补跑，Python 3.14.4，2026-12-15） | — | — |

- S0 首跑里 Linux 平台没有重新构建：三分钟前刚在开发机构建过 Linux，输入
  指纹未变，脚本按「输入指纹与跳过」的规则跳过（macOS、Windows 真实重建）。
  三个平台全部重新构建的那次是 review 修复之后的最终验证（2026-12-15，
  开发机，产物与指纹记录一致）。
- S1a 只选了两个平台：部分构建不写 `SHA256SUMS.txt` 是「输入指纹与跳过」
  一节写明的设计行为，4 个产物、缺清单不是缺文件。
- S2b 把 `/usr/bin/dpkg-deb` 挪走后完整构建照样通过，证明 `.deb` 的核对
  不依赖构建机上的这个工具（脚本自己读 `ar` 归档，见第三节）。
- 极简容器镜像里没有 `python3` 和 `ca-certificates`，容器场景要先装这两样；
  真实的 Debian 12 / Ubuntu 26.04 机器和 GitHub 的 runner 都自带。

### 主流程

```text
1. 取版本号：--version 给了就用它；否则读 .mvn/maven.config（X.Y.Z 闸门把关）
2. 对选中的每个平台算输入指纹；指纹与上次相同且该平台全部产物都在 → 跳过
3. 需要构建的平台：Go 工具链取 envtools 固定路径 → 下载校验 chisel → 生成图标
   （resvg 取 envtools 固定路径）→（Windows 再生成 .syso 资源，rsrc 同）
   → 交叉编译 CLI 和托盘 → 打包（nfpm/zapp 取 envtools 固定路径）→ 自动核对内容与版本
4. 收尾：完整构建写 SHA256SUMS.txt（覆盖 10 个产物），然后核对产物齐全
```

### 版本号：一处注入，五处断言一致

同一个版本号写进：Go 程序的 `version` 输出、deb 的 `Version` 字段、MSI 的
`ProductVersion`、`Info.plist` 的 `CFBundleShortVersionString`、产物文件名。
构建后逐项自动断言一致，任何一项不符整个构建失败。

### 输入指纹与跳过

每个平台一份输入指纹，落在 `tunnel-client/dist/.inputs-<platform>.sha`。
指纹包含：版本号、`--commit` 的值（2026-12-15 起，空串也算一行——它经
ldflags 进二进制的 version 输出，换了 commit 不能复用旧产物；构建时间戳
刻意不进指纹，进了「输入没变」永远不成立、跳过机制失效）、
`build-packages.py`、`msi_reader.py`（它在全部三个平台的
指纹清单里——改它一个文件，三个平台都会重建）、`envtools.py`（工具钉点
唯一真源，顶替退役 pins.env 的位置）、`packaging/icons/`
与 `packaging/<平台>/` 的全部文件、`go-src/` 下的非测试 `.go` 加 `go.mod`、
`go.sum`、`brand/kailash-logo-color.svg`（Linux 和 Windows 另加仓根
`LICENSE`——许可正文装进 deb 的 copyright，MSI 的许可框文字也从它现算）。

跳过条件是「指纹相同**且**该平台的全部产物都在」——只检查产物存在不够，
缺一个就重建。指纹在平台打包与核对全部成功之后才写，中途失败的平台下次
运行会重试。只升版本号也会重建（版本号算进指纹）。

只选部分平台时**不写** `SHA256SUMS.txt`——它只覆盖完整构建的 10 个产物，
写半份清单会让发布方误以为发布物齐全。

## 二、外部工具供给：双模式（envtools 默认 / self 自取）+ chisel 常量钉值

原 `tunnel-client/pins.env`（22 键）已于 2026-12-20 退役。`build-packages.py`
以 `--supply {envtools,self}` 选供给模式（默认 envtools）——两个运行面各有
一条正路，不互为兜底：

- **envtools（默认，内网）**：工具取 kailash 仓 `envtools.py` 的固定路径
  getter（`tools/<工具>/<版本>/`，`env.py` 已下载钉验，缺失时 getter
  fail-fast 指引跑 `venv/bin/python env.py`）。前提是 kailash 仓 venv
  （wxinfra 经 gitea2 pypi 分发）——envtools 的 import 只在这条分支内发生。
- **self（`--supply self`，公开 GitHub runner）**：Go/nfpm/zapp/rsrc 四件按
  `build-packages.py` 模块自带钉值（版本 + 双架构 sha256，与 envtools.py
  同名常量双写）下载校验、缓存在 `stage/`（缓存命中也重新校验）——零
  envtools/wxinfra 依赖，任何 Python ≥3.11 环境可跑。

| 工具 | 用途 |
|---|---|
| Go | 交叉编译 CLI 和托盘 |
| nfpm 2.49.2 | 打 .deb 和 .msi |
| zapp 1.7.1 | 生成 .dmg |
| resvg 0.51.0 | SVG 渲染（图标生成；只被内网 gen-icons 消费，打包本身不再渲染） |
| rsrc 0.10.2 | 生成 Windows 图标资源（.syso） |
| chisel fork `billgone/chisel` 1.12.0-wx.2 | 隧道核心，六个目标各一枚——两种模式都由 `build-packages.py` 模块常量 `CHISEL_FORK_VERSION` + 六平台 `CHISEL_FORK_<OS>_<ARCH>_SHA256` 下载校验、缓存 `stage/` |

Go 的版本号不设常量：唯一真源 = `tunnel-client/go-src/go.mod` 的 `go`
指令（公开 CI 的 setup-go `go-version-file`、check.py 的 GOTOOLCHAIN、
envtools 供给路径、self 模式下载 URL 四处同读这一个文件）。

钉值双写由测试钉住一致：`tests/test_envtools.py`（内网跑）比对
build-packages 常量与 envtools 同名常量逐字相等（chisel linux 两枚 +
四件全组，改任何一处必须同步另一处）；`tunnel-client/tests/test_build_packages.py`
另以 ast 源文本解析形态复核同组钉值（公开 runner 也可跑）。

## 三、11 个发布产物

一次完整发布有 11 个文件，全部落 `tunnel-client/dist/`，构建结束和上传之前
都按清单核对，少一个就算失败：

| # | 产物 | 产出函数（build-packages.py） | 自动核对 |
|---|---|---|---|
| 1–2 | `kailash-tunnel-client-<version>-linux-<arch>.tar.gz` | `package_linux_targz`（CLI + 托盘 + chisel + 英文安装说明） | `tar` 清单逐项、三个可执行文件执行位 |
| 3–4 | `kailash-tunnel-client_<version>_<arch>.deb`（基础包） | `package_deb`（nfpm，`packaging/linux/base.yaml`） | 构建脚本自己读 `ar` 归档的控制部分和数据部分：期望文件表与 `Version` 字段、systemd 单元 `systemd-analyze verify`、LICENSE 落 copyright |
| 5–6 | `kailash-tunnel-client-ui_<version>_<arch>.deb`（UI 包，依赖基础包） | `package_deb`（nfpm，`packaging/linux/ui.yaml`） | 同上（另核 Depends 点名基础包） |
| 7–8 | `kailash-tunnel-client-<version>-win-<arch>.msi` | `msi_package`（nfpm，`packaging/windows/base.yaml` + 三个 bat） | `msi_verify_package` 八项（见下） |
| 9–10 | `kailash-tunnel-client-<version>-macos-<arch>.dmg` | `assemble_macos_app` + `build_macos_dmg`（zapp） | `plistlib` 读回 `CFBundleShortVersionString` 断言版本 |
| 11 | `SHA256SUMS.txt` | `write_checksums`（完整构建时写） | `sha256sum -c SHA256SUMS.txt` 在 `dist/` 里通过 |

`dist/` 里还有两个不是发布产物的子目录，都不入库，发布时只上传表里的 11 个文件：
`build/` 是中间产物（编译出的可执行文件、按模块常量钉值下载校验的 chisel、图标，
见第四、五节）；`msi/` 是每次构建 Windows 时把 `packaging/windows/base.yaml`
按版本和架构填好之后的两份 `windows-<arch>.nfpm.yaml`，nfpm 读的是渲染后的
这一份（2026-12-14 补）。

MSI 的九项内容核对（`msi_verify_package`，Linux 上能做的全部检查）由构建脚本
自己完成：同目录的 `tunnel-client/msi_reader.py`（只用 Python 标准库）直接读
MSI 文件里的表，脚本按列名取单元格逐项比对，不调用任何外部工具、不用设任何
环境变量。九项是（第 9 项 2026-12-16 随开始菜单/桌面快捷方式新增）：
① 文件表四个 exe + LICENSE + LICENSE-SUMMARY.txt 全落安装目录；② 欢迎页
许可框文字与「从 LICENSE 现算的许可摘要」（版权两行、Parameters 标题、
四键参数行（键值合并为单行）加指引句，共 10 行——D26 二轮精简后的形态）逐字相同；
③ 属性表无按机器安装属性、摘要字数统计 10（不提权）；④
`ProductVersion` 等于注入版本；⑤ `UpgradeCode` 等于该架构写死的升级码
（跨版本不变才能原地升级）；⑥ 注册表表只有记安装位置的一行；⑦ 三个维护
bat 原样在包里、路径写死；⑧ 自定义动作的安装执行顺序正确；⑨ 快捷方式表开始菜单加桌面各一条、指向托盘程序（2026-12-16）。

**许可摘要与安装日志（2026-12-15 起）**：欢迎页许可框放不下 LICENSE 全文
（框是 Text 控件、无滚动条，真机确认尾部截断；第一轮截「Notice」之前全部
内容约 22 行仍超约 15 行的可见线），构建脚本打包前用 `msi_license_summary`
从仓根 LICENSE 现算出精简摘要——开头版权两行、`Parameters` 标题行、
Parameters 块里 `Licensor` / `Licensed Work` / `Change Date` /
`Change License` 四键的行及其续行（Additional Use Grant 整段与联系方式块
不进框），补一个空行和一句「全文见安装目录下的 LICENSE」指引，对当前
LICENSE 是 10 行——写到 `dist/msi/LICENSE-SUMMARY.txt`，nfpm 的
`type: license` 条目指向它——框里显示摘要，完整 LICENSE 由普通文件条目
照常装进安装目录（nfpm 对 license 条目也照普通文件安装，安装目录因此多
这一个摘要文件）。另外，三个维护 bat 各自把每次执行追加写进
`%LOCALAPPDATA%\Kailash Tunnel Client\installer.log`（含 CLI 的标准输出与
标准错误、退出码）；2026-12-15 起每个脚本在调主命令之前先跑一次
`CLI version`——日志里认得出这份包的构建批次（版本号 + commit + built）。
nfpm 的自定义动作日志不进 `msiexec /l*v` 命令行，
**安装失败排障时把这个文件要回来**；脚本退出码仍经 `exit /b %RC%` 原样
传回安装器，回滚行为不变。

八项核对的测试素材是一个入库的样本 MSI 和一份用独立工具 `msiinfo` 采的
基准输出（断言是「新读法渲染出的文本和基准逐字节相同」）；样本和基准的
位置、重新生成的办法见 `tunnel-client/tests/fixtures/msi/README.md`，
此处不重复步骤。

Linux 构建机上没有 Windows，MSI 装不装得上归真实机器验收；包内的内容
检查全部在构建时自动完成。同理，DMG 的挂载与 Gatekeeper 行为归 macOS
真机验收（验证指南见 `docs/superpowers/reports/` 下的真机验证指南——仅
内部仓持有）。

## 四、图标生成链

图标的唯一来源是 `brand/kailash-logo-color.svg`（彩色版；彩色版的 `kailash-logo-color.svg` 与 `favicon.svg` 两个 SVG 一个
字节都不改），图标产物全量入库（2026-12-20 起，公开 GitHub runner 构建零
envtools 直接消费入库文件），生成点唯一 = 源仓（内网）check.py 的
go-icons-generate 步（渲染后另有防漂移闸钉住「入库图标与源同步提交」）：

```text
brand/kailash-logo-color.svg
  └─ packaging/icons/gen-icons.py（resvg 取 envtools 固定路径渲染，仅内网可跑）
       ├─ 托盘 PNG ×6：绿/黄/红三态 × 16px/32px
       │    → go-src/internal/tray/assets/（入库；托盘程序 go:embed 编入）
       │    彩色版等比缩到 74% 放左上（`<defs>` 渐变 + 四条路径原样提取），
       │    右下角加带白边的状态圆点（合成模板 packaging/icons/tray-template.svg）
       └─ 应用图标 → packaging/icons/prebuilt/（入库；目录名避开 dist/build——
            两词分别被 .gitignore 与导出引擎目录排除规则挡住进不了公开树）
            ├─ hicolor 七尺寸 PNG（16–256，Linux 应用列表）
            ├─ kailash-tunnel-client.ico（MSI 与 Windows 程序）
            └─ kailash-tunnel-client.icns（.app 与 DMG）
```

单独跑图标生成（产物已最新时自动跳过）：

```bash
python3 tunnel-client/packaging/icons/gen-icons.py          # 产物已最新时自动跳过
python3 tunnel-client/packaging/icons/gen-icons.py --force  # 强制重生成
```

`build-packages.py` 编译任何目标之前先校验入库图标齐全（缺件即红并指引
回源仓重新生成提交）——`go:embed` 找不到托盘 PNG 时整个包编译不过。渲染出
的每张 PNG 落盘前校验结构（签名、块 CRC、尺寸、RGBA）；`.ico`/`.icns`
由已校验的 PNG 封装，写盘走临时文件原子替换。

**Windows 图标嵌入（rsrc）**：编译 Windows 目标之前，rsrc（envtools 固定
路径）从 `.ico` 生成 `.syso` 资源文件放进 CLI 和托盘两个 Go 包目录，Go
链接器把它编进可执行文件；三个 exe 共用同一份资源（各 7 个 RT_ICON +
1 个 RT_GROUP_ICON）。`.syso` 不入库、编完立刻删（两份架构不能混）。

## 五、六个目标的交叉编译

`CGO_ENABLED=0`，Go 版本按 envtools 固定 GOROOT（`envtools.GO_VERSION`），版本号经 `-ldflags "-X
main.version=<版本>"` 注入；2026-12-15 起同一串 ldflags 再注入两枚可追溯性
字段：`-X main.commit=<--commit 的值>`（脚本的可选参数，不传为空串——本机
构建不传，公开仓发布工作流以后传 GITHUB_SHA）和
`-X main.buildStamp=<UTC RFC3339 时间戳>`（每次构建现取、全部目标共用一枚）。
CLI 的 `version` 命令第一行仍是版本号，之后每行一个非空字段
（`commit=…`、`built=…`）：

| 目标 | 产物 |
|---|---|
| linux/amd64、linux/arm64 | `kailash-tunnel-client`、`kailash-tunnel-client-ui` |
| darwin/amd64、darwin/arm64 | 同上（arm64 的可执行文件由 Go 链接器自动带 ad hoc 签名，满足 Apple Silicon 的内核要求；应用包本身不签名、不做公证） |
| windows/amd64、windows/arm64 | `kailash-tunnel-client.exe`（字符界面）、`kailash-tunnel-clientw.exe`（图形界面，给计划任务用）、`kailash-tunnel-client-ui.exe`（图形界面）、`chisel.exe` |

Windows 的托盘和 `clientw` 带 `-H windowsgui`（避免计划任务/托盘启动时
弹出控制台窗口）；终端里用的 CLI 保持字符界面。每个目标的 chisel 从 fork
release 下载、按 `build-packages.py` 的模块常量钉值校验后放进产物目录。

## 六、发布

原生包由公开仓的 GitHub Actions 构建并发布：`release-tunnel-client.yml`
工作流按 tag 检出、只装一个系统包 `p7zip-full`（DMG 列目录核对用）、跑
`python3 tunnel-client/build-packages.py`、
核对 11 个文件齐全并重算 sha256；
`ci.yml` 里的 go job 在每次推送和 PR 时跑测试与六目标交叉编译。日常发版
仍是 kailash 仓的 `publish.py` 流水线，原生包的发布是公开仓里的独立手动
触发工作流（`workflow_dispatch`，带 `dry_run`）。

2027-01-02 起 `release-tunnel-client.yml` 为三 job：build（构建 + 静态核对 +
按平台拆三份 artifact）→ real-machine（六腿真机矩阵）→ publish（矩阵全绿
且 `dry_run=false` 才上传）。真机矩阵在六条 GitHub 托管 runner 腿上各走一遍
完整生命周期：windows-2025 / windows-11-arm 装 MSI（amd64 / arm64）、
macos-26-intel / macos-26 装 DMG（amd64 / arm64）、ubuntu-26.04 /
ubuntu-26.04-arm 装 deb（amd64 / arm64）。每腿由
`tunnel-client/tests/ci/lifecycle_check.py` 真装、断言注册物与初始状态、经
本地 chisel 回环真连（含拨号策略拒/放行）、升级、卸载并核对配置保留，任一
腿红就不上传。升级阶段 Windows 两腿是真升级：公开仓没有上一版包可下，而同
版本 `msiexec /i` 是维护安装（产品已装，维护脚本不执行，验不到升级路径），
所以 build job 在正式构建之前先构一份假旧版 MSI（版本 `0.0.1`、只构
Windows，经 `packages-windows-prev` artifact 交给两腿），腿上先装它、配置并
连上，再装当前版并断言升级后的恢复；Linux / macOS 四腿仍是同版本重装。
UAC 观感、许可框、Gatekeeper 双击路径、托盘 GUI、Win10 / Win11 x64 客户端、
真实上一版 → 当前版的升级、tar.gz 用户级安装等不在矩阵内，仍按真机验证
指南手工验（设计全文：
`docs/superpowers/specs/2027-01-02-tunnel-client-real-machine-ci-design.md`，
仅内部仓持有）。矩阵的验证现状（2027-01-02 如实记）：六腿矩阵已在 Linux
deb 腿本机实跑通过；Windows/macOS 腿待公开仓首次 `dry_run` 真跑验证。

升级 chisel fork 时四处一起改：`envtools.py`（linux 双 sha）、
`scripts/oss-release.py`、`tunnel-client/build-packages.py`（六平台 sha）、
`tunnel-client/go-src/go.mod` 的 replace 行——
用 kailash 仓的 `venv/bin/python update-deps.py --apply
chisel-fork=<带 v 的版本>` 一次改齐（该脚本仅内部仓持有）。

## 七、与旧方案的关键差异（防止旧稿认知回流）

| 旧稿说法 | 现在的事实 |
|---|---|
| 构建入口 `build-packages.sh` | 已退役删除；唯一入口是 `build-packages.py` |
| chisel 用上游 jpillora/chisel 1.12.0 | 用 fork `billgone/chisel` 1.12.0-wx.2（带 `--dial-allow` 拨号白名单），build-packages.py 六平台 sha256 常量钉验 |
| Windows 注册 NSSM 系统服务 | 不用 NSSM、不注册任何系统服务；后台常驻是每用户的 Windows 计划任务 |
| macOS 出 `.pkg`（pkgbuild） | macOS 出 `.app` + `.dmg`，`.app` 装进 DMG 不单独发布 |
| Windows `.msi` 用 WiX v5 | MSI 用 nfpm 生成，和 `.deb` 同一个工具 |
| 版本单一源 = wxinfra env tools.py | 原生包的工具钉点单一源 = kailash 仓 `envtools.py`（Go、nfpm、zapp、resvg、rsrc，2026-12-20 起收编），chisel fork 六平台钉值在 `build-packages.py` 常量（linux 两枚与 envtools 重叠、测试钉住一致）；wxinfra env tools.py 的 chisel 钉点是 env 工具安装（上游 chisel）的钉点，docker 镜像面的 fork 钉点在 envtools.py，三者互不相干 |
| macOS「内网分发」 | 原生包由公开仓 GitHub Actions 发布到 GitHub Releases |

设计全文：`docs/superpowers/specs/2026-12-12-tunnel-client-cross-platform-design.md`；
实施计划：`docs/superpowers/plans/2026-12-12-tunnel-client-{a,b,c,d}-*.md` 与
`docs/superpowers/plans/2026-12-14-tunnel-client-e-build-portability.md`（仅
内部仓持有）。
