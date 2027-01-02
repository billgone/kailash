# API Reference

Know what you want to do and just need the endpoint, fields, or permissions?
Use the tables below. For your first calls, try the [REST API examples](clients/rest-api.md).
The running instance's [OpenAPI](#the-openapi-spec) defines its current public
contract. Internal service endpoints are listed here too for deployment and
debugging, though they aren't part of public OpenAPI.

## Conventions

- **Base URL** — the examples on this site use `http://<your-host>:48080`;
  substitute your instance's host and API port.
- **Authentication** — except for login, `/api/*` requests require authentication.
  Call `POST /api/auth/login` with username and password, then send the returned
  token as `Authorization: Bearer <token>` on each protected request. Tokens are
  valid for 12 hours by default; after expiry, log in again. A `401` does not
  trigger automatic re-login or replay the request. HTTP Basic is disabled by
  default; set `KAILASH_AUTH_BASIC_ENABLED=true` only to verify the Basic channel
  itself. `POST /api/auth/login`, `/v3/api-docs`, and `/actuator/health` permit
  anonymous access. `/actuator/metrics` and `/actuator/prometheus` require ROOT;
  USER and AGENT receive 403. See [Auth & Ownership](concepts/auth-ownership.md).
- **Roles** — `ROOT` is the administrator role; "any user" below means `ROOT` or
  `USER`. `AGENT` is a service account for data-plane processes, not a human slot
  consumer; its allowlist is `/api/internal/dataplane/**`, read-only
  `GET /api/categories` and its subpaths, and `/api/auth/**`. Every other
  `/api/*` path is denied with 403 — including `GET /api/slots` and
  `GET /api/users/me`. Slot and snapshot endpoints are also gated by **ownership**:
  a non-ROOT caller can only touch resources it acquired.
- **Errors** — failures return a JSON body with `code`, `message`,
  `messageKey` and `args`. The `code` is stable and greppable, shaped
  `PREFIX-NNNN` (for example `SLOT-1017`); the full list is
  [below](#error-codes). Bean-validation failures (a missing required field in
  the request body) surface as `400` with message key
  `wxcount.validation.failed`. Unknown request-body fields (a typo'd key, or a
  field placed at the wrong level — e.g. `idempotencyKey` inside `spec`
  instead of at the top level of the acquire request) are rejected with
  `400 SYS-3007`; they used to be silently ignored, which made a mistyped
  `idempotencyKey` look accepted while doing nothing. The `400` message names
  the offending field; the MCP surface names it in the tool-error message the
  same way.
- **Request bodies** — a request with a body must send `Content-Length`. A body
  sent with `Transfer-Encoding: chunked` is rejected before the handler runs with
  `411` (`SYS-3007`, message `Content-Length header is required; chunked request
  bodies are not supported`). The per-request cap is **69 MiB** (seeds:
  [Seeds & Snapshots](guides/seeds-and-snapshots.md)); a declared `Content-Length`
  above it returns `413`. Bodies far above the cap may surface as a connection
  reset rather than the `413` response.
