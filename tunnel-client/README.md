# Kailash Tunnel Client

English | [简体中文](README.zh.md)

The Kailash tunnel client is a small set of user-level programs that gives
kailash chrome slots a route back to your machine: a command-line program
(`kailash-tunnel-client`), an optional desktop tray app, and a bundled
`chisel` binary (a fork with a dial allow-list).

How it relates to kailash: when a test acquires a chrome slot on a kailash
server, the slot's remote Chrome has to open URLs such as
`http://127.0.0.1:<port>` that only exist on the tester's machine. The
tunnel client connects out to the kailash tunnel (chisel) server and
reverse-registers a SOCKS port on the kailash side. The remote Chrome is
configured with `socks5://<kailash-host>:<your-port>`, so every request
travels through the tunnel and is dialed from your machine.

Two ways to run it:

1. **Native install (recommended)** — download a per-platform package from
   GitHub Releases; installs per user, runs in the background after login,
   with an optional tray icon. Works on Linux, macOS and Windows.
2. **Docker Compose** — Linux only; see
   [Running in Docker](#running-in-docker).

By default the client only dials loopback targets (`127.0.0.0/8` and `::1`,
any port) — that covers kailash use-case URLs, which are always
`127.0.0.1:*`. Extra targets can be allow-listed explicitly (see
[Configuration](#configuration)).

## What you need

- A kailash deployment whose tunnel (chisel) server is enabled, and a
  kailash account. The same account works for the kailash API and the
  tunnel.
- A SOCKS port assigned to you. Every concurrently connected tunnel client
  needs its own port; two clients using one port collide (see
  [Troubleshooting](#troubleshooting)).

## Installing (native, recommended)

Releases are published on the GitHub Releases page of this repository
(`https://github.com/billgone/kailash/releases`). A full release contains:

| File | What it is |
|---|---|
| `kailash-tunnel-client-<version>-linux-amd64.tar.gz` / `...linux-arm64.tar.gz` | Linux, per-user install (recommended) |
| `kailash-tunnel-client_<version>_amd64.deb` / `..._arm64.deb` | Linux system package: CLI + chisel + systemd service |
| `kailash-tunnel-client-ui_<version>_amd64.deb` / `..._arm64.deb` | Linux system package: tray app (optional, needs the base package) |
| `kailash-tunnel-client-<version>-win-amd64.msi` / `...win-arm64.msi` | Windows installer (per user) |
| `kailash-tunnel-client-<version>-macos-amd64.dmg` / `...macos-arm64.dmg` | macOS app (amd64 = Intel, arm64 = Apple Silicon) |
| `SHA256SUMS.txt` | SHA-256 checksums for all files above |

`<version>` is the release version without a leading `v`, for example
`0.10.4`.

### Linux, per user (no root needed)

Unpack the archive and run the installer from inside the extracted
directory:

```bash
tar xzf kailash-tunnel-client-<version>-linux-<arch>.tar.gz
cd kailash-tunnel-client
./kailash-tunnel-client install --user
```

`<arch>` is `amd64` or `arm64`. The command copies the three programs into
`~/.local/` (`~/.local/bin/kailash-tunnel-client`, plus the tray app and
chisel under `~/.local/share/kailash-tunnel-client/`), writes the systemd
user unit and desktop entries, and registers the background service to
start when you log in. Inside a desktop session it also opens the tray's
configuration window.

Optional: to have the tunnel available from boot — before you log in —
explicitly opt in with:

```bash
kailash-tunnel-client install --user --linger
```

(`--linger` is Linux-only; some distributions do not allow a plain user to
enable it.)

### Linux, system-wide `.deb` (servers, optional)

The `.deb` packages exist for the "tunnel runs from boot, before any login"
case on servers. This is a system-level install and needs root:

```bash
sudo dpkg -i kailash-tunnel-client_<version>_<arch>.deb
```

The base package contains the CLI, chisel and a systemd system unit; it has
no GUI dependencies and runs as a dynamic system user. The tray UI package
(`kailash-tunnel-client-ui_<version>_<arch>.deb`) is optional, requires the
base package of the same version, and needs `libgtk-4-1 (>= 4.14)` —
Ubuntu 24.04 or Debian 13 and newer. On Debian 12, install the base package
only.

System-level configuration lives in `/etc/credstore/kailash-tunnel-client.env`
(root-owned, `0600`). After writing it, run `sudo systemctl restart
kailash-tunnel-client`. Controlling the system service (`configure`,
`start`, `stop`, `restart`) requires root.

### macOS

1. Download the DMG for your Mac (amd64 = Intel, arm64 = Apple Silicon),
   open it, and drag **Kailash Tunnel Client.app** into your home
   Applications folder (`~/Applications`).
2. The app is signed with an ad-hoc signature only (no Developer ID, no
   notarization), so Gatekeeper blocks the first launch. Either right-click
   the app in Finder and choose **Open**, or open **System Settings →
   Privacy & Security** and click **Open Anyway**.
3. Register the background service (no `sudo`):

   ```bash
   "$HOME/Applications/Kailash Tunnel Client.app/Contents/MacOS/kailash-tunnel-client" install --user
   ```

Two LaunchAgents are registered: the background tunnel and the tray app,
both started at login. Configuration:
`~/Library/Application Support/Kailash Tunnel Client/client.env`.
Logs: `~/Library/Logs/kailash-tunnel-client/client.log`.

### Windows

Download the MSI for your architecture (amd64 or arm64; Windows 10 and all
Windows 11 versions are supported) and double-click it. The installer runs
per user — no administrator prompt (UAC) — and the welcome page shows the
license text, which is also installed as `LICENSE` in the install
directory.

Files go to `%LOCALAPPDATA%\Programs\Kailash Tunnel Client\`; that
directory is added to your user `PATH` (terminals that were already open
need to be reopened to see it). The background tunnel is a per-user
scheduled task that starts at login; the tray app autostarts through a
registry `Run` entry.

Configuration: `%LOCALAPPDATA%\Kailash Tunnel Client\client.env`.
Logs: `%LOCALAPPDATA%\Kailash Tunnel Client\client.log`.

### After installing

Installing does not create a configuration file. On first start the
background program waits for a configuration (the tray icon shows red;
nothing restarts in a loop). Continue with
[Configuration](#configuration).

## Configuration

The native client reads a `client.env` file from the user's own
directories:

| Platform | Path |
|---|---|
| Linux (per user) | `~/.config/kailash-tunnel-client/client.env` |
| Linux (system `.deb`) | `/etc/credstore/kailash-tunnel-client.env` (root, `0600`) |
| macOS | `~/Library/Application Support/Kailash Tunnel Client/client.env` |
| Windows | `%LOCALAPPDATA%\Kailash Tunnel Client\client.env` |

Five keys, four required:

```text
# Tunnel server address, host:port (the chisel server control port).
KAILASH_TUNNEL_SERVER=<host:port>
KAILASH_CLIENT_USER=<your kailash user>
KAILASH_CLIENT_PASSWORD=<your kailash password>
# The SOCKS port registered on the kailash side; one port per tunnel client.
KAILASH_SOCKS_PORT=<1-65535>
# Optional: extra dial targets, comma-separated (see below).
KAILASH_EXTRA_DIAL_TARGETS=
```

File syntax: UTF-8 without BOM, one `KEY=VALUE` per line, lines starting
with `#` are comments. Values are taken literally — no quotes, no escape
sequences, no inline comments. Characters such as spaces, `#`, `\` or `=`
inside a password are kept as-is.

### Dial targets

By default the client only dials loopback addresses (`127.0.0.0/8` and
`::1`, any port). To let the remote Chrome reach a service on another
address of your machine (for example a LAN address), add entries to
`KAILASH_EXTRA_DIAL_TARGETS` as a comma-separated list, for example:

```text
KAILASH_EXTRA_DIAL_TARGETS=198.51.100.7,myhost.example.com
```

Each entry is one `--dial-allow` entry of the chisel fork (a host, an
address, or a `host:port` pair). The dial policy is fixed when the tunnel
starts; changing it requires a restart (see below).

### Applying changes

- Hand-edit `client.env`, then run `kailash-tunnel-client restart`. While
  the file differs from what the running tunnel uses, `status` reports
  `"restartPending": true`.
- The tray app's configuration window validates, saves and restarts for
  you.
- For scripts, use `configure --stdin`. It reads a JSON object from
  standard input (credentials go through stdin, never command-line
  arguments), validates, saves, and restarts the background program if it
  is running:

  ```bash
  kailash-tunnel-client configure --stdin <<'EOF'
  {"server": "tunnel.example.com:49100", "user": "alice",
   "password": "…", "socksPort": 11081, "extraDialTargets": []}
  EOF
  ```

- To validate a configuration and try it against the server **without
  saving or touching the running tunnel**, use `check --stdin`. It reads
  the same JSON and exits `0` (valid and reachable), `20` (invalid) or
  `24` (could not connect / authentication failed).

### Launch at login

The client starts itself at login on all three platforms (Windows:
scheduled task plus a registry `Run` value; macOS: two LaunchAgents;
Linux: the systemd user unit plus an XDG autostart entry). The
configuration window has a **Launch at login** switch for this, and the
CLI has a matching command:

```bash
kailash-tunnel-client autostart          # query: prints "on" or "off"
kailash-tunnel-client autostart off      # disable
kailash-tunnel-client autostart on       # enable
```

Toggling the switch changes the **next** login only — it never starts or
stops the tunnel that is currently running. Stopping the client
(`stop`, or the tray's stop) also disables launch at login; starting it
re-enables. Both actions drive the same underlying state, so the switch
always shows the real one. Reinstalling or upgrading preserves the
choice you made.

## Running in Docker

The Docker form is **Linux only**: the container uses `network_mode: host`
because the dialed targets are loopback addresses on your machine — inside
a bridge network `127.0.0.1` would be the container itself.

Write an env file with the same five keys as `client.env` (see
[Configuration](#configuration)), then:

```bash
# start (container name: kailash-tunnel-client)
docker compose -f tunnel-client/docker-compose.yml --env-file <your-env-file> up -d

# stop
docker compose -f tunnel-client/docker-compose.yml down

# logs — a line containing "Connected (Latency …)" means the tunnel is up
docker logs kailash-tunnel-client
```

The image is the same chisel fork the native packages bundle, published as
`ghcr.io/billgone/kailash-chisel`.

**Dial policy in Docker.** The container has the same default as the
native client: only loopback targets are allowed. The compose file sets

```text
CHISEL_DIAL_ALLOW="loopback${KAILASH_EXTRA_DIAL_TARGETS:+,$KAILASH_EXTRA_DIAL_TARGETS}"
```

so `CHISEL_DIAL_ALLOW` is just `loopback` unless you set
`KAILASH_EXTRA_DIAL_TARGETS` in your env file (comma-separated
`--dial-allow` entries). After changing it, run `up -d` again to recreate
the container.

## Notes for Windows

Three behaviors worth knowing:

1. **`kailash-tunnel-clientw.exe` is not a second program.** It is the same
   CLI compiled as a GUI-subsystem binary so that the scheduled task can
   start it without a console window flashing up. It exists for the task
   scheduler; you never need to run it yourself — use
   `kailash-tunnel-client.exe` in terminals.
2. **After a failed upgrade rolls back, the tunnel does not come back on
   its own.** Run `kailash-tunnel-client start`, or just wait for your next
   login (the task starts the tunnel at login).
3. **A manually copied old version breaks the upgrade.** The installer
   stops the running program before replacing files by calling the
   `prepare-upgrade` command on the installed CLI. If you copied an older
   version of the program onto the machine by hand, that copy does not know
   this command, the upgrade fails and rolls back. Before upgrading, stop
   the running copy (`kailash-tunnel-client stop`) or uninstall it, then
   run the new installer.

## Upgrading

Upgrades keep your configuration, and keep whether the tunnel was running
or stopped:

- **Linux (tar.gz)**: download the new archive, unpack it, and run
  `./kailash-tunnel-client install --user` again.
- **Linux (.deb)**: `sudo dpkg -i` the new base package (and UI package if
  installed).
- **macOS**: open the new DMG, drag the app onto `~/Applications`
  (replacing the old one), then run the `install --user` command once more.
- **Windows**: run the new MSI; it upgrades in place, still without an
  administrator prompt. A tunnel that was running before the upgrade is
  running again afterwards. If the upgrade fails and rolls back, see
  [Notes for Windows](#notes-for-windows).

Confirm the new version with `kailash-tunnel-client version`.

## Uninstalling

For native installs:

```bash
kailash-tunnel-client uninstall
```

This stops and disables the background service and removes the registered
program files. **Configuration and logs are kept.** Add `--purge` to
delete them as well.

Platform-specific extras:

- **Windows**: uninstall via **Settings → Apps → Installed apps →**
  **Kailash Tunnel Client** (this removes the MSI product). Configuration
  is kept; to remove everything by hand afterwards, delete the folder
  `%LOCALAPPDATA%\Kailash Tunnel Client\` (config, logs and run-state
  files).
- **macOS**: run the `uninstall` command, then delete
  `~/Applications/Kailash Tunnel Client.app` yourself.
- **Linux (.deb)**: `sudo apt remove kailash-tunnel-client kailash-tunnel-client-ui`
  keeps the configuration file; `sudo apt purge ...` removes configuration
  and logs too.

## Migrating from the Docker form

1. Stop the Docker form:
   `docker compose -f tunnel-client/docker-compose.yml down` (or stop
   whatever script you used to run it).
2. Copy the values from your compose env file into a native `client.env`
   (server address, user, password, SOCKS port; move any extra dial targets
   into `KAILASH_EXTRA_DIAL_TARGETS`).
3. Install the native form (see
   [Installing](#installing-native-recommended)).

Notes:

- `install` never stops a still-running `kailash-tunnel-client` container
  for you; if it detects one it prints a warning and the migration steps.
- Give each tunnel client its own SOCKS port.

## Language

The CLI, background diagnostics, and tray UI automatically follow the
system language (Chinese or English). Set `KAILASH_LANG=zh` or
`KAILASH_LANG=en` to override it, for example:

```bash
KAILASH_LANG=zh kailash-tunnel-client status
KAILASH_LANG=en kailash-tunnel-client status
```

The override applies to that process. Windows uses the user's preferred UI
language; macOS uses `AppleLocale` when launched without a locale (for
example from launchd); Linux uses `LC_ALL`, `LC_MESSAGES`, then `LANG`.
Installer buttons and the license text remain English — the MSI has a
single built-in UI language, and `.deb`/DMG installation has no wizard.

## Troubleshooting

**Check the current state.** `kailash-tunnel-client status` prints one
JSON object with the important fields: `configState` (is `client.env`
present and valid), `serviceState` (is the background program running),
`connectionState` (`connected` = the tunnel is up), `lastError`,
`deniedDials` and `restartPending`. Use `status --watch` to keep printing
on every change, and `kailash-tunnel-client logs` to print the recent log
lines.

**`lastError` says `server rejected the client configuration` (Chinese:
`服务器拒绝了配置`).** The tunnel server refused this client's registration
and deliberately does not tell the client why. The most common cause: the
SOCKS port is already registered by another tunnel client — every
concurrently connected client needs its own port. Pick a different port in
`client.env` and restart. `kailash-tunnel-client check --stdin` appends
common-cause hints to this error.

**Authentication failed.** `connectionState` is `disconnected` and
`lastError` says `认证失败` ("authentication failed") — check
`KAILASH_CLIENT_USER` / `KAILASH_CLIENT_PASSWORD` in `client.env`.

**No tray icon on GNOME.** On GNOME without the AppIndicator extension
there is no tray icon by design. Use the **Kailash Tunnel Client** entry
in the application grid — it opens the configuration window directly — or
drive the CLI. On KDE, Xfce and others the tray icon works normally.

**Where are the logs?**

| Install | Log file |
|---|---|
| Linux, per user | `~/.local/state/kailash-tunnel-client/client.log` |
| Linux, system `.deb` | `/var/log/kailash-tunnel-client/client.log` |
| macOS | `~/Library/Logs/kailash-tunnel-client/client.log` |
| Windows | `%LOCALAPPDATA%\Kailash Tunnel Client\client.log` |
| Windows installer (MSI hooks) | `%LOCALAPPDATA%\Kailash Tunnel Client\installer.log` |

## Verifying the tunnel end to end (optional)

`tunnel-client/tests/probe_loopback.py` proves the whole chain actually
works: it starts a local HTTP page containing a random marker, acquires a
chrome slot whose remote proxy points at your SOCKS port, drives the
remote Chrome over CDP to open `http://127.0.0.1:<port>` through the
tunnel, and asserts the marker. It then asserts that a non-loopback target is refused by the
dial policy (`deniedDials` increases, the tunnel stays connected), and that
an extra allow-listed target becomes reachable after reconfiguring.

Prerequisites:

- Python 3 with the `kailash-client` package (**0.10.x or newer**),
  `playwright` (with Chromium), and `requests` installed.
- A running tunnel server, and a kailash account that can complete the
  handshake with it.
- The `chrome` category enabled on the kailash server.
- A SOCKS port that is **not** already registered by a tunnel client
  running on this machine (one port per client; a collision surfaces as
  `server rejected the client configuration` (Chinese: `服务器拒绝了配置`),
  see [Troubleshooting](#troubleshooting)).
- **No installed tunnel client on this machine.** The probe drives its own
  temporary instance and refuses to run when a `kailash-tunnel-client`
  installation is detected.
- Credentials only through environment variables — never command-line
  arguments.

Usage:

```bash
python3 tunnel-client/tests/probe_loopback.py \
  --cli <path to the kailash-tunnel-client binary under test> \
  --chisel <path to the chisel binary> \
  [--server <host:port>]      # default: $KAILASH_TUNNEL_SERVER
  [--api-base <url>]          # default: $KAILASH_BASE_URL, or $KAILASH_HOST + $KAILASH_API_PORT
  [--socks-port <port>]       # default: $KAILASH_SOCKS_PORT
  [--timeout <seconds>]       # per-step wait cap; default 120
  [--work-dir <dir>]          # default: a new directory under the system temp dir
  [--extra-target-ip <ip>]    # non-loopback target for the deny/allow steps;
                              # default: auto-detected local LAN IP
  [--keep]                    # keep the working directory (diagnostics);
                              # default: deleted when done
```

Environment variables: `KAILASH_CLIENT_USER` and `KAILASH_CLIENT_PASSWORD`
are required; `KAILASH_TUNNEL_SERVER`, `KAILASH_SOCKS_PORT` and
`KAILASH_BASE_URL` (or `KAILASH_HOST` + `KAILASH_API_PORT`) are the
defaults for the matching flags.

Exit codes: `0` all seven steps passed; `1` the probe failed (step number,
awaited condition and the last observed state snapshot are printed to
stderr); `2` bad arguments.

## Building from source

On a Linux machine with Python 3.11 or newer (standard library only —
external tools are downloaded automatically):

```bash
python3 tunnel-client/build-packages.py
```

This builds the packages for all three platforms (six cross-compile
targets) in one go. `--linux`, `--macos`, `--windows` limit the platforms;
`--version` overrides the version string (by default it is read from
`.mvn/maven.config`). Build tools are supplied from the kailash repo's
`envtools` module: Go, nfpm, zapp, resvg and rsrc live at pinned,
SHA-256-verified fixed paths under `tools/` (provision them once with
`venv/bin/python env.py` in the kailash repo — the build script consumes
the fixed paths and fails fast with a pointer to `env.py` when one is
missing), while the chisel fork binaries for all six targets are
downloaded and verified by the build script itself against pinned
SHA-256 constants. Building the Linux packages additionally requires
`systemd-analyze` on the build machine (Debian and Ubuntu ship it as part
of systemd; in a container, install the `systemd` package). On a machine
without systemd, build only the other two platforms with `--windows` and
`--macos`.

The build has been verified on Debian 12 and Ubuntu 26.04 (the distro
GitHub-hosted runners use); other distributions are not promised. Minimal
container images ship neither `python3` nor `ca-certificates` — install
both when building inside one (real machines and CI runners already have
them).

Details: see [PACKAGING.md](PACKAGING.md).
