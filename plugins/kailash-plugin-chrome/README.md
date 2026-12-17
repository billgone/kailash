# kailash-plugin-chrome

The chrome plugin (category = `chrome`): one slot = one CDP browser context on a registered chrome instance (accessed through kailash's CDP relay; when the spec carries `proxyPort`, a per-context proxy is injected). resourceName = contextId (the ledger's source of truth), credentials = null (CDP has no credential semantics).

## SlotSpec.precreateResource behavior (this plugin)

**This switch does not apply**: the browser context is the slot's deliverable itself — acquire is already `Target.createBrowserContext` (without a context there is no slot), so there is no separate resource that could be "delivered first, materialized later", and no true/false choice exists. The driver fails fast with an explicit 400 on any non-null value (`INVALID_ARGUMENT`, since the 2026-08-27 SlotSpec base-class contract guard; pinned by test `ChromeSlotDriverTest`) — never silently ignored.

### spec field notes

The semantics of `proxyPort` (nullable — when non-null the driver composes `socks5://<tunnel-host>:<proxyPort>` and injects a per-context proxy through the relay; when null, direct connection) are documented in the sdk javadoc: `com.wxcount.kailash.plugin.chrome.ChromeSlotSpec` (kailash-plugin-chrome-sdk). This plugin's spec has no seed fields (provision throws `UnsupportedOperationException` on a non-null seed — a browser context accepts no initialization data). For common fields (`precreateResource` / `version` / `timeoutSeconds`) see the base class `com.wxcount.kailash.sdk.dto.SlotSpec`.
