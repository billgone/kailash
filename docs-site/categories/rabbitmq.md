---
tags: [category]
---

# RabbitMQ

Give each messaging test its own virtual host (vhost), so tests don't need
to coordinate queue names. A `rabbitmq` slot creates a vhost named
`kg-<8hex>[-<suffix>]` with eight random hex characters, then creates or reuses
the credential group's AMQP user. The request grants `.*` on this vhost;
a shared group user retains access to its other authorized vhosts. Use a seed
to prepare exchanges, queues, and bindings together.

## Spec fields

Category-specific fields of `RabbitmqSlotSpec` (all JSON names as sent in the
acquire `spec` object):

| Field | Type | Required | Default | Meaning |
| --- | --- | --- | --- | --- |
| `vhostName` | string | no | `null` | vhost name suffix; the full name is `kg-<8hex>-<suffix>`. **`null`/empty means a purely random name** `kg-<8hex>` — the driver picks it for you. Non-empty values are whitelist-validated (`^[a-z][a-z0-9_-]{0,50}$`: lowercase start, then lowercase/digits/`_`/`-`, ≤51 chars — the `kg-<8hex>-` prefix already takes 12 characters); an invalid suffix is rejected with `400`. |
| `seed` | object | no | empty | Declarative topology (exchanges/queues/bindings) declared at provision; see [Seed fields](#seed-fields). |

The base spec fields apply as well: `callerApp`, `callerRun` and
`timeoutSeconds` are required everywhere; the optional engine-wide fields
`requestedCredentials`, `precreateResource` and `version` behave as described
in [Specs & Credentials](../concepts/specs-credentials.md). RabbitMQ notes on
those three:

- `requestedCredentials` — supported. Slots in one credential group share a
  single AMQP user (the group username you pass, or `ku_<8hex>` for a fresh
  group) and are pinned to one instance. The group user gets full `.*` on
  **every** vhost of the group — the permission boundary is the vhost, the
  credential boundary is the group.
- `precreateResource` — both `null` and `true` create an empty vhost.
  `false` is unsupported and returns `400`.
- `version` — the driver declares no version patterns (a single 4.x line, no
  version routing), so `version` must be `null`; any value is a `400`.

## Seed fields

List the exchanges, queues, and bindings you need in `RabbitmqSeedSpec`.
It prepares topology only, not messages. Your AMQP client still sends and
receives the test messages.

| Field | Type | Required | Default | Meaning |
| --- | --- | --- | --- | --- |
| `exchanges` | object[] | no | `[]` | Exchange declarations — declared first. |
| `queues` | object[] | no | `[]` | Queue declarations — declared second. |
| `bindings` | object[] | no | `[]` | Binding declarations (queue destinations only) — declared last, after the exchanges and queues they reference. |

Entry shapes:

`ExchangeDecl`:

| Field | Type | Required | Default | Meaning |
| --- | --- | --- | --- | --- |
| `name` | string | yes | — | Exchange name; blank is rejected with `400`. |
| `type` | string | yes | — | Exchange type: `direct`, `topic`, `fanout` or `headers`. Blank is rejected with `400`. |
| `durable` | boolean | yes — JSON required; the DTO currently uses primitive `boolean`, so omitting it returns `400` | — | Survive a broker restart. |
| `arguments` | object | no | `{}` | Optional extension arguments (e.g. `alternate-exchange` and other `x-` arguments). A `null` value is rejected with a key-bearing error. |

`QueueDecl`:

| Field | Type | Required | Default | Meaning |
| --- | --- | --- | --- | --- |
| `name` | string | yes | — | Queue name; blank is rejected with `400`. |
| `durable` | boolean | yes — JSON required; the DTO currently uses primitive `boolean`, so omitting it returns `400` | — | Survive a broker restart. |
| `exclusive` | boolean | yes — JSON required; the DTO currently uses primitive `boolean`, so omitting it returns `400` | — | Restrict to the declaring connection. |
| `autoDelete` | boolean | yes — JSON required; the DTO currently uses primitive `boolean`, so omitting it returns `400` | — | Delete when the last consumer unsubscribes. |
| `arguments` | object | no | `{}` | Optional extension arguments (e.g. `x-max-length`, `x-message-ttl`). A `null` value is rejected with a key-bearing error. |

`BindingDecl`:

| Field | Type | Required | Default | Meaning |
| --- | --- | --- | --- | --- |
| `source` | string | yes | — | Source exchange name; blank is rejected with `400`. |
| `destination` | string | yes | — | Destination **queue** name; blank is rejected with `400`. Exchange-to-exchange bindings are not supported. |
| `routingKey` | string | no | `""` | Routing key; `null` normalizes to the empty string (the fanout/headers semantics). |
| `arguments` | object | no | `{}` | Optional extension arguments (e.g. `x-match` for a headers exchange). A `null` value is rejected with a key-bearing error. |

Two behavior notes:

- Declarations are **idempotent** — re-declaring with identical parameters is
  a RabbitMQ no-op (the broker only errors when the parameters differ), so
  the driver adds no de-duplication of its own.
- Declarations run in `exchanges → queues → bindings` order. A first-party
  driver's bare acquire only creates the vhost and prepares user permissions.
  After the engine writes back and persists the real `resourceName`, credentials,
  and connection details, it calls provision separately to declare the topology
  and finalizes the slot as `PROVISIONED`.
- If a separate provision fails, the engine first attempts deprovision to remove
  the vhost and its topology. Successful cleanup removes the resources; failed
  cleanup may leave residue. Both cases mark the slot `FAILED`. A later release
  retries resource cleanup idempotently and removes the record. For a seed
  failure in an acquire request, the engine first deprovisions outside the
  transaction. Only after successful cleanup does a short transaction delete the
  slot row and clear the credential group. If deprovision fails, the slot and
  group rows remain for the sweeper.

## Credentials and connecting

The acquire response carries:

- `resourceName` — the vhost actually created, e.g. `kg-a1b2c3d4-demo`.
- `connection` — the structured connection: `scheme: amqp`, `host`/`port`,
  `vhost` (your vhost) and `managementUrl` (the instance's management API/UI
  base URL, e.g. `http://<your-host>:49672`). Read fields from here when
  your client cannot use a ready-made URL.
- `urls` — ready-made AMQP connection strings, computed fresh on every
  response, your vhost already carried as the path segment: `amqp` (no
  credentials) and `amqpAuth` (credentials in the URL userinfo):

  ```text
  amqp://ku_a1b2c3d4:<password>@<your-host>:45672/kg-a1b2c3d4-demo
  ```
- `credentials` — `username` + `password` of the group AMQP user
  (`ku_<8hex>` for a standalone slot, or your group username). This is never
  the instance admin account, and it carries **no user tags** — it cannot log
  into the management UI; `connection.managementUrl` is for browsing the
  topology as an administrator.
- `status`, `expiresAt` — the usual slot bookkeeping.

## Minimal example

This example acquires the vhost and prepares its topology in one call. Once
it returns `PROVISIONED`, you can start publishing:

The Kailash API curl examples require `curl` and `jq`. Replace `<user>` and `<password>` with your Kailash account credentials. The token is valid for 12 hours; log in again after it expires.

```bash
TOKEN=$(curl -sS -X POST http://<your-host>:48080/api/auth/login \
  -H 'Content-Type: application/json' \
  -d '{"username":"<user>","password":"<password>"}' | jq -r .token)

curl -sS -H "Authorization: Bearer $TOKEN" -X POST http://<your-host>:48080/api/slots \
  -H 'Content-Type: application/json' \
  --data @- <<'JSON'
{"spec":{"category":"rabbitmq","vhostName":"demo","callerApp":"my-suite","callerRun":"run-001","timeoutSeconds":900,
 "seed":{
   "exchanges":[{"name":"orders","type":"topic","durable":true}],
   "queues":[{"name":"orders-q","durable":true,"exclusive":false,"autoDelete":false}],
   "bindings":[{"source":"orders","destination":"orders-q","routingKey":"orders.#"}]}}}
JSON
```

Response `200` (values abbreviated):

```json
{
  "slotId": "slot-V1StGXR8-Z5jdHi6B-myT",
  "category": "rabbitmq",
  "resourceName": "kg-a1b2c3d4-demo",
  "connection": {
    "category": "rabbitmq", "scheme": "amqp",
    "host": "<your-host>", "port": 45672,
    "vhost": "kg-a1b2c3d4-demo", "managementUrl": "http://<your-host>:49672"
  },
  "urls": {
    "amqp": "amqp://<your-host>:45672/kg-a1b2c3d4-demo",
    "amqpAuth": "amqp://ku_a1b2c3d4:<password>@<your-host>:45672/kg-a1b2c3d4-demo"
  },
  "credentials": { "username": "ku_a1b2c3d4", "password": "..." },
  "status": "PROVISIONED",
  "expiresAt": "2027-01-01T12:15:00Z"
}
```

Point any AMQP 0-9-1 client at `urls.amqpAuth` — publish
to the `orders` exchange with a routing key under `orders.#` and it lands in
`orders-q`.

Release when done — the vhost (with all its topology and messages) is
deleted, and the last slot of a group also deletes the group user:

```bash
curl -sS -H "Authorization: Bearer $TOKEN" -X DELETE \
  'http://<your-host>:48080/api/slots/slot-V1StGXR8-Z5jdHi6B-myT'
```

## Notes

- **Snapshots capture structure, not data**: the custom exchanges, queues and
  bindings of the vhost with their arguments (built-in `amq.*` exchanges and
  the default exchange are excluded) — no message bodies, no users, no
  permissions. Restore first wipes the slot's current custom topology (queues
  first, then exchanges; bindings vanish with them, and queued messages are
  dropped), then replays the snapshot. Template distribution
  (acquire-with-snapshot) replays the same topology into a fresh vhost.
  Payloads are file-backed and survive kailash restarts. See
  [Snapshots](../concepts/snapshots.md).
- **Credential-group pinning**: a group physically exists on one instance, so
  all its slots land there; group capacity is one instance's capacity. The
  grant is per (vhost, user) pair, so a reused group accumulates each
  member's vhost into the shared user's permissions.
- **The logs probe returns an empty page** — the RabbitMQ Management API has
  no log endpoint; check the container logs instead. The stats probe reports
  the vhost's queue count and the total message count across them.
- **Capacity**: the per-instance vhost ceiling defaults to 50 (driver
  guardrail `kailash.plugin.rabbitmq.max-capacity`).
