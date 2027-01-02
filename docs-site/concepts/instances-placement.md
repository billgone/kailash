# Instances & Placement

With several PostgreSQL instances, which one gets your slot? Does a 503 mean
a service is down or capacity is exhausted? Start with the instance list, then
use the health and selection rules below. If you operate the deployment, agents
are where you declare addresses and capacity; setup is in
[Deploy Your Own](../getting-started/deploy-your-own.md).

## The instance pool

The kailash engine is a pure control plane: it runs no containers and holds no
infrastructure credentials. What it manages is a registry of **instances** —
actual database servers, brokers, browsers — stored as rows in its meta
database. Every instance belongs to a **data-plane agent** (the process that
actually executes driver operations against the resource); a slot is always
placed on one registered instance, and the slot row records which one.

In the bundled compose stack the convention is **instance name = compose
service name**: the PostgreSQL service `pg-1` is declared as the instance
`pg-1`, and so on (`es-1`, `redis-1`, `minio-1`, `hatchet-1`, `mysql-8`,
`mysql-9`, `rabbitmq-1`, `chrome-1`).

## Declaration: agent.yml is the only registration channel

Instances are declared **declaratively** in the owning agent's `agent.yml` —
a static file each agent reads at startup, listing every instance with its
name, category, endpoint, capacity, site and admin credentials. On startup
(and on every reconnect) the agent sends the whole list to the engine in an
`agent.register` JSON-RPC request with **full-replacement semantics**. The
request carries `agentVersion`; after validation and the registration transaction
commit, the engine responds with `engineVersion` and
`heartbeatIntervalSeconds`. Only after accepting that response does the agent
mark itself registered, start heartbeat/results reporting and become healthy:

- re-declaring an instance the **same agent** already owns is a normal upsert
  by name — live values (version, endpoint, capacity, tenant, site) are
  overwritten and the admin credential columns are always cleared;
- a name already owned by a **different** agent cannot be taken over by
  re-declaring it: the whole register is rejected with
  `409 SLOT-1026 INSTANCE_AGENT_MISMATCH`, the batch is rolled back, and the
  requesting agent stops registering and keeps running with its health endpoint
  reporting only `DOWN`. The failure reason is in the agent's WARN log; correct
  the declaration and restart the agent. Deployments that (accidentally)
  declare the same instance name from two agents flip from silent
  coexistence to fail-fast on upgrade; taking the name over legitimately =
  remove it from the owning agent's declaration or clear the row via an
  operator DB intervention. (Two agents racing to first-register the same
  brand-new name collide on the unique key — the loser surfaces a generic
  error rather than 409, and its re-sent register converges to the clean
  409 above.)
- instances the agent no longer declares are **retired** — the engine refuses
  the whole report (`409 SLOT-1013`) while such an instance still has leased
  slots or any PostgreSQL pool resources (including `READY`), so you cannot
  strand live slots or reusable credentials by editing the file. Other
  categories do not read the PostgreSQL pool table. That refusal is a terminal
  rejection for a standalone agent: it stops registering and stays `DOWN` until
  you put the instance back in `agent.yml` (or release the slots and discard the
  pool resources) and restart it;
- a `registered_at` timestamp is refreshed per report, so "long unseen"
  instances are identifiable in operations.

To add, remove, or change instances, edit the owning agent's `agent.yml` and
restart it. The agent registers its full list again and the engine updates its
records. There is no registration REST API or CLI; the former
`PUT/DELETE /api/categories/{category}/instances/{name}` endpoints are retired.

Two hosting forms share the same file format and the same keys (one schema,
two hosts):

- **Separate agent** — an independent `kailash-agent` process holding one
  outbound reverse JSON-RPC WebSocket to the engine; it registers over that
  connection. This is the form for public, LAN and BYOC agents.
- **Embedded agent** (all-in-one deployment) — the agent kernel runs inside
  the engine's own JVM (`kailash.agent.embedded=true`, config pointed at the
  same `agent.yml`); it registers in-process over a trusted direct call, and
  its instances are owned by the reserved agent id `agent-embedded`. The
  embedded agent is system-provided, so it belongs to the **PROVIDER pool**
  (no tenant, no site): its `agent.yml` must not declare `site` (a declared
  `site` is rejected with `400 site must not be declared …` and the engine
  fails to start), and tenants reach its instances through the provider
  fallback described under "Placement" below.

