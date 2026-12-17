//
// Copyright (c) 2026 Yiting Qiang
// SPDX-License-Identifier: BUSL-1.1
//

package i18n

func init() {
	RegisterZh(map[string]string{
		"version does not accept arguments (got %q)":                                                             "version 不接受参数（得到了 %q）",
		"available flags are [--json] [--watch] [--config-dir <dir>] [--state-dir <dir>] [--chisel-path <path>]": "可用旗标为 [--json] [--watch] [--config-dir <目录>] [--state-dir <目录>] [--chisel-path <路径>]",
		"parent monitor could not start; continuing without it":                                                  "父死监控启用失败，按无监控继续",
		"available flags are [--config-dir <dir>] [--state-dir <dir>] [--chisel-path <path>]":                    "可用旗标为 [--config-dir <目录>] [--state-dir <目录>] [--chisel-path <路径>]",
		"check accepts exactly one argument --stdin (usage: check --stdin)":                                      "check 只接受唯一参数 --stdin（用法：check --stdin）",
		"read standard input: %w": "读标准输入: %w",
		"get service manager: %w": "获取服务管理器: %w",
		"configure accepts exactly one argument --stdin (usage: configure --stdin)": "configure 只接受唯一参数 --stdin（用法：configure --stdin）",

		"%s does not accept arguments (got %q)":                                    "%s 不接受参数（得到了 %q）",
		"logs does not accept arguments (got %q)":                                  "logs 不接受参数（得到了 %q）",
		"unknown autostart argument %q: expected on, off, or no argument to query": "不认识的 autostart 参数 %q：应为 on、off，或不带参数查询",
		"autostart accepts at most one argument (got %d)":                          "autostart 最多接受一个参数（收到了 %d 个）",
		"no logs yet: %s does not exist — the background program has not run yet (run configure first to save the config; the service manager starts it after install)": "还没有日志：%s 不存在——后台程序还没跑过（先 configure 保存配置，装好后由服务管理器拉起）",
		"read log file %s: %w":                               "读日志文件 %s: %w",
		"prepare-upgrade does not accept arguments (got %q)": "prepare-upgrade 不接受参数（得到了 %q）",
		"--system is not supported: system-level installation is handled by the .deb package; the install command only provides user-level installation": "--system 不受支持：系统级安装由 .deb 安装包承担，命令行的 install 只提供用户级安装",
		"unknown flag %q: %s":                                   "不认识的旗标 %q：%s",
		"--config-dir requires a directory argument":            "--config-dir 需要跟一个目录参数",
		"--state-dir requires a directory argument":             "--state-dir 需要跟一个目录参数",
		"--chisel-path requires a path argument":                "--chisel-path 需要跟一个路径参数",
		"unknown command: expected one of [%s], got no command": "未知命令：应是 [%s] 之一，但没有给命令",
		"unknown command %q: available commands are [%s]":       "未知命令 %q：可用命令有 [%s]",
		"available flags are [--user] [--linger]":               "可用旗标为 [--user] [--linger]",
		"available flags are [--purge]":                         "可用旗标为 [--purge]",

		"cannot determine whether the current user may perform this operation: %w":                                                                                                              "无法确认当前用户的操作权限：%w",
		"the current user is not allowed to do this operation (system-level installation requires root)":                                                                                        "当前用户没有权限做这个操作（系统级安装需要 root）",
		"the Linux home path contains a carriage return or line feed and cannot be used for a Desktop Entry: %q":                                                                                "Linux home 路径含回车或换行，无法写入 Desktop Entry：%q",
		"system-level installation is managed by the .deb package; to install a new version use dpkg -i / apt install; the command-line install/uninstall only target user-level installations": "系统级安装由 .deb 包管理，安装请用 dpkg -i / apt install 安装新版本；命令行的 install/uninstall 只针对用户级安装",
		"system-level installation is managed by the .deb package; to uninstall use apt remove / dpkg -r; the command-line install/uninstall only target user-level installations":              "系统级安装由 .deb 包管理，卸载请用 apt remove / dpkg -r；命令行的 install/uninstall 只针对用户级安装",
		"prepare-upgrade is only for the Windows MSI upgrade script (design §4); Linux has no MSI package — overwrite the program files and run install --user to upgrade":                      "prepare-upgrade 只给 Windows 的 MSI 升级脚本用（设计 §4），Linux 没有 MSI 安装包，升级直接覆盖程序文件后运行 install --user",

		"--linger can only be used with a Linux user-level installation (macOS has no linger mechanism)":                                                                                                  "--linger 只能与 Linux 用户级安装一起用（macOS 没有 linger 机制）",
		"--linger can only be used with a Linux user-level installation (Windows has no linger mechanism)":                                                                                                "--linger 只能与 Linux 用户级安装一起用（Windows 没有 linger 机制）",
		"prepare-upgrade is only for the Windows MSI upgrade script (design §4); macOS has no MSI package — drag the new Kailash Tunnel Client.app into ~/Applications and run install --user to upgrade": "prepare-upgrade 只给 Windows 的 MSI 升级脚本用（设计 §4），macOS 没有 MSI 安装包，升级把新的 Kailash Tunnel Client.app 拖进 ~/Applications 后运行 install --user",

		"create state directory %s: %w":      "创建状态目录 %s: %w",
		"create log directory %s: %w":        "创建日志目录 %s: %w",
		"open startup diagnostic log %s: %w": "打开启动诊断日志 %s: %w",
		"os.NewFile returned nil":            "os.NewFile 返回 nil",

		"warning: the Docker form of the tunnel client is still running (container kailash-tunnel-client); install does not stop it — migrate to the native form before use:": "警告：隧道客户端的 Docker 形态还在运行（容器 kailash-tunnel-client）；install 不会代停——请先迁移到原生形态再用：",
		"  1. Stop the Docker form: docker compose -f tunnel-client/docker-compose.yml down (or stop whatever script you used to run it).":                                    "  1. 停掉 Docker 形态：docker compose -f tunnel-client/docker-compose.yml down（或停掉你原来启动它的脚本）。",
		"  2. Fill the four values from your compose env file (server address, user, password, SOCKS port) into a native client.env.":                                         "  2. 把 compose env 文件里的四个值（服务器地址、用户名、密码、SOCKS 端口）填进原生 client.env。",
		"  3. Install the native form (see the README section \"Migrating from the Docker form\").":                                                                           "  3. 安装原生形态（见 README 的「Migrating from the Docker form」一节）。",

		"show the config window only, without the tray icon; exit when the window closes": "只显示配置窗口，不创建托盘；关闭窗口后退出",
	})
}
