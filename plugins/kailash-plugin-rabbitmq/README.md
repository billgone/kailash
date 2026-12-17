# kailash-plugin-rabbitmq

The rabbitmq plugin (category = `rabbitmq`): a shared RabbitMQ instance + vhost isolation + a credential group sharing one AMQP user — the "random name + privilege-scoped credential group" paradigm (aligned with mysql/pg/es/minio). One slot = an empty vhost shell (`kg-<8hex>[-suffix]`) + the group's user credentials (granted full `.*` on every vhost in the group). Single 4.x instance, no version routing (`supportedVersions()` is empty).

## SlotSpec.precreateResource behavior (this plugin)

| Value | Behavior |
|---|---|
| Absent (null) | Creates the empty vhost shell (createVhost + createUser (new group) + grant full privileges) — the vhost entity is consumed by the app directly (usable as soon as the AMQP connection opens), so no "do not create yet" shape exists |
| Explicit `true` | Equivalent to absent (creates the empty vhost shell) |
| Explicit `false` | Not supported → `400 INVALID_ARGUMENT` (acquire always creates the empty vhost shell; no fallback, never silently ignored) |

### spec field notes

The semantics of `vhostName` (nullable vhost-name suffix — null/empty = purely random name) and `seed` (the exchange/queue/binding topology declared at provision) are documented in the sdk javadoc: `com.wxcount.kailash.plugin.rabbitmq.RabbitmqSlotSpec` (kailash-plugin-rabbitmq-sdk). For common fields (`precreateResource` / `requestedCredentials` / `timeoutSeconds`) see the base class `com.wxcount.kailash.sdk.dto.SlotSpec`.

### Seed and snapshot/restore semantics

- seed = a declarative topology list (`exchanges`/`queues`/`bindings`, three sections, declared one by one in fixed order, idempotent); **no messages are preloaded**.
- snapshot = a structure-level topology snapshot (custom exchanges/queues/bindings, with built-in `amq.*`/`""` filtered out; **no message bodies**).
- restore = first clear the current custom topology (queues → exchanges, bindings disappear along with them), then replay from the snapshot — "topology restoration" semantics.
- probeLogs returns an empty page (the RabbitMQ Management API has no log endpoint; use container logs for troubleshooting).

### Management-plane channel

The driver's management-plane operations are consolidated in the `RabbitmqAdmin` facade: vhost/user/privilege listing and deletion, topology listing, and health probing go through the official `com.rabbitmq:http-client`; exchange/queue/binding topology declaration goes over an AMQP connection (`RabbitmqTopologyApplier`, moved to AMQP on 2026-10-11 and split out of the driver on 2026-10-23 — provision and restore share this one declaration path and never go through the HTTP management plane).
