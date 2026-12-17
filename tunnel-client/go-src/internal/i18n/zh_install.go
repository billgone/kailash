//
// Copyright (c) 2026 Yiting Qiang
// SPDX-License-Identifier: BUSL-1.1
//

package i18n

func init() {
	RegisterZh(map[string]string{
		"failed to create directory %s: %w": "创建目录 %s: %w",
		"failed to read source file %s: %w": "读安装源文件 %s: %w",
		"failed to remove %s: %w":           "删除 %s: %w",

		"failed to locate install source (own executable): %w":                                                                                                               "定位安装源（自身可执行文件）: %w",
		"missing program file %s in install source (%v) — incomplete package? the three files must sit in the same directory":                                                "安装源缺程序文件 %s（%v）——安装包不完整？三个文件要在同一目录",
		"Linux home path contains a carriage return or line feed and cannot be written into a Desktop Entry: %q":                                                             "Linux home 路径含回车或换行，无法写入 Desktop Entry：%q",
		"a system-level instance is already installed (unit file %s exists): system-level and user-level installs cannot coexist, uninstall one before installing the other": "已安装系统级实例（单元文件 %s 存在）：系统级和用户级不能并存，卸载其一后再装另一种",
		"upgrade: failed to stop the old program: %w":                                                                                                                        "升级：停止旧程序失败：%w",
		"failed to create state directory: %w":                                                                                                                               "创建状态目录: %w",
		"failed to write unit file: %w":                                                                                                                                      "写单元文件: %w",
		"failed to write application menu entry: %w":                                                                                                                         "写应用列表入口: %w",
		"failed to write tray autostart entry: %w":                                                                                                                           "写托盘自启: %w",
		"daemon-reload failed: %w":                                                                                                                                           "daemon-reload 失败：%w",

		"upgrade: failed to restart: %w": "升级：重新启动失败：%w",

		"failed to remove share directory %s (not empty?): %w":  "删除 share 目录 %s（非空？）: %w",
		"failed to remove state files: %w":                      "删状态文件: %w",
		"failed to remove state directory (including logs): %w": "删状态目录（含日志）: %w",
		"failed to remove config directory: %w":                 "删配置目录: %w",
		"cannot determine current unit state: %w":               "无法确认单元当前状态：%w",
		"cannot determine whether the unit is enabled: %w":      "无法确认单元是否已启用：%w",
		"systemctl --user %s failed (exit code %d): %s":         "systemctl --user %s 失败（退出码 %d）：%s",
		"failed to enable linger: %w":                           "启用 linger 失败：%w",
		"failed to enable linger (exit code %d): %s":            "启用 linger 失败（退出码 %d）：%s",
		"failed to verify linger result: %w":                    "核对 linger 结果失败：%w",
		"linger was not enabled (show-user output %q) — some distributions require an administrator to allow user-level linger first": "linger 没有启用成功（show-user 输出 %q）——有些发行版需要管理员先放开用户级 linger 的策略",
		"failed to launch tray: %w": "启动托盘失败：%w",

		"--linger is a Linux user-level install option; macOS has no linger mechanism":                   "--linger 是 Linux 用户级安装的选项，macOS 没有 linger 机制",
		"%s not found (%v) — drag Kailash Tunnel Client.app into ~/Applications first, then run install": "没找到 %s（%v）——先把 Kailash Tunnel Client.app 拖进 ~/Applications 再运行 install",
		"upgrade: failed to stop the old background program: %w":                                         "升级：停掉旧的后台程序失败：%w",
		"failed to create log directory: %w":                                                             "创建日志目录: %w",
		"failed to write background program plist: %w":                                                   "写后台程序 plist: %w",
		"failed to write tray plist: %w":                                                                 "写托盘 plist: %w",
		"upgrade: failed to reload the background program: %w":                                           "升级：重新加载后台程序失败：%w",
		"failed to remove background program: %w":                                                        "移除后台程序失败：%w",
		"failed to remove tray: %w":                                                                      "移除托盘失败：%w",
		"failed to clear the background program disable record: %w":                                      "清除后台程序的禁用记录失败：%w",
		"failed to clear the tray disable record: %w":                                                    "清除托盘的禁用记录失败：%w",
		"failed to remove state directory (including config): %w":                                        "删状态目录（含配置）: %w",
		"failed to remove log directory: %w":                                                             "删日志目录: %w",
		"launchctl enable exit code %d: %s":                                                              "launchctl enable 退出码 %d：%s",
		"launchctl bootstrap exit code %d: %s":                                                           "launchctl bootstrap 退出码 %d：%s",

		"failed to open registry key HKCU\\%s: %w":                                                                                            "打开注册表键 HKCU\\%s: %w",
		"failed to read registry value HKCU\\%s\\%s: %w":                                                                                      "读注册表值 HKCU\\%s\\%s: %w",
		"failed to open/create registry key HKCU\\%s: %w":                                                                                     "打开/创建注册表键 HKCU\\%s: %w",
		"failed to write registry value HKCU\\%s\\%s: %w":                                                                                     "写注册表值 HKCU\\%s\\%s: %w",
		"failed to delete registry value HKCU\\%s\\%s: %w":                                                                                    "删注册表值 HKCU\\%s\\%s: %w",
		"--linger is a Linux user-level install option; Windows has no linger mechanism":                                                      "--linger 是 Linux 用户级安装的选项，Windows 没有 linger 机制",
		"upgrade: failed to disable the old task: %w":                                                                                         "升级：禁用旧任务失败：%w",
		"upgrade: failed to restore the user's disabled state: %w":                                                                            "升级：恢复用户停用状态失败：%w",
		"upgrade: failed to restore the enabled state: %w":                                                                                    "升级：恢复启用失败：%w",
		"upgrade: failed to restart the background program: %w":                                                                               "升级：重新启动后台程序失败：%w",
		"prepare-upgrade: failed to disable the scheduled task: %w":                                                                           "prepare-upgrade：禁用计划任务失败：%w",
		"prepare-upgrade: failed to terminate the background process: %w":                                                                     "prepare-upgrade：结束后台进程失败：%w",
		"prepare-upgrade: failed to restore the scheduled task enabled state: %w":                                                             "prepare-upgrade：恢复计划任务启用状态失败：%w",
		"failed to empty state directory %s (control.lock and the directory itself are cleaned up by the CLI after it releases the lock): %w": "清空状态目录 %s（control.lock 与目录本身由命令行层释放锁后清理）: %w",
		"failed to remove subdirectory %s under the state directory: %w":                                                                      "删状态目录下的子目录 %s: %w",
		"failed to import the scheduled task (%v); deleting the temporary task.xml %s failed as well (%v), remove it manually":                "导入计划任务失败（%v）；临时 task.xml %s 删除也失败（%v），请手工删除",
		"failed to import the scheduled task: %w":                                                                                             "导入计划任务失败: %w",
		"failed to delete the temporary task.xml %s (a file containing the SID and local paths must not stay on disk): %w":                    "删除临时 task.xml %s 失败（含 SID 与本机路径的文件不能留盘）: %w",
		"failed to terminate the tray (exit code %d): %s":                                                                                     "结束托盘失败（退出码 %d）：%s",
		"failed to set the state directory ACL (exit code %d): %s":                                                                            "设置状态目录 ACL 失败（退出码 %d）：%s",

		"schtasks %s exit code %d: %s; probing whether the task exists failed as well: %v": "schtasks %s 退出码 %d：%s；核实任务是否存在也失败：%v",
	})
}
