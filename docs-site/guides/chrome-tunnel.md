---
tags: [guide]
---

# Chrome Tunnel

The browser runs on a shared server, but your app is on your laptop. What
happens to the test's `127.0.0.1` URL? A Chrome tunnel sends browser requests
through a client on your machine, so you can keep that local URL. Configure
the tunnel behind `proxyPort` below; [Chrome](../categories/chrome.md) covers
acquiring the slot and connecting to its CDP relay.

## The problem

Shared Chrome and the application under test may run on different machines.
When Chrome accesses `http://127.0.0.1:<port>`, that address refers to Chrome's
machine, not the developer's. The tunnel makes browser requests connect from
the developer's machine, so tests can keep their local URLs.

## How it works

Three pieces:

1. **A tunnel server** (chisel) lives in the kailash stack, authenticated,
   exposing a control port for clients.
2. **A tunnel client you run on your machine** connects out to that control
   port and *reverse-registers* a SOCKS5 port on the server side
   (`R:0.0.0.0:<port>:socks`). That SOCKS listener is reachable only inside
   the stack's docker network — chrome resolves the server by its service
   name (the driver's `kailash.plugin.chrome.tunnel-host`, default
   `kailash-tunnel`).
3. **Your chrome slot's `proxyPort`** points the browser context at it. When
   `proxyPort` is set, the driver creates the context with
   `proxyServer=socks5://<tunnel-host>:<proxyPort>`.

What matters is where the target connection opens: **the tunnel client connects
from your machine**. When Chrome opens `http://127.0.0.1:<port>`, the SOCKS proxy
passes the request to that client, which connects to your local dev server.
The test's local URL can stay unchanged.

## Setup: your port, your client

Pick **your own SOCKS port** on the tunnel server and keep it fixed,
configured once (conventionally `KAILASH_SOCKS_PORT` in your environment). The
tunnel client authenticates with the same username/password pair as your
kailash API account, reconnects on its own (the chisel client's built-in
retry), and runs either as a docker compose service or a native daemon — both
forms are set up once and then left running, like the server itself.

The one hard constraint: **the client must run with your machine's network
view** (`network_mode: host` in the compose form). SOCKS dialing happens on
the client side, so in a bridge container `127.0.0.1` is the *container* — the
browser's loopback navigations then all dial the wrong host and fail with
`ERR_SOCKS_CONNECTION_FAILED`.

## Installing the client

Download a package for your platform from the
[GitHub Releases](https://github.com/billgone/kailash/releases) page of the
kailash repository. Every release ships per-platform packages plus a
`SHA256SUMS.txt` (verify what you downloaded against it); `<version>` is the
release tag without the leading `v`, and `<arch>` is `amd64` or `arm64`.

- **Linux, per user (recommended).** Unpack the archive and run the
  installer from inside the extracted directory — it copies the programs
  into `~/.local/`, registers the background service to start at login,
  and (in a desktop session) opens the tray's configuration window:

  ```bash
  tar xzf kailash-tunnel-client-<version>-linux-<arch>.tar.gz
  cd kailash-tunnel-client
  ./kailash-tunnel-client install --user
  ```

- **Linux server, system-wide (tunnel from boot).**

  ```bash
  sudo dpkg -i kailash-tunnel-client_<version>_<arch>.deb
  ```

  Then write the configuration to `/etc/credstore/kailash-tunnel-client.env`
  (root-owned, `0600`) and run `sudo systemctl restart kailash-tunnel-client`.
  An optional `kailash-tunnel-client-ui_<version>_<arch>.deb` adds the tray
  app (needs `libgtk-4-1 (>= 4.14)`).

- **macOS.** Open the DMG for your Mac (`amd64` = Intel, `arm64` = Apple
  Silicon) and drag **Kailash Tunnel Client.app** into `~/Applications`.
  The app has an ad-hoc signature only, so Gatekeeper blocks the first
  launch: either right-click the app and choose **Open**, or open
  **System Settings → Privacy & Security** and click **Open Anyway**.
  Then register the background service:

  ```bash
  "$HOME/Applications/Kailash Tunnel Client.app/Contents/MacOS/kailash-tunnel-client" install --user
  ```

- **Windows.** Double-click the MSI for your architecture (Windows 10 and
  newer). It installs per user — no administrator prompt — puts the
  programs on your user `PATH`, and registers the background task and the
  tray autostart.

Then point the client at your tunnel server: fill `client.env` with the
five `KAILASH_*` keys (server address, user, password, your SOCKS port —
the format and per-platform paths are described in the tunnel-client
`README.md` in the repository). The tray app's configuration window or
`kailash-tunnel-client configure --stdin` both write it for you.

## Acquiring through the tunnel

Pass your SOCKS port as `proxyPort` in the chrome spec:

The Kailash API curl examples require `curl` and `jq`. Replace `<user>` and `<password>` with your Kailash account credentials. The token is valid for 12 hours; log in again after it expires.

```bash
TOKEN=$(curl -sS -X POST http://<your-host>:48080/api/auth/login \
  -H 'Content-Type: application/json' \
  -d '{"username":"<user>","password":"<password>"}' | jq -r .token)

curl -sS -H "Authorization: Bearer $TOKEN" -X POST http://<your-host>:48080/api/slots \
  -H 'Content-Type: application/json' \
  --data @- <<'JSON'
{"spec":{"category":"chrome","proxyPort":1080,
          "callerApp":"my-suite","callerRun":"run-001","timeoutSeconds":900}}
JSON
```

Connect over the relay as usual (see [Chrome](../categories/chrome.md)) and
navigate — this context's traffic, loopback included, exits through your
machine. Omitting `proxyPort` or setting it to `null` means no proxy is
configured; it does not enable direct access in the bundled isolated stack.

Behavior worth knowing:

- **Your port must be allowlisted.** The chrome instance declares a
  `proxy-port-allowlist` attribute — a JSON map of tenant ID to allowed ports
  (`"*"` is the key for tenantless/platform slots). Acquiring with a
  `proxyPort` your slot's tenant is not listed for — or on an instance without
  the attribute at all — fails with `400 kailash.slot.spec_field_invalid`
  (fail-closed). Ask the deployment admin to add your tenant and port.
- **Loopback is forced through the proxy.** Chrome has bypassed proxies for
  `localhost`/`127.0.0.1` by default since Chrome 72, so the driver sets
  `proxyBypassList="<-loopback>"` — the reversed rule — on the context.
  Without it your `127.0.0.1` pages would silently go direct and fail.
- **It fails closed.** If the tunnel is down, navigations error out — nothing
  silently falls back to a direct dial from the wrong host.
- **Configure the proxy through `spec.proxyPort`.** The relay intercepts
  client-side `Target.createBrowserContext`, so a CDP client cannot set a
  separate per-context proxy.

## Direct access requires an external network

If you don't want a tunnel, give Chrome an external network in a custom
deployment. The reference stack has only `internal: true` networking and no
control-plane service-name network, so:

- `proxyPort` omitted or `null` means **no proxy is configured**; external HTTP
  requests fail rather than falling back to a direct connection.
- Host-published services such as `http://127.0.0.1:48080` remain reachable when
  `proxyPort` is set, because the tunnel client dials them from the host's
  network view.
- A custom deployment that wants direct browser egress must explicitly attach
  Chrome to another network with external connectivity. Setting `proxyPort` to
  `null` alone does not create that route.

## What's next

Relay authentication, per-context isolation, and command rewriting are covered
on the [Chrome](../categories/chrome.md) page.
