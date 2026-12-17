//
// Copyright (c) 2026 Yiting Qiang
// SPDX-License-Identifier: BUSL-1.1
//

package i18n

func init() {
	RegisterZh(map[string]string{
		"the file starts with a UTF-8 BOM, which is not allowed in the configuration file": "文件以 UTF-8 BOM 开头，配置文件不允许 BOM",
		"the file is not valid UTF-8": "文件不是合法的 UTF-8 编码",
		"the configuration file uses CR line endings (classic Mac format); use LF or CRLF instead": "配置文件用的是 CR 换行（旧 Mac 格式），请改用 LF 或 CRLF",
		"line %d is missing '=' (each line must be in key=value form)":                             "第 %d 行缺少等号（每行应为 键=值 的形式）",
		"line %d has an unrecognized configuration key":                                            "第 %d 行有无法识别的配置键",
		"duplicate configuration key":                                                              "重复出现的配置键",
		"required configuration key is missing":                                                    "缺少必填配置键",
		"the value must not be empty":                                                              "值不能为空",
		"the user name must not contain a colon":                                                   "用户名不能包含冒号",
		"the user name must not contain carriage return, line feed or NUL characters":              "用户名不能包含回车、换行或 NUL 字符",
		"the password must not contain carriage return, line feed or NUL characters":               "密码不能包含回车、换行或 NUL 字符",
		"the password contains a keyword that collides with fixed tunnel log fragments (log redaction would break state detection); use a different password": "密码包含与隧道日志冲突的关键字（会被日志脱敏破坏状态判断），请更换密码",
		"the port is out of range (must be 1 to 65535)":                                                                               "端口超出范围（必须是 1 到 65535）",
		"the port must be a decimal number (1 to 65535)":                                                                              "端口必须是十进制数字（1 到 65535）",
		"the length exceeds the limit (%d)":                                                                                           "长度超过上限（%d）",
		"the count exceeds the limit (%d)":                                                                                            "数量超过上限（%d）",
		"the server address must be in host:port form":                                                                                "服务器地址必须是 主机:端口 的形式",
		"the server address must be in host:port form without a scheme (do not write http:// or https://)":                            "服务器地址必须是 主机:端口 的形式，不能带协议头（不要写 http:// 或 https://）",
		"the server address must be in host:port form without a path":                                                                 "服务器地址必须是 主机:端口 的形式，不能带路径",
		"the server address must be in host:port form without a query string":                                                         "服务器地址必须是 主机:端口 的形式，不能带查询串",
		"the server address must be in host:port form without user info":                                                              "服务器地址必须是 主机:端口 的形式，不能带用户名密码",
		"the server address must be in host:port form without whitespace":                                                             "服务器地址必须是 主机:端口 的形式，不能包含空白字符",
		"the server address must be in host:port form; an IPv6 address must be written as [IPv6-address]:port":                        "服务器地址必须是 主机:端口 的形式，方括号形式的 IPv6 地址必须写成 [IPv6地址]:端口",
		"the server address must be in host:port form; the IPv6 address inside the brackets must not be empty":                        "服务器地址必须是 主机:端口 的形式，方括号内的 IPv6 地址不能为空",
		"the server address must be in host:port form; the brackets must be paired and enclose only the IPv6 address":                 "服务器地址必须是 主机:端口 的形式，方括号必须配对且只包住 IPv6 地址",
		"the server address must be in host:port form; the value inside the brackets must be an IPv6 address":                         "服务器地址必须是 主机:端口 的形式，方括号内必须是 IPv6 地址",
		"the server address must be in host:port form; the port is missing":                                                           "服务器地址必须是 主机:端口 的形式，缺少端口",
		"the server address must be in host:port form; an IPv6 address must be enclosed in brackets (e.g. [2001:db8::1]:49100)":       "服务器地址必须是 主机:端口 的形式，IPv6 地址必须用方括号括起来（例如 [2001:db8::1]:49100）",
		"the server address must be in host:port form; the host part must not be empty":                                               "服务器地址必须是 主机:端口 的形式，主机部分不能为空",
		"the server address must be in host:port form; the host name may only contain letters, digits, dots, hyphens and underscores": "服务器地址必须是 主机:端口 的形式，主机名只能包含字母、数字、点、连字符、下划线",

		"detecting the installation layout: cannot determine whether the unit file %s exists: %w": "判断安装形态：无法确认单元文件 %s 是否存在: %w",
		"detecting the installation layout: cannot get the user home directory: %w":               "判断安装形态：拿不到用户 home 目录: %w",
		"detecting the installation layout: cannot get the LOCALAPPDATA directory: %w":            "判断安装形态：拿不到 LOCALAPPDATA 目录: %w",
		"platform %s is not supported (supported: linux, darwin, windows)":                        "平台 %s 不受支持（支持 linux、darwin、windows）",

		"directory %s does not exist; refusing to save (the directory of the system-level configuration is provided by the system)": "目录 %s 不存在，拒绝保存（系统级配置的目录由系统提供）",
		"%s is a symbolic link; refusing to write":                                                             "%s 是符号链接，拒绝写入",
		"%s already exists and is not a regular file; refusing to overwrite":                                   "%s 已存在且不是普通文件，拒绝覆盖",
		"configuration written to %s, but syncing the directory failed: %w":                                    "配置已写入 %s，但目录落盘失败: %w",
		"configuration written to %s, but the post-save permission check failed (failed to stat the file: %w)": "配置已写入 %s，但保存后的权限核对失败（读取文件信息出错：%w）",
		"configuration written to %s, but the post-save permission check failed (actual mode: %s)":             "配置已写入 %s，但保存后的权限核对失败（实际：%s）",

		"invalid input JSON":                         "输入 JSON 不合法",
		"picking a free port: %w":                    "挑空闲端口: %w",
		"connection timed out":                       "连接超时",
		"connection failed without an error message": "连接失败，无错误信息",
		" (common causes: the SOCKS port is already taken by another tunnel, the server has reverse tunnels disabled, or this account is not allowed to register the port; try again later)": "（常见原因：SOCKS 端口已被其他隧道占用、服务器未启用反向隧道，或该账号无权注册此端口；可稍后重试）",
		"listener address is not *net.TCPAddr: %T": "监听地址类型不是 *net.TCPAddr: %T",

		"the entry is invalid":              "条目不合法",
		"%sentry %d is invalid: %s":         "%s第 %d 项不合法：%s",
		"%sone or more entries are invalid": "%s存在不合法的条目",
	})
}
