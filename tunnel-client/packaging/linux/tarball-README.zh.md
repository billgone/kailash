# Kailash 隧道 Client（Linux 按用户安装）

[English](README.md) | 简体中文

这个压缩包是 Kailash 测试资源隧道 client 的按用户分发：命令行程序、托盘
程序，以及隧道所依赖的 `chisel` 二进制。无需 root 权限。

## 安装

解开压缩包，在解出来的目录里运行安装器：

    ./kailash-tunnel-client install --user

这条命令把三个程序拷进 `~/.local/`，写入 systemd user unit 和两个 desktop
entry，并注册登录时自动启动的后台服务。在桌面会话里运行时还会启动托盘
程序。

## 安装之后

装完后，应用列表里会出现「Kailash Tunnel Client」；托盘图标在下次登录时
出现。后台服务首次启动时会等一份配置——打开托盘窗口在那里配置，或直接用
命令行程序：

    ~/.local/bin/kailash-tunnel-client --help

想让隧道在你登录之前就可用，显式加 `--linger`：

    ~/.local/bin/kailash-tunnel-client install --user --linger

## 卸载

    ~/.local/bin/kailash-tunnel-client uninstall

配置和日志在卸载后保留；加 `--purge` 一并删除。
