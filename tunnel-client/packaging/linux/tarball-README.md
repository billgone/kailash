# Kailash Tunnel Client (Linux user install)

English | [简体中文](README.zh.md)

This archive contains the per-user distribution of the Kailash test-resource
tunnel client: the command line program, the tray application, and the
`chisel` binary the tunnel runs on. No root privileges are needed.

## Install

Unpack the archive, then run the installer from inside the extracted
directory:

    ./kailash-tunnel-client install --user

The command copies the three programs into `~/.local/`, writes the systemd
user unit and the two desktop entries, and registers the background service
to start when you log in. When run inside a desktop session it also starts
the tray application.

## First steps

After installing, "Kailash Tunnel Client" shows up in your application
list; the tray icon appears on the next login. The background service waits
for a configuration on first start — open the tray window and configure it
there, or drive the command line program directly:

    ~/.local/bin/kailash-tunnel-client --help

To have the tunnel available before you log in, opt in explicitly:

    ~/.local/bin/kailash-tunnel-client install --user --linger

## Uninstall

    ~/.local/bin/kailash-tunnel-client uninstall

Configuration and logs are kept across an uninstall; add `--purge` to
remove them as well.