Validation at registration is fail-fast but deliberately **connectivity-free**:
category must exist (declared by the plugin's spec report), the declared
version must match the `supportedVersions` list the agent itself reports,
`capacity ≥ 1`, and the endpoint must pass the SSRF guard. MinIO has an
additional endpoint-shape rule: it must be a bare `http(s)://host:port` with
a lowercase scheme, an explicit port in 1-65535, no user info, an empty path or
only `/`, and no query or fragment. The
agent checks this locally at startup, before the first register, and rejects
an invalid declaration before entering the reconnect loop.
`agent.register` is a JSON-RPC request over WebSocket, not an HTTP request. If
engine-side validation rejects the declaration, the engine returns an error
response carrying `httpStatus`, `messageKey` and `message`, then closes the
connection after about 5 seconds. The agent logs the failure at WARN and stops
registering; its health endpoint reports only `DOWN` until the agent is restarted
after the correction. Registration also compares three-part numeric versions:
an agent newer than the engine is rejected with `409 AGENT-1006`
(`kailash.agent.version_incompatible`); an older or equal agent is allowed and
both sides log the differing versions at INFO. Other categories have no such
shape requirement (for example, PostgreSQL JDBC URLs legitimately include a
database path). The engine never
probes the endpoint and never sees the credentials — only the agent, which
runs next to the resource, can reach both. An unreachable instance is
therefore not a registration error: it shows up as `healthy=false` once the
agent's heartbeat reports start arriving (see below).

`GET /api/categories` shows the pool state per category — how many instances
are registered (`instanceCount`) and how many are currently healthy
(`healthyCount`) — and `GET /api/categories/{category}/instances` lists the
instances themselves (readable by any authenticated user; each entry carries
its owning `agentId`).

## Health: reported by the agent, not probed by the engine { #health-probing }

Health has two layers:

- **Instance health** — each agent probes its own instances locally and reports
  the per-instance results in the `agent.heartbeat` notify. The default interval
  is 10s. For a standalone agent the interval comes from the engine's
  `kailash.agent.heartbeat-interval` through the register response; the local
  `agent.heartbeat-interval` controls only its connection keep-alive cycle. For
  an embedded agent the local `agent.heartbeat-interval` remains the instance
  health interval. Each category uses its own probe method — MySQL runs a real
  `SELECT 1`; the default probe checks a TCP connect. The engine applies
  **asymmetric debounce** to those reports: an instance is only marked DOWN after
  `kailash.agent.heartbeat-unhealthy-strikes` (default 3) consecutive unhealthy
  reports — a single probe blip no longer evicts it from placement (until then,
  acquires reach it and get a real driver error instead of `503` "no healthy
  instance"). Recovery is not debounced: the first healthy report flips it back
  to UP and resets the counter. A DOWN instance is removed from placement
  candidates but never deregistered — its existing slots are untouched.
- **Agent liveness** — a separate agent *is* its WebSocket connection: a
  disconnect immediately marks the agent DOWN and all its instances unhealthy
  (with a stale marker), and a successful register after reconnect restores
  them. The embedded agent has no connection to lose; its health loop reports
  measured values only.

Heartbeat probes also collect **instance-level numeric metrics (gauges)**.
By default, the agent probes every 10s and collects metrics declared by the
plugin. Currently only PostgreSQL reports gauges: the connection count and
`max_connections` limit. Other categories report `null`. See the
[PostgreSQL page](../categories/postgresql.md#instance-gauges) for each key's
meaning. Gauges travel with the health report, are stored per instance, and
appear as a read-only `gauges` field in the instance list; `gaugeFields` in the
category detail describes the available keys. Gauges are the **most recently
collected values, not live readings**. When an agent disconnects, updates stop
but existing values remain, including for offline BYOC instances. A failed
collection reports `null` for that heartbeat without affecting the health verdict.
Read `healthy` and `lastProbeDetail` for the current status. `lastProbedAt` can
also record a disconnect time, not the gauges' collection time; there is currently
no separate gauges timestamp.

A DOWN instance's slots keep working until their own operations touch the
resource; new acquires avoid it (`503 SLOT-1010` when no healthy candidate
remains).

Every actual health flip — debounce-threshold flips and recoveries from
heartbeats, disconnect DOWN flips, and register-time resets (including
cross-agent name-collision takeovers, which record `previousAgentId`) — is
recorded exactly once as an `INSTANCE_HEALTH_CHANGE` audit event, provided the
business transaction and its audit write both complete normally (the audit
row is committed in the same transaction as the business row, so the two
succeed or fail together — a platform-wide audit constraint, not a concurrency
race). Only flips are recorded; the
direction, the consecutive-failure counter and a probe-detail summary travel in
`detail_json`. ROOT can list a category's health-flip
history via the [audit endpoints](../api-reference.md#audit) with `category` +
`eventType` filters and locate each instance in the rows' `resourceName` field.

## Placement: where your slot lands

At acquire time the engine runs one fixed pipeline. Tenants come first: a
USER's candidates are the healthy instances of **their own tenant** (ROOT is
the platform operator and sees the whole pool — its slots record no tenant).
What you can *read* follows the same rule: the instance list and the category
instance counts are scoped to requester-visible instances, and `totalUsed`
stays a global cross-tenant slot count. Single-tenant deployments using
separate agents (everything in the built-in `default` tenant) behave exactly
as before. The embedded form has one visible difference: its instances are
PROVIDER pool members, so the `default` tenant reaches them through the
fallback below and its slots carry `provider: true`.

1. **Site sequence** — if the tenant's `sitePriority` is configured (ROOT-only
   `PUT /api/tenants`), each site forms a leg in order; unconfigured means "no
   site dimension, whole pool is one leg". Sites are declared per instance in
   the owning agent's `agent.yml`.
2. **Hard filters within a leg** — healthy, enabled, version match, spare
   capacity, credential-group binding to its instance, and snapshot binding
   to its source instance and owning agent — a candidate must pass all filters.
3. **Client affinity** — with a `clientId` on the request (see
   [Auth & Ownership](auth-ownership.md#the-clientid-placement-hint)), the
   instance that client last acquired on wins immediately if it is in the
   current leg's candidates.
4. **Weighted score** — otherwise the engine picks the smallest
   `(activeSlots + queued operations + 1) / weight`, ties go to the
   alphabetically first name. `activeSlots` is the leased-slot count: slots
   without a pool resource plus non-`READY` PostgreSQL pool resources;
   `READY` pool resources do not count, and other categories never read the
   PostgreSQL pool table. `weight` is declared per agent (one value for all its
   instances) for relative comparison *within its own pool only* — set it from
   your own load testing.
5. **Next leg, then the provider pool** — when a leg's candidates are
   exhausted (all full / unhealthy / filtered) the engine moves to the next
   site; when every leg is exhausted, a tenant with
   `providerFallback=ENABLED` falls back to the shared **provider pool** (the
   instances of PROVIDER-pool agents, no site concept) — bounded by the
   tenant's `providerSlotQuota` of active provider-pool slots. A tenant slot
   obtained through provider fallback carries `provider: true` and
   `site: null`, so your tooling can tell it landed on fallback capacity.
   When ROOT directly selects a PROVIDER instance, it does not use fallback
   and `provider` remains `false`. With fallback `DISABLED` (or the quota
   exhausted) the acquire fails with `409 SLOT-1022`. This includes the
   embedded agent: with fallback disabled, a tenant cannot acquire on the
   embedded agent's instances at all.

Capacity is still re-checked under a row lock at the end, so two concurrent
acquires cannot oversell an instance's `capacity`.

`clientId` is not a retry key. It influences **where a new slot is placed**,
preferably on the instance that client last used. `idempotencyKey` identifies
**a retry of the same acquisition** and returns the existing slot. You can send
both: a key miss uses `clientId` during placement, while a hit returns the
original slot without running placement again. See
[Idempotent acquire](slots-lifecycle.md#idempotent-acquire).

Errors: no healthy candidate → `503 SLOT-1010`
(`NO_AVAILABLE_INSTANCE`); candidates exist but all full → `503 SLOT-1015`
(`NO_CAPACITY`); the placement pipeline refuses (fallback disabled, pinned
group unavailable, provider quota exhausted) → `409 SLOT-1022`, whose
`message` is the verbatim diagnostic sentence. Passing `whenFull: "WAIT"`
queues the request until capacity frees up instead of failing fast. Note that
every slot state — including `FAILED` — occupies capacity until the slot is
released.

## Multi-version routing

Drivers that have a version concept declare the patterns they support — the
MySQL driver declares `8.*` and `9.*` — and each agent reports its local
driver's list with every instance it registers; the engine stores it per
instance (`supported_versions`) and aggregates it into the category's
`supportedVersions`. The bundled stack declares two MySQL instances,
`mysql-8` and `mysql-9`, so `version: "8.4"` in your spec routes only to
`mysql-8` and `version: "9.1"` only to `mysql-9`; omitting `version` lets
placement choose among all healthy instances of that category. A version
string outside the declared list is rejected at acquire with
`400 SLOT-1025`.

## What's next

The spec fields that steer placement (`requestedCredentials`, `version`,
`precreateResource`) are detailed in [Specs & Credentials](specs-credentials.md);
what happens to a slot after placement is in [Slots & Lifecycle](slots-lifecycle.md).