- **Transitional states** — an endpoint answered with `409 SLOT-1017`
  (`SLOT_TRANSITIONAL`) means another operation's driver I/O is in flight on
  the same slot; the
  semantics are *retry later* and it heals by itself. See
  [Slots & Lifecycle](concepts/slots-lifecycle.md#why-you-sometimes-get-409-slot_transitional).

## Slots

Acquire takes an `AcquireRequest`. Fill the required polymorphic `spec`, whose
`category` selects the resource type, then add optional top-level fields as needed:

- `snapshotId`: prepare a new slot from a snapshot.
- `whenFull`: defaults to `FAIL_FAST`; use `WAIT` to wait for capacity.
- `clientId`: up to 128 printable ASCII characters; longer values, control
  characters, or non-ASCII characters return 400. New acquires in the same tenant
  and category try to reuse that client's previous instance. Give runners sharing
  an account different ids to keep their preferences separate. This field does
  not grant permissions; copying another client's id only affects same-tenant
  placement preference.
- `idempotencyKey`: identifies retries of one acquisition, using 1–128 printable
  ASCII characters. Empty, overlong, or invalid values return `400`. While the
  bound slot is valid, the same key and unchanged `spec` return that slot. Release
  or reclamation frees the key. It also binds the original `snapshotId`, so changing
  either the spec or snapshot and reusing the key returns `400`. See
  [Idempotent acquire](concepts/slots-lifecycle.md#idempotent-acquire).

| Method | Path | Who | What |
| --- | --- | --- | --- |
| `POST` | `/api/slots` | any user | Acquire a slot; body carries the spec (and optional `snapshotId`/`whenFull`/`clientId`/`idempotencyKey`). The caller becomes the slot's owner. |
| `GET` | `/api/slots` | any user | Paged slot list, scoped to your own slots (ROOT sees all). Filters: `category`, `status`, `ownerUsername`, `callerApp`, `callerRun` (comma-separated, OR within a group), `q` (case-insensitive contains), `page` (0-based), `size` (default 20, max 100 — out of range is a 400), `sort` (default `createdAt,desc`, whitelisted fields). |
| `DELETE` | `/api/slots/{slotId}` | owner or ROOT | Release the slot and delete its row. For a pooled PostgreSQL slot, the response waits until the old role is `NOLOGIN`, schema privileges are revoked, and all backends for that role are terminated; dropping the schema/role and rebuilding the empty resource happens asynchronously. Non-pooled resources are deprovisioned synchronously. There is no row-only path. |
| `POST` | `/api/slots/{slotId}/provision` | owner or ROOT | Apply the seed from the request body, driving the slot to `PROVISIONED`. |
| `POST` | `/api/slots/{slotId}/snapshot` | owner or ROOT | Snapshot the slot's data; returns the new snapshot object. Optional body: `autoDeleteOnRelease` (default `true` — the snapshot is deleted automatically when the slot is released, by either an explicit release or the slot-TTL sweeper; pass `false` to keep it as a long-lived template). |

Every slot response (the acquire response and every list row) carries the
connection payload alongside the usual bookkeeping:

- `connection` — the structured connection facts, a polymorphic object keyed
  by its own `category` discriminator field (one shape per category:
  PostgreSQL adds `database`/`searchPath`, mysql `database`, rabbitmq
  `vhost`/`managementUrl`, redis `db`/`channelPrefix`, hatchet
  `managementUrl` with a scheme-less bare address, chrome `path`, ...).
  Read fields from here when your client cannot use a ready-made URL — never
  parse the URL strings.
- `urls` — ready-made connection strings computed from `connection` +
  `credentials` on every response (never persisted). Plain keys carry no
  credentials; the same key with an `Auth` suffix carries them (e.g.
  PostgreSQL `jdbc`/`jdbcAuth`, redis `redis`/`redisAuth`), in the shape the
  client protocol expects (userinfo or query). Key sets are category-owned —
  the per-key table lives on each [category page](categories/postgresql.md).
- `credentials` — the slot's own account, never the instance admin.

The same responses also carry three read-only placement fields: `tenantId`
(the owning tenant; `null` for platform-level ROOT acquires and pre-existing
rows), `site` (the site of the instance the slot landed on; `null` for
provider-pool deliveries), and `provider` (`true` = the slot was served by
the shared provider pool — you can tell when you are running on fallback
capacity). The same fields appear on the embedded `instance` descriptor. See
[Instances & Placement](concepts/instances-placement.md).

The acquire-side spec fields that every category shares — `timeoutSeconds`
(required), `callerApp`, `callerRun` (both required), plus the optional
`requestedCredentials` / `precreateResource` / `version` — are described in
[Specs & Credentials](concepts/specs-credentials.md); per-category fields are
under [Categories](categories/postgresql.md). PostgreSQL also accepts the
optional `pool` object: `pool.empty=null` (or an empty `pool` object) follows the
server and agent switches, `true` requires the empty pool, and `false` forces
the synchronous non-pooled path. Omitting `pool` uses the non-pooled path. See
[PostgreSQL](categories/postgresql.md#empty-resource-pool) for eligibility,
prewarming and capacity rules.

## Slot observability

Read-only probes, implemented by the driver against the live resource.

| Method | Path | Who | What |
| --- | --- | --- | --- |
| `GET` | `/api/slots/{slotId}/health` | owner or ROOT | Run the driver's health probe against the slot's resource. |
| `GET` | `/api/slots/{slotId}/logs` | owner or ROOT | Paged log retrieval with an optional `query` keyword filter. `page` (0-based), `size` (default 50, max 200 — out of range is a 400). |
| `GET` | `/api/slots/{slotId}/stats` | owner or ROOT | Resource-specific data statistics. |
| `GET` | `/api/slots/{slotId}/history` | owner or ROOT | The slot's audit trail: every recorded event, `occurredAt` ascending, not paginated. |

## Slot usage data

Use samples or hourly data to inspect resource volume, and summary to inspect
a user's acquisitions and holding time. Background sampling runs every five
minutes by default, retains 30 days, and builds hourly aggregates. Records
belong to the slot holder (`owner` is a userId), so history remains queryable
after release. USER sees only its own records; ROOT can query all or filter
by `owner`.

| Method | Path | Who | What |
| --- | --- | --- | --- |
| `GET` | `/api/slot-stats/samples` | any user | Paged raw sampling rows (5-minute cadence, 30-day default retention), scoped to your own slots (ROOT sees all). Filters: `slotId` (exact), `category` (comma-separated, OR within a group), `from`/`to` (ISO-8601 on `sampledAt`, inclusive; `from > to` is a 400), `page` (0-based), `size` (default 20, max 100 — out of range is a 400), `sort` (default `sampledAt,desc`, whitelisted fields), `owner` (ROOT only). Sentinel values mean probe failure, not data: `docCount = -1` and `sizeBytes = "unknown"` — display them as unknown, never as 0/empty. |
| `GET` | `/api/slot-stats/hourly` | any user | Paged hourly rollup rows (aggregated by hour × owner × tenant × agent × category — no `slotId` dimension), scoped to your own slots (ROOT sees all). Filters: `category` (comma-separated), `from`/`to` (ISO-8601 on `hourBucket`, inclusive; `from > to` is a 400), `page`/`size` as above, `sort` (default `hourBucket,desc`), `owner` (ROOT only). `docCountLastSum`/`docCountMax` are `null` when the group has no valid sample (all probes failed) — that is unknown, not zero. |
| `GET` | `/api/usage/summary` | any user | Per-user usage summary (six slot metrics + snapshot count/bytes + the newest hourly data volume). USER gets exactly one row (self); ROOT gets a paged row per user with an `owner` (userId) filter. `from`/`to` only window the six metrics (audit-based); snapshot count/bytes are the current stock and `latestHour` is the newest rollup row — neither is window-limited. `page` (0-based), `size` (default 20, max 100). |

The six audit-based metrics in `/api/usage/summary` are not live slot-probe results:

| Field | Meaning |
| --- | --- |
| `acquireCount` | Successful acquisitions. |
| `acquireFailureCount` | Failed acquisitions. |
| `releaseCount` | RELEASE events, including failures and sweeper reclamation. |
| `avgLifetimeMs` | Average holding time in milliseconds. |
| `maxLifetimeMs` | Longest holding time in milliseconds. |
| `totalLifetimeMs` | Total holding time in milliseconds. |

The three lifetime metrics include only `RELEASE` / `SUCCESS` events with a
non-null `slotLifetimeMs`; they are 0 when there are no samples. These six metrics
use the `from`/`to` window; current snapshot totals and `latestHour` do not.

## Snapshots

For per-test resets, keep the default `autoDeleteOnRelease: true`: release or
expiry reclamation deletes the snapshot with its source slot. To reuse it in a
later run, set `false`. That template has no TTL and needs explicit deletion by
its owner or ROOT. See [Snapshots](concepts/snapshots.md). Foreign and unknown
snapshots return the same 404, without revealing whether the snapshot exists.

| Method | Path | Who | What |
| --- | --- | --- | --- |
| `GET` | `/api/snapshots` | any user | Paged snapshot list, scoped to your own snapshots. Filters: `slotId` (exact), `q`, `page`/`size`/`sort` as above. |
| `POST` | `/api/snapshots/{snapshotId}/restore` | owner or ROOT | Restore snapshot contents into the **source slot's** resource namespace. Whether structures are kept or rebuilt depends on the category; PostgreSQL's data-level restore rules do not apply to all categories. The slot must still exist. To stamp a **new** slot from a snapshot, do not use this — acquire with `snapshotId` instead (see [Snapshots](concepts/snapshots.md)). Dispatched as two ordered instructions (admin step, then slot step), each with its own 1800s default budget — the nominal wait budgets of the two instructions total 3600s, in practice close to one step (see [Snapshots](concepts/snapshots.md#restore-timeout-budget)). |
| `DELETE` | `/api/snapshots/{snapshotId}` | owner or ROOT | Delete the snapshot (payload included). |

## Categories

Category discovery is open to every user; the enable/disable hot switch is
ROOT-only ([Instances & Enablement](administration/instances-and-enablement.md#category-enablement-the-hot-switch)).
Disabled categories remain visible and their instances keep registering —
`enabled` only gates acquire.

| Method | Path | Who | What |
| --- | --- | --- | --- |
| `GET` | `/api/categories` | any user | List all categories with `enabled`, `supportedVersions` (aggregated from the registered instances' reported version lists), `sdkVersion` and instance health counts. **Multi-tenant scope**: `instanceCount`/`healthyCount`/`totalCapacity` count the instances *you can see* (USER: own tenant; ROOT and tenant-less AGENT accounts: all). `totalUsed` stays a global slot count across tenants. |
| `GET` | `/api/categories/{category}` | any user | One category's detail: runtime state plus spec/seed field introspection. The detail also carries `gaugeFields` — a self-describing list (`name` + `description`) of the instance-level numeric metric keys this category's probes report (PG, for example, reports `connections`/`connections_limit`); categories without gauge collection return an empty list. Unknown category → 404. |
| `POST` | `/api/categories/{category}/enable` | ROOT | Flip `enabled` to true. Idempotent; unknown category → 404 (`SLOT-1009`). |
| `POST` | `/api/categories/{category}/disable` | ROOT | Flip `enabled` to false. Idempotent; unknown → 404; active slots → 409 (`SLOT-1002`). |

## PostgreSQL empty-pool administration

These endpoints expose the PostgreSQL empty resource pool described in
[PostgreSQL](categories/postgresql.md#empty-resource-pool). Both are ROOT-only;
USER and AGENT accounts receive 403. The list contains no schema name, role
name, password or connection address.

| Method | Path | Who | What |
| --- | --- | --- | --- |
| `GET` | `/api/admin/pg-pool/resources` | ROOT | List one entry per PostgreSQL instance: `instanceName`, leased-slot `capacity`, independent `poolCapacity`, `stateCounts`, `oldestWaitSeconds` and the sanitized `lastError`. |
| `POST` | `/api/admin/pg-pool/resources/{id}/discard` | ROOT | Mark a pool resource for permanent discard after an administrator determines that it cannot recover. The call marks it `DISCARDING`; physical cleanup is asynchronous. Unknown resource id → 404. |

`stateCounts` is keyed by resource state (`PREPARING`, `READY`, `IN_USE`,
`REVOKING`, `RECYCLING`, `DISABLED`, `DISCARDING`). `oldestWaitSeconds` covers
`PREPARING`, `REVOKING`, `RECYCLING` and `DISCARDING`; it is `null` when no
resource is waiting. `lastError` is a sanitized failure summary, not SQL text
or credentials.

## Agent Metrics

Manual control over the agent metrics forwarding described in
[Metrics & Monitoring](administration/metrics.md#manual-refresh-post-apiagent-metricsrefresh).

| Method | Path | Who | What |
| --- | --- | --- | --- |
| `POST` | `/api/agent-metrics/refresh` | ROOT | Pull every connected remote agent's metrics snapshot now. One result per agent (`success`, `failed`, or `skipped`); optional `agentId` query parameter narrows it to one agent. |

## Instances

Instances reach the pool through the owning agent's declarative `agent.yml`
report ([Instances & Enablement](administration/instances-and-enablement.md))
— there is no registration REST surface. Listed credentials are redacted.

| Method | Path | Who | What |
| --- | --- | --- | --- |
| `GET` | `/api/categories/{category}/instances` | any user | List the category's registered instances with live `healthy` and `activeSlots` counts. `activeSlots` is the leased-slot count: slots without a pool resource plus non-`READY` PostgreSQL pool resources; `READY` pool resources do not consume instance capacity, and other categories never read the PostgreSQL pool table. **Multi-tenant scope**: a USER sees only own-tenant instances; ROOT and tenant-less AGENT accounts (platform infrastructure) see all; AGENT accounts with a tenant see their own tenant's. Each entry carries `agentId` (owning agent account), plus the read-only `tenantId`/`site` ownership fields. Each entry also carries three read-only probe fields: `lastProbedAt` (the latest probe or health-state update time; a disconnect updates it to the disconnect time when the instance changes from healthy to unhealthy, while an already-unhealthy instance may keep its previous time. It is not an independent gauges collection timestamp; read it with `healthy` and `lastProbeDetail`), `lastProbeDetail` (probe detail text, three shapes: probe success = the driver's probe context, e.g. `SELECT 1 ok`; instance probe failure = the driver's real failure reason, e.g. `SELECT 1 failed: Connection refused ...`; agent disconnect = the `agent down` marker carrying the close reason from an ordinary disconnect, so an offline instance's disconnect cause is visible right here. This is not the registration-rejection path: that path uses the `agent.register` error response and the agent's WARN log for the reason, while its close reason is only `register rejected`), and `gauges` (the most recently collected numeric metrics, e.g. PG's `connections`/`connections_limit`; `null` when no metrics are collected or the latest collection failed. An agent disconnect preserves old values, and there is no separate gauges collection timestamp). These three are filled only on this list endpoint — slot responses never carry probe-time data. Instance registration/deregistration REST endpoints are retired — instances are declared in the owning agent's `agent.yml` and reach the control plane through the agent's register channel (full-replacement semantics). |

## Auth

Token exchange for the Bearer channel. The full authentication model — Bearer
by default, the optional Basic channel, and the `?token=` fallback — is in
[Auth & Ownership](concepts/auth-ownership.md).

Authentication filters return `401` with `WWW-Authenticate: Bearer realm="kailash"` and `X-Kailash-Auth-Mode: local` or `external`. When the local Basic channel is explicitly enabled, the challenge lists both schemes: `Basic realm="kailash", Bearer realm="kailash"`. Clients should use `X-Kailash-Auth-Mode`, not the challenge scheme, to choose the login flow.

CDP clients unable to set headers may use `?token=<bearer>` on
the `/api/slots/{slotId}/cdp` WebSocket upgrade and
`/api/slots/{slotId}/cdp/json/version|list` discovery endpoints. Other
authenticated REST endpoints require `Authorization`.

### CDP WebSocket handshake

`GET /api/slots/{slotId}/cdp` accepts one active relay bridge per occupied
connection slot. `kailash.cdp-relay.max-connections-per-slot` defaults to **4**
and must be at least 1. The limit counts both completed bridges and handshakes
that have passed authentication and ownership checks but have not finished
connecting. A rejected handshake does not consume capacity; closing a bridge or
failing to establish its upstream releases the capacity for a later handshake.

| HTTP status | Meaning |
| --- | --- |
| `405` | The handshake method is not `GET`. |
| `400` | `Upgrade` is not a single `websocket` value (protocol lists such as `h2c, websocket` are rejected), `Connection` is not exactly `Upgrade` or `upgrade` (mixed case and lists are rejected), or `Sec-WebSocket-Key` is not valid base64 encoding exactly 16 bytes. |
| `426` | `Sec-WebSocket-Version` is missing or not `13`; the response includes `Sec-WebSocket-Version: 13`. |
| `429` | The slot has reached `kailash.cdp-relay.max-connections-per-slot`. Close an existing bridge before reconnecting. |

These checks run before a connection slot is reserved.

### CDP HTTP discovery

Chrome's stock HTTP discovery paths, mirrored on the relay per slot
(`CdpDiscoveryController`) — same authentication and slot-ownership checks as
the WebSocket handshake, plus the `?token=` fallback noted above:

| Method | Path | Who | What |
| --- | --- | --- | --- |
| `GET` | `/api/slots/{slotId}/cdp/json/version` | owner or ROOT | Forwards the upstream chrome `/json/version`; the `webSocketDebuggerUrl` value is rewritten to the relay's browser-level bridge address (derived from the request `Host` header — the internal chrome address is never leaked). Upstream failure → 502. |
| `GET` | `/api/slots/{slotId}/cdp/json/list` | owner or ROOT | Runs a transient `Target.getTargets`, filters to the slot's browser context and renders a chrome-compatible list; both `url` and `webSocketDebuggerUrl` point at the relay's proxied page-level addresses. Upstream failure → 502. |

| Method | Path | Who | What |
| --- | --- | --- | --- |
| `POST` | `/api/auth/login` | anonymous | Validate credentials and return a Bearer token. The token TTL defaults to 12h (`kailash.auth.token-ttl`). Rate-limited: 5 failed attempts lock that IP + username pair for 5 minutes; failures on the optional Basic channel count into the same window. |
| `POST` | `/api/auth/logout` | authenticated | Revoke the Bearer token used for this request (idempotent). A request without a Bearer token → 400. |

## MCP

kailash embeds an MCP (Model Context Protocol) server on the streamable-HTTP
transport, registered as a plain servlet at `/api/mcp`
(`McpServerConfiguration`). It exposes common REST resource operations as MCP
tools, not every REST endpoint. Calls are stateless and authenticated per request;
the full client guide is
[MCP Server](guides/mcp-server.md).

| Method | Path | Who | What |
| --- | --- | --- | --- |
| `POST` | `/api/mcp` | any user | MCP JSON-RPC over streamable HTTP. Authenticates with a Bearer token from `POST /api/auth/login` (the auth filter covers the path; AGENT allowlist accounts are denied like every other non-dataplane `/api/*` path) and every tool runs as the calling user — ownership rules apply. Requires `Accept: application/json, text/event-stream`. Stateless: no `Mcp-Session-Id` is issued or validated. |
| `GET` / `DELETE` | `/api/mcp` | any user | Answer `405` — the server never pushes server-initiated messages and keeps no session to close. |

## Data-plane internal endpoints

These endpoints are internal service-to-service contracts annotated with
`@Hidden`: they are **not** included in the public OpenAPI document or the six
generated language clients. They still require authentication under `/api/*`.
There are two families: the CDP relay handshake/alive pair consumed by the
standalone relay (and by the agent's embedded relay), and the data-plane
agent's reverse JSON-RPC WebSocket consumed by a `kailash-agent` process (see
the agent channel section below;
[Compose stack reference](administration/compose-stack.md#byoc-agent-profile-byoc) covers the
deployment side).

### CDP relay

| Method | Path | Who | What |
| --- | --- | --- | --- |
| `POST` | `/api/internal/dataplane/cdp-relay/authorize` | authenticated | Authorize one CDP connection and return its slot view plus the authenticated principal. The relay forwards the end user's credentials; normal slot ownership and state checks still apply. |
| `POST` | `/api/internal/dataplane/cdp-relay/alive` | AGENT or ROOT | Given a list of slot ids, return the subset that still exists and is not in a transitional state. Used by the relay to close bridges after release. |

### Agent channel { #byoc-agent }

An agent process authenticates with its dedicated AGENT service account (one
account per agent — `agentId` equals the username; an embedded agent has no
account, registering in-process instead) over a single reverse JSON-RPC
WebSocket at `/api/internal/dataplane/agent-ws` (Bearer handshake;
AGENT or ROOT only). Registration is a full declared-inventory reconciliation
sent as the `agent.register` JSON-RPC request on that channel: instances absent
from the payload are retired, and admin credentials never leave the agent (the
control plane stores no instance credentials at all). The request carries
`agentVersion`; a successful response carries `engineVersion` and
`heartbeatIntervalSeconds`. The agent waits for that response before it reports
itself registered and starts heartbeat/results reporting. If registration is
rejected, the engine returns an error response containing `httpStatus`,
`messageKey` and `message`, then closes the connection after about 5 seconds;
the agent keeps running, reports only `DOWN` on its health endpoint, and records
the reason in a WARN log. A version check rejects an agent newer than the
engine with `409 AGENT-1006` (`kailash.agent.version_incompatible`); an older or
equal agent is allowed, with an INFO log on each side when the versions differ.
Agent liveness is the connection itself — a disconnect marks the agent DOWN
and its instances unhealthy;
`agent.heartbeat` notifies carry per-instance health only. The engine
dispatches driver operations to the agent over the same channel and pushes the
snapshot-reconciliation ref list via the `agent.reconcileSnapshots` invoke.
There are no agent REST endpoints — the former register / heartbeat / poll /
result / snapshots HTTP surface was removed with the reverse JSON-RPC rework
(`kailash-agent` consumes the WebSocket exclusively).

## Users

User management is ROOT-only; the `/me` endpoints are for the caller's own
account. Password hashes never leave the API.

| Method | Path | Who | What |
| --- | --- | --- | --- |
| `POST` | `/api/users` | ROOT | Create a user (`role` is `ROOT`, `USER` or `AGENT`, case-insensitive). AGENT is for data-plane service accounts. |
| `GET` | `/api/users` | ROOT | List all users. |
| `DELETE` | `/api/users/{id}` | ROOT | Delete a user. User still owns active slots → 409 (`AUTH-1007`); still owns snapshots → 409 (`AUTH-1012`). |
| `PATCH` | `/api/users/{id}/password` | ROOT | Reset any user's password; no old-password check. |
| `GET` | `/api/users/me` | USER / ROOT | The caller's own profile (id, username, nickName, role). AGENT is rejected with 403. |
| `PATCH` | `/api/users/me` | any user | Change own username and/or nickName (at least one field; role is not self-serviceable). |
| `PATCH` | `/api/users/me/password` | any user | Change own password; the old password is verified. |

## Tenants

Tenant configuration is ROOT-only. A tenant groups users and instances for
placement (see [Instances & Placement](concepts/instances-placement.md) for
how `sitePriority`/`providerFallback`/`providerSlotQuota` steer the
placement pipeline); where a caller's tenant comes from is described in
[Auth & Ownership](concepts/auth-ownership.md#tenants). Policy changes are
audited (`TENANT_POLICY_CHANGE`).

| Method | Path | Who | What |
| --- | --- | --- | --- |
| `GET` | `/api/tenants` | ROOT | List all registered tenants with their policy. |
| `POST` | `/api/tenants` | ROOT | Register a tenant: `tenantId` (required, ≤ 64 chars) plus optional `sitePriority` (ordered site list), `providerFallback` (`ENABLED`/`DISABLED`), `providerSlotQuota` (active provider-pool slot ceiling; `null` = unlimited). Duplicate id → 409 (`KAILASH-4005`); negative quota / blank or duplicated `sitePriority` entries → 400. |
| `PUT` | `/api/tenants/{tenantId}` | ROOT | Replace the policy of a registered tenant (whole-object update; unknown tenant → 404 `KAILASH-4002`). Same validation as `POST`; the change is audited with the previous values. |

## Audit

Audit endpoints are ROOT-only, except single-slot history which the slot's
owner may also read. What gets recorded and retention rules are in
[Meta & Snapshot Stores](administration/meta-and-snapshot-stores.md).

| Method | Path | Who | What |
| --- | --- | --- | --- |
| `GET` | `/api/audit/events` | ROOT | Paged audit-event query. Filters: `slotId`, `callerApp`, `callerRun`, `category`, `operator`, `eventType`, `outcome` (`SUCCESS`/`FAILURE`), `triggerSource`, `from`/`to` (ISO-8601, `from > to` is a 400), `page`, `size` (default 50, max 200), `sort` (default `occurredAt,desc`). `category`, `eventType`, `outcome`, and `triggerSource` accept comma-separated values for OR matching within each group (AND across groups). |
| `GET` | `/api/audit/events/export` | ROOT | Same filters as above, no paging: a streamed `application/x-ndjson` export, one event per line, `occurredAt` ascending. |
| `GET` | `/api/audit/stats` | ROOT | Usage statistics; `groupBy` is required (`category`, `callerApp`, `callerRun`, `operator`, `tenantId` or `agentId`), `from`/`to` and `granularity` (`HOUR`/`DAY`) optional. When `from`/`to` are omitted, the query defaults to a 30-day window (`[now-30d, now]`); queries matching more than 50,000 rows return 400 (`KAILASH-4001`, narrow `from`/`to`). |
| `DELETE` | `/api/audit/events?before=` | ROOT | Purge events older than the required ISO-8601 `before` timestamp; returns the deleted count. The purge itself is audited. |

**`detail` field truncation**: an event's `detail` object is capped at 65,536 characters at write time. Oversized details are not truncated byte-wise (that would corrupt the JSON); instead they are stored as a valid summary object `{"_truncated": true, "originalLength": <chars>, "preview": "<first 16,384 chars>"}` — always parseable, and the original length is preserved for diagnosis. `operator` is capped at 255 characters. Credentials in `detail.spec.requestedCredentials` are masked (`password`/`token` become `"***"`).

## Everything else

| Method | Path | Who | What |
| --- | --- | --- | --- |
| `GET` | `/v3/api-docs` | anonymous | The instance's OpenAPI 3 document (JSON), covering every registered category — first-party and third-party, enabled or not. |
| `GET` | `/actuator/health` | anonymous | Liveness check; remains available to unauthenticated health probes. |
| `GET` | `/actuator/metrics` · `/actuator/prometheus` | ROOT | Metrics and Prometheus scrape endpoints. Configure collectors with a ROOT Bearer token; USER and AGENT tokens receive 403. |

There is no interactive Swagger UI: the server ships the springdoc *api*
starter, which serves the OpenAPI document but no UI. Generate a client from
the spec instead ([REST API](clients/rest-api.md#generating-your-own-client)).

## Error codes

Handle errors by their stable `PREFIX-NNNN` code; each has a fixed HTTP status.
`409 SLOT-1017` means an operation hasn't finished, so retry later. On acquire
with an idempotency key, `410 SLOT-1016` means waiting for the expired slot to be
reclaimed and the key freed. For other 4xx responses, check the request and
preconditions before resending it unchanged.

**Slot (`SLOT-…`)**

| Code | HTTP | Meaning |
| --- | --- | --- |
| `SLOT-1001` | 404 | Slot does not exist; access to another user's existing slot returns `403 AUTH-1004`. When the audit trail still holds the sweeper's RELEASE event, the message carries the reclaim — with the TTL-expiry attribution only when the slot was past its expiresAt at reclaim time (audit-anchored). |
| `SLOT-1002` | 409 | Slot state does not satisfy the operation's precondition. Will **not** heal by itself (e.g. provisioning an already-`PROVISIONED` slot, disabling a category with active slots). |
| `SLOT-1003` | 400 | Unknown category — the spec's `category` has no spec report on the classpath (typo, or the plugin's sdk jar is not mounted). |
| `SLOT-1004` | 500 | Provision failed while the driver was setting up the resource. |
| `SLOT-1005` | 500 | Deprovision failed while the driver was tearing the resource down. |
| `SLOT-1006` | 500 | Snapshot failed. |
| `SLOT-1007` | 500 | Restore failed. |
| `SLOT-1008` | 400 | Category is disabled — enable it first. |
| `SLOT-1009` | 404 | Category not found (enable/disable on an unknown category). |
| `SLOT-1010` | 503 | No healthy registered instance for this category (and version, when requested) — including the case of no declared instance at all (every category places on registered instances). |
| `SLOT-1011` | 400 | An instance declaration's version is not supported by the category during agent registration. Acquire-side version validation uses `SLOT-1025`. |
| `SLOT-1012` | 400 | The pinned snapshot-source instance is currently unhealthy (acquire-with-snapshot reports it instead of re-homing). |
| `SLOT-1013` | 409 | Instance still has leased slots or PostgreSQL pool resources — the agent's full-replacement register refuses to retire it. Any PostgreSQL pool resource blocks retirement, including `READY`. |
| `SLOT-1014` | 404 | Instance not found (an acquire-with-snapshot whose pinned source instance is no longer registered). |
| `SLOT-1015` | 503 | Healthy instances exist but every candidate is at capacity. |
| `SLOT-1016` | 410 | Slot TTL has expired. Two surfaces: the Chrome CDP relay handshake path, and an acquire carrying an `idempotencyKey` whose key is bound to an expired slot (reclamation pending — retry after the sweeper frees the key and the retry acquires a fresh slot). The sweeper reclaims it shortly. On the idempotent surface the response `message` is the verbatim diagnostic sentence (slot id and key), not an i18n summary — consume it as `messageKey` + `message` together. |
| `SLOT-1017` | 409 | Slot is in a transitional state (`ALLOCATING`/`PROVISIONING`/`RELEASING`/`SNAPSHOTTING`/`RESTORING`) — another operation's I/O is in flight. Retry later; heals by itself. The same code is returned when a shared credential group is being created or released: retry the acquire later; a `confirm` while the group is releasing is rejected and retrying that same confirm will not help. Also answered to an acquire carrying an `idempotencyKey` whose key is bound to a slot in a transitional state (an operation on the slot bound to the same key is running) — same retry-later semantics: keep the key and resend unchanged. On the idempotent surface the response `message` is the verbatim diagnostic sentence (slot id, key and current status), not an i18n summary — consume it as `messageKey` + `message` together. |
| `SLOT-1018` | 404 | Snapshot not found (or not yours). |
| `SLOT-1019` | 400 | Snapshot quota exceeded (per-owner count/bytes or global bytes). Delete old snapshots; nothing is evicted automatically. |
| `SLOT-1020` | 501 | This category does not support snapshot template distribution (`acquire` with `snapshotId`) — Chrome and Hatchet declare it unsupported by design; all other categories support it. |
| `SLOT-1021` | 409 | No candidate remains after filtering by the snapshot's owning agent. A snapshot with a source instance name must also use that original instance, not another instance on the same agent. |
| `SLOT-1022` | 409 | Placement conflict — the placement pipeline refuses (tenant sites exhausted with provider fallback disabled / credential-group pinned instance unavailable / provider-pool quota exhausted / provider snapshot with fallback disabled). The response `message` is the verbatim diagnostic sentence (instance name, tenant, quota numbers), not an i18n summary: consume it as `messageKey` + `message` together — the `messageKey` is stable for localization, the `message` names the concrete cause. |
| `SLOT-1023` | 501 | The category does not support the logs probe (e.g. the current Chrome plugin; its unsupported-operation result is translated like SLOT-1020). |
| `SLOT-1025` | 400 | Spec field validation failed — an identifier, timeout/version range, credential shape or snapshot/template match did not pass validation, or an invalid `idempotencyKey` (checked on MCP and direct-call entries; the REST entry pre-intercepts it via bean validation); also answered to an acquire whose `idempotencyKey` is already bound to a slot acquired with a different `spec` or a different `snapshotId` than the one the key is bound to (resend the original request unchanged, use a new key, or release the bound slot first). The `message` is the verbatim diagnostic sentence, not an i18n summary — consume it as `messageKey` + `message` together. |
| `SLOT-1026` | 409 | Instance name ownership conflict — the `(category, name)` is already registered by another agent, and a register declaring the same name from a different agent refuses to take it over (re-registering your own instances is a normal upsert and never answers this code). The whole register batch is rejected and rolled back; the engine returns the structured error response and closes the requesting agent's WS connection about 5 seconds later (the connection that sent the clashing register); the owning agent's connection is unaffected. The requesting agent stops registering and keeps running with only `DOWN` on its health endpoint until restarted after correction. The `message` is the verbatim diagnostic sentence naming the instance and both agentIds — consume it as `messageKey` + `message` together. Taking over an instance legitimately = remove it from the owning agent's declaration (its next register retires the row once it has no active slots) or clear the row via an operator DB intervention, then re-register. Each rejected attempt also lands one `INSTANCE_REGISTER` audit row with outcome `FAILURE` (detail: `category`/`name`/`existingAgentId`/`requestedAgentId`). |

**Auth (`AUTH-…`)**

| Code | HTTP | Meaning |
| --- | --- | --- |
| `AUTH-1001` | 401 | No recognizable credentials on the request. |
| `AUTH-1002` | 401 | Bad credentials (same message for unknown user and wrong password — anti-enumeration). |
| `AUTH-1003` | 401 | Token expired or revoked. |
| `AUTH-1004` | 403 | Authenticated, but not allowed: another user's slot, or a ROOT-only endpoint. (Someone else's snapshot gets a 404 instead — anti-enumeration.) |
| `AUTH-1005` | 404 | User does not exist. |
| `AUTH-1006` | 409 | Username already taken. |
| `AUTH-1007` | 409 | User still owns active slots — deletion refused. |
| `AUTH-1012` | 409 | User still owns snapshots — deletion refused (orphan snapshots would skip quota checks). |
| `AUTH-1009` | 400 | Old password does not match (own-password change). |
| `AUTH-1010` | 409 | nickName already taken (globally unique). |

(`AUTH-1008` is intentionally unused.)

**General (`KAILASH-…`)**

| Code | HTTP | Meaning |
| --- | --- | --- |
| `KAILASH-4001` | 400 | Invalid argument — an enum value, page/size bound or time window failed validation. |
| `KAILASH-4002` | 404 | Tenant not found (tenant registry lookup, e.g. `PUT /api/tenants/{tenantId}` on an unregistered id). |
| `KAILASH-4003` | 503 | Service unavailable. |
| `KAILASH-4004` | 500 | Internal error. |
| `KAILASH-4005` | 409 | Tenant id already registered (`POST /api/tenants` on an existing id). |
| `KAILASH-4006` | 422 | Request is syntactically valid but semantically rejected; also the engine-side fallback for a remote 422 response. |
| `KAILASH-4007` | 429 | Rate limited; also the engine-side fallback for a remote 429 response. |
| `KAILASH-4008` | 502 | Upstream or upstream-agent failure; also the engine-side fallback for a remote 502 response. |
| `KAILASH-4009` | 504 | Upstream or upstream-agent timeout; also the engine-side fallback for a remote 504 response. |

**System (`SYS-…`)** — framework-level codes that surface on the HTTP API for malformed or unreadable request bodies and the 500 fallback:

| Code | HTTP | Meaning |
| --- | --- | --- |
| `SYS-3001` | 500 | Internal error fallback (unexpected server-side failure; details only in the server log). |
| `SYS-3007` | 400 / 413 / 411 | Request body unreadable or rejected: broken JSON, a type mismatch, or an **unknown field** (typo'd key, or a field placed at the wrong level — e.g. `idempotencyKey` inside `spec` instead of at the top level of the acquire request). The response message names the offending field — `unknown field "idempotencyKey" for category "mysql" (valid fields: ...)` — with no Jackson internals leak (no class names, locations, or input values). Also returned by the request-size filter before the handler runs: 413 when the declared Content-Length exceeds the per-request cap (69 MiB), 411 when the body is sent chunked — see Conventions above. |

**Data-plane agent (`AGENT-…`)** — `AGENT-1001` through `AGENT-1005` are
returned to slot callers when the reverse JSON-RPC dispatch to the slot's owning
agent fails (separate-agent deployments). `AGENT-1006` is the business-code
table entry for a version-incompatible `agent.register` rejection. Its error
response has `httpStatus=409` and
`messageKey=kailash.agent.version_incompatible` in `error.data`; `AGENT-1006` is
not itself a field in `error.data`:

| Code | HTTP | Meaning |
| --- | --- | --- |
| `AGENT-1001` | 503 | Operation did not finish before its wait window — the control plane gave up server-side. |
| `AGENT-1002` | 409 | Reserved, currently unused — the HTTP result-report surface that returned it was removed with the reverse JSON-RPC rework (duplicate reports over the new channel are idempotent, not a conflict). |
| `AGENT-1003` | 503 | The agent is offline (WebSocket not connected) — fail-fast: no buffering, no waiting. |
| `AGENT-1004` | 422 | A control-plane-to-agent message exceeds the 8 MiB (UTF-8) single-message limit. The request was rejected before it was written to the WebSocket, so the agent connection stays online and other requests are unaffected. `args` is `[bytes, limit, target]` where `target` names the operation type (`ACQUIRE`, `PROVISION`, ...); for acquire `bytes` is normally a worst-case shell estimate (deliberate upper bound), but if the seed alone exceeds the limit, the early rejection reports the seed's exact serialized size (a lower bound on the complete message); for provision it is the real encoded size. Reduce the seed/spec size and retry. |
| `AGENT-1005` | 502 | The agent produced a response larger than the 8 MiB (UTF-8) single-message limit. The instruction was already delivered and may have executed; only the response was replaced by a compact error. `args` is `[bytes, limit, target]` where `target` names the operation type; check the slot/resource state before retrying. The agent connection stays online. |
| `AGENT-1006` | 409 | The agent version is newer than the control-plane version; `agent.register` is rejected. Upgrade the control plane first (or use a matching agent version), then restart the agent. |

## The OpenAPI spec

One source, covered in detail in
[REST API](clients/rest-api.md#getting-the-openapi-spec):

- **From a running instance** — `GET /v3/api-docs`; no credentials needed.
  It reflects exactly what your instance has registered, third-party plugins
  included:

  ```bash
  curl -sS http://<your-host>:48080/v3/api-docs -o kailash-api.json
  ```

If this page and your instance ever disagree, trust your instance's
`/v3/api-docs` and file an issue.
