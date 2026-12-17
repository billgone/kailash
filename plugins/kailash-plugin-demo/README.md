# kailash-plugin-demo

The demo plugin (category = `demo`): an in-memory state machine with zero containers — it serves as a zero-container regression vehicle for the engine's generic lifecycle and as the reference template for third-party plugins (a minimal, correct demonstration of every `SlotDriver` SPI method). One slot = one piece of in-memory state (acquire records the spec to build the shell → provision fills in entries → snapshot/restore rolls back via deep copy → deprovision clears it).

## SlotSpec.precreateResource behavior (this plugin)

**This switch is not supported**: demo has no main resource entity semantics — the "resource" is just a few entries in the driver's memory, with no infra side effects, so there is no precreate-or-not choice. The driver fails fast on non-null values: both `true` and `false` get a 400 `INVALID_ARGUMENT` (only the absent `null` is accepted) — consistent with the chrome/demo rows of the SDK `SlotSpec` base-class support matrix, in the same family as redis's "non-null → 400".

### spec field notes

The semantics of `label` (a label) and `seed` (the entries provision fills in) are documented in the sdk javadoc: `com.wxcount.kailash.plugin.demo.DemoSlotSpec` (kailash-plugin-demo-sdk). For common fields (`precreateResource` / `version` / `timeoutSeconds`) see the base class `com.wxcount.kailash.sdk.dto.SlotSpec`.
