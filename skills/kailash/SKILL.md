---
name: kailash
description: "kailash test-resource manager — manage test resources: acquire/use/release isolated slots (pg/es/redis/redis-ns/redis-pinned/hatchet/minio/mysql/chrome/demo/rabbitmq), seed/snapshot test data, share one login across slots, clean up leftovers; drive kailash from your code with the official clients (java/python/ts/js/go/rust); troubleshoot failures (slot leaks, instance DOWN, category disabled, acquire errors); diagnose via MCP tools or direct REST"
---

# kailash

kailash is a long-running test-resource manager. It hands out isolated, time-boxed test resources as **slots**
(a postgresql schema, an elasticsearch index, a redis db, a hatchet tenant, a minio bucket, a mysql database,
a chrome browser context, a rabbitmq vhost). Architecture: a control plane (REST API + web UI, no drivers)
plus data-plane agents that own the infrastructure credentials and execute every driver operation; instances
are declared in each agent's `agent.yml` and reported on connect. The stack is started/stopped manually by
whoever operates the deployment.

Two things you do with it: **manage test resources** (when your work needs real infrastructure, acquire
a slot, use it, give it back — the full loop is under Managing test resources below) and **drive it
from your code** through the official client for your language (under Using the kailash clients below).

Full documentation (English + Simplified Chinese): **https://billgone.github.io/kailash/** — this skill is the fast
path, the docs site is the authoritative reference.

## When to use

- **Your work needs real test infrastructure** — writing or running IT/e2e, reproducing an issue, experimenting against a real resource. This is the core scenario: acquire a slot, use it, release it (full loop below).
- **Writing test code or tooling that acquires slots itself** — pick the client for your language (see Using the kailash clients in your code).
- Troubleshooting e2e/IT failures: list slots, inspect slot health/logs/stats, check instance health, search audit
- Cleaning up leftover slots (resources abandoned by interrupted test runs)
- Answering "which resources does kailash support, and how do I acquire one"
- Understanding or changing how a kailash category behaves (plugin authoring — see the kailash-plugin-dev skill)

## Connect & configure your account (works with any MCP client)

kailash embeds an MCP server (streamable HTTP, started with the kailash service — no separate process):

- **URL**: `http://<kailash-host>:<port>/api/mcp` (e.g. `http://127.0.0.1:18080/api/mcp` for a local stack —
  use the address your operator gives you)
- **Auth**: a Bearer token from `POST /api/auth/login`, obtained with the username + password of **your own
  kailash account** (request one from your admin/operator; there is no shared account).

**You must configure your own account** (not optional): tools run as *you*, and kailash's ownership rule is
"only the owner (or root) may release a slot" — without your own account you'd be acting under someone else's
identity and slot cleanup/ownership lookups will be wrong.

**Any MCP client that supports streamable HTTP can connect** — ZCode, Claude (Code/Desktop), Codex, OpenClaw,
Gemini, etc. Write the same "URL + Authorization: Bearer <token>" into your client's MCP config (config file location/format
differs per client — e.g. Claude Code uses an `mcpServers` block, Codex uses a `[mcp_servers.<name>]` section;
the shape is universal, only the carrier differs).

**Session-less by design**: the MCP endpoint keeps no server-side session state. It never issues an
`Mcp-Session-Id`, ignores any stale one your client may still send, and a kailash restart is
transparent to already-connected clients — no re-handshake, no "Session not found". One client
requirement from the MCP streamable-HTTP spec: every request must carry
`Accept: application/json, text/event-stream` (all mainstream MCP clients do this by default).

**Setup (once per user/machine)**:

1. Get your kailash account (username + password).
2. Log in to get a Bearer token:
   ```bash
   curl -sS -X POST http://<kailash-host>:<port>/api/auth/login \
     -H 'Content-Type: application/json' \
     -d '{"username":"<username>","password":"<password>"}'
   ```
3. Put the URL + `Authorization: Bearer <token-from-step-2>` into your client's MCP config.
4. Restart the client session and confirm you can see kailash's tools (`list_categories`, ...).

The token is valid on the server for **12 hours**. When MCP calls start returning 401 because the token has
expired or been revoked, log in again and update `Authorization` in the MCP config. Do not treat the token
as a long-lived credential.

## Managing test resources — the core workflow

Whenever your work needs real infrastructure — an IT that talks to postgres, an e2e run that needs
redis, a reproduction that needs a real mysql — you get it from kailash as an isolated **slot** and
give it back when done. The whole job is one loop:

```text
need infra → describe_category (fields + copy-paste example) → acquire
           → use urls + credentials → snapshot / restore when a known state is needed
           → release
```

The acquire response carries everything the later steps need: `slotId` (the handle for every
subsequent call), `resourceName` (the actual schema/index/bucket created for you), `connection` +
`urls` + `credentials` (how to connect — `connection` is the structured facts, `urls` holds
ready-made connection strings keyed per client, plain keys without credentials and `Auth`-suffixed
keys with them; `credentials` is a dedicated per-slot account, never the instance admin), `status`
(`ALLOCATED` = shell only, `PROVISIONED` = seeded and ready, `FAILED` = terminal, release it) and
`expiresAt` (the hard deadline).

> **SECURITY: The result contains live credentials. Never repeat passwords, tokens,
> or credential-bearing URLs in user-visible text, logs, reports, or messages to
> other tools. Use them only to connect to this slot, and release the slot when done.**

**Picking a `urls` key** — the full key set comes from `describe_category`; the entries below are
the ones that connect wrongly if you guess:

- PostgreSQL: the two SQLAlchemy keys are for psycopg2/psycopg only — the asyncpg dialect rejects
  URL `options`, so use `libpqAuth` or set `search_path` from `connection.searchPath`;
  node-postgres may ignore `user`/`password` passed beside a credential-less URL — use `libpqAuth`.
- MySQL: Go's `database/sql` driver rejects `mysql://` URLs — build the DSN from
  `connection.host`/`port`/`database`.
- MinIO: set `forcePathStyle: true` on AWS-SDK clients (else the bucket lands in the hostname);
  minio-py/minio-js take no full URL — read `connection.host`/`port` and pass the bucket separately.
- Chrome: use the `ws` key (Playwright/Puppeteer/chromedp) — the `http` key is for debugging only;
  their HTTP auto-discovery does not fit the relay path.

Every acquire spec must carry three engine-level fields: `callerApp` (which suite), `callerRun`
(which run), `timeoutSeconds` (the TTL — omit → 400; cap `kailash.slot.max-timeout`, default 1h).
Everything else is category-specific: get the field list from `describe_category`, never from
memory. Two optional fields decide most acquires:

- **`precreateResource`** (tri-state) — omit for the driver default, or `true`/`false` to override
  (minio buckets are not created by default; redis has no resource entity at all; an override the
  driver cannot honor is a 400, never a silent ignore).
- **`version`** — pick a resource version (e.g. mysql `8.4`); validated against the category's
  registered version list (agents report their local driver's supported versions with every declared
  instance) and used to place the slot on a matching healthy instance.

Seeding rides in the same spec (`seed` inline → the slot lands at `PROVISIONED` in one step) or runs
right after via `provision_slot` — same destination, two paths.

### The four management patterns

**1 — One-shot experiment or reproducing an issue.** acquire → use → release. Size the TTL to the
experiment, not to the 1h cap.

**2 — Every test starts from the same data.** Seed once, then stamp out slots: acquire with an
inline `seed` → `snapshot_slot` with `autoDeleteOnRelease: false` (a long-lived template) → release
the source slot → from then on `acquire_slot` with `snapshotId` returns a brand-new slot already at
`PROVISIONED`. `snapshotId` + inline `seed` in one acquire is allowed too — the snapshot is the
base, the seed applies on top. To reset one slot in place between tests instead of stamping new
ones, roll it back to its own snapshot (`restore_snapshot`). Snapshots have no TTL and nothing
auto-deletes them — delete the ones you no longer stamp from via MCP `delete_snapshot {snapshotId}`
or REST `DELETE /api/snapshots/{id}` (per-owner quota, default 20).

**3 — Several resources, one login.** Pass `requestedCredentials {username, password}` on each
spec: all slots in the group share one account on the infrastructure — the classic case being an
app under test that holds a single configured pair for postgres + minio. The first acquire with a
username creates the group and sets its password (later acquires must repeat it exactly); groups
are keyed per category *and* per instance and pin their slots to that instance; `redis`, `redis-ns`,
`redis-pinned`, `hatchet`, `chrome` and `demo` reject the field with 400. Teardown is automatic when the last member slot is
released.

**4 — Cleaning up after a crashed run.** `list_slots` filtered by your `callerApp` / `callerRun` →
`release_slot` each. Only clean your own app's slots or batches confirmed dead; never touch slots a
running test suite is using.

### TTL discipline

`timeoutSeconds` is a backstop, not a plan. Size each acquire to what that specific test needs, and
release proactively the moment the test is done — the sweeper reclaiming a slot mid-test is the
classic "it worked a minute ago" failure (see Diagnosing problems below).

### When the deliverable is test code

Put the slot lifecycle inside the test, not in your shell: the Java client's `KailashSlotExtension`
does acquire + baseline snapshot in `beforeAll`, restore-to-baseline in `beforeEach` and
release in `afterAll` (or `KailashSlot` for manual control); the Python client ships no plugin, so
wrap `KailashClient` in your own fixture. Details under Using the kailash clients below.

## Using the kailash clients in your code

When the slot lifecycle belongs inside a test suite or a tool — not in your shell — use the official
client for your language. All six do the same round trip: call `builder(server URL, Credentials)` then `.build()`
→ acquire a spec carrying `callerApp` / `callerRun` / `timeoutSeconds` → connect with the
returned `urls` + `credentials` → release on every exit path.

| Language | Install | Construct | Release |
|---|---|---|---|
| Java | `com.wxcount:kailash-client-java` (Maven) | `KailashClient.builder(url, Credentials.password(u, p)).build()` | `KailashSlot.acquire(client, spec)`, then `slot.release()` |
| Python | `pip install kailash-client` | `KailashClient.builder(url, Credentials.password(u, p)).build()` | `KailashSlot.acquire(client, request)`, then `slot.release()` |
| TypeScript | `npm i kailash-client-ts` | `await KailashClient.builder(url, Credentials.password(u, p)).build()` | `await KailashSlot.acquire(client, request)`, then `await slot.release()` |
| JavaScript | `npm i kailash-client-js` | `await KailashClient.builder(url, Credentials.password(u, p)).build()`; from plain Node use the deep import `kailash-client-js/wrapper` | `await KailashSlot.acquire(client, request)` from `kailash-client-js/slot`, then `await slot.release()` |
| Go | `go get github.com/billgone/kailash/clients/kailash-client-go` | `NewKailashClientBuilder(url, Password(u, p))` then `Build(ctx)` | `AcquireSlot(ctx, client, request)`, then `slot.Release(ctx)` |
| Rust | `kailash-client = "X.Y.Z"` (cargo) | `KailashClient::builder(url, Credentials::Password { username, password }).build().await?` | `KailashSlot::acquire(&client, request).await?`, then `slot.release().await?` |

After acquiring, use `KailashSlot` rather than calling the generated release API directly.
Close every connection using the slot before `release()`. If the server release fails, the
original error is returned and the same instance returns to `ACTIVE`, so it can be retried;
`ACTIVE` does not guarantee the server still holds the slot. Calls while `RELEASING` or after
`RELEASED` fail locally without sending a request. The bare generated APIs remain available
when only a one-shot acquire/release is needed.

The round trip end to end with `KailashSlot` (redis as the example; swap in your category's spec — the field shapes come
from `describe_category`):

```java
// Java — models are not generated: DTOs come from kailash-sdk + the category's plugin sdk artifact
import com.wxcount.kailash.client.test.KailashSlot;

KailashClient client = KailashClient.builder(url, Credentials.password(u, p)).build();
RedisSlotSpec spec = new RedisSlotSpec(null);   // PgSlotSpec takes schemaSuffix in its constructor
spec.setCallerApp("my-app"); spec.setCallerRun("run-1"); spec.setTimeoutSeconds(600);
KailashSlot slot = KailashSlot.acquire(client, spec);
try { System.out.println(slot); }
finally { slot.release(); }
```

```python
# Python — the concrete spec models ship inside the client package
from kailash_client import AcquireRequest, Credentials, KailashClient, KailashSlot, RedisSlotSpec, SlotSpec

client = KailashClient.builder(url, Credentials.password(u, p)).build()
slot = KailashSlot.acquire(client, AcquireRequest(spec=SlotSpec(RedisSlotSpec(
    caller_app="my-app", caller_run="run-1", timeout_seconds=600))))
try:
    print(slot)
finally:
    slot.release()
```

TypeScript, JavaScript, Go and Rust follow the same shape — build, acquire, use,
release — with the builder forms in the table above; the docs site
[clients overview](https://billgone.github.io/kailash/clients/) has all six side by side, end to end.

**Test suites**: the Java client ships the JUnit 5 fixtures that run the whole lifecycle for you —
`KailashSlot` (manual, `AutoCloseable`: one call acquires and snapshots, `restore()` rolls back before
each test, `close()` releases) and `KailashSlotExtension` (declarative:
`forSpec(url, spec, Credentials.password(u, p))` wires acquire+snapshot → restore → release into
`beforeAll`/`beforeEach`/`afterAll`; `forSpecWithoutSnapshot` when you only need the connection).
Python ships no plugin — wrap `KailashClient` in your own fixture (function-scoped acquire, release
in teardown); the docs site has the pattern.

What every client shares:

- **Version tracks the release** — use the client version that matches your kailash server.
- **Auth**: `Credentials.password(...)` (or the language's equivalent) logs in once during `build()`;
  later requests carry a `Bearer` token with a default server lifetime of 12h. `logout()` revokes it
  and clears the local authentication header; call `login()` to authenticate again. A `401` does not
  trigger automatic login. HTTP Basic is disabled by default.
- **Errors** normalize to a `status` / `message` / `messageKey` triple (Java: exceptions carrying a
  `RemoteErrorCode`) — branch on `messageKey`, never on message text.
- **No built-in timeouts or retries** — inject your own (per-call option, custom HTTP client /
  `fetch`, or context deadline).
- **Polymorphic spec** keyed by `category`. Where the concrete spec DTOs live: Java — reuse
  `kailash-sdk` DTOs plus each category's plugin sdk artifact (`kailash-plugin-pg-sdk` for
  `PgSlotSpec`); Python/TypeScript/JavaScript/Go/Rust — generated models inside the client package.

**Language not listed?** Drive the REST API directly (next section), or generate your own client
from the server's OpenAPI spec — the docs site REST API page shows both. (The MCP tools are the
same API's AI-callable face; tool semantics mirror REST one-to-one.)

## Driving kailash over plain REST

For shell scripts, CI one-liners, languages without a client, and the admin operations MCP does not
cover (category enable/disable) — call the API directly. Except for login, every `/api/*` endpoint takes a Bearer token
(`Authorization: Bearer <token>`) from `POST /api/auth/login`; HTTP Basic is disabled by default.
`/actuator/health` is anonymous.

Core endpoints:

- `POST /api/slots` — acquire (spec JSON below; optional top-level `snapshotId` stamps from a template)
- `POST /api/slots/{id}/provision` — seed an ALLOCATED slot
- `POST /api/slots/{id}/snapshot` — snapshot (`{"autoDeleteOnRelease": false}` keeps a reusable template)
- `POST /api/snapshots/{snapshotId}/restore` — roll a slot back to its own snapshot
- `DELETE /api/slots/{id}` — release (drops the underlying resource too)
- `GET /api/slots?callerApp=...&callerRun=...` — list/filter for cleanup
- `GET /api/categories` · `GET /api/categories/{cat}/instances` — discovery and instance health
- ROOT admin: `POST /api/categories/{cat}/enable` (instance inventory is not an API — it is the
  owning agent's `agent.yml`, reported on agent (re)connect)

The one shape you cannot guess is the acquire spec — polymorphic, keyed by `category`:

```bash
TOKEN=$(curl -sS -X POST http://<host>:18080/api/auth/login \
  -H 'Content-Type: application/json' \
  -d '{"username":"<username>","password":"<password>"}' | jq -r .token)

curl -sS -H "Authorization: Bearer $TOKEN" -X POST http://<host>:18080/api/slots \
  -H 'Content-Type: application/json' \
  -d '{"spec":{"category":"postgresql","schemaSuffix":"demo","callerApp":"my-suite","callerRun":"run-001","timeoutSeconds":900}}'
```

The token is valid for 12 hours; after it expires, log in again and update `TOKEN`.

Every request with a body must carry Content-Length. Chunked uploads (Transfer-Encoding: chunked, e.g. curl -T -) are rejected with 411 before the handler runs; curl -d and curl --data-binary @file.json are fine. The per-request cap is 69 MiB (413). Bodies far above the 69 MiB cap may surface as a connection reset rather than the 413 response.

Per-category fields come from `describe_category` or the docs site category pages. Full endpoint
reference: [api-reference](https://billgone.github.io/kailash/api-reference/). Driving the API
without any client, and generating your own client from the OpenAPI spec:
[rest-api](https://billgone.github.io/kailash/clients/rest-api/).

## MCP tools — mapping intent to tools

The server exposes 16 self-describing tools whose schemas explain their own parameters: discovery
(`list_categories`, `describe_category`, `list_instances`), slot lifecycle (`acquire_slot`,
`release_slot`, `provision_slot`, `snapshot_slot`, `restore_snapshot`, `delete_snapshot`), query
(`list_slots`, `list_snapshots`, `get_slot_health`, `get_slot_logs`, `get_slot_stats`), audit
(`get_slot_history`, `search_audit_events`). `describe_category` is the authoritative per-resource
doc — field list with constraints, copy-paste acquire example, credential usage.

> Client note (2026-11-17, remove once ZCode fixes it): ZCode (0.16.x) may inject fewer tools than
> the server exposes (observed: 14 of 16; as of 2026-11-27 the missing one is `delete_snapshot`); the
> server itself always exposes all 16. If a tool you need is missing from your toolset, call it
> over REST instead — e.g. `POST /api/slots/{id}/snapshot` for `snapshot_slot`.

What a schema cannot tell you is which tool a sentence needs:

- "clean up yesterday's leftover postgresql slots" → `list_slots {category: "postgresql", callerRun: "<yesterday>"}` → `release_slot` each
- "give me a MySQL 8.4 to experiment with" → `describe_category {category: "mysql"}` → `acquire_slot {category: "mysql", timeoutSeconds: 900, specJson: "{\"version\": \"8.4\"}"}`
- "the acquire timed out / response was lost — retry without creating a second slot" → pass `idempotencyKey` (1-128 printable ASCII characters) on `acquire_slot`: resending the SAME key with an UNCHANGED spec returns the existing slot instead of creating a second one; the key frees up once the slot is released (same key with a changed spec is a `400 SLOT-1025` naming the bound slot). The key is a top-level `acquire_slot` argument, never a field inside `spec`/`specJson` — a key placed there is rejected with `400 SYS-3007` naming the unknown field
- "reset this slot to how it started" → `restore_snapshot {snapshotId}` (data-level rollback of its own source slot — tables created after the snapshot are kept; ALTERed tables fail on column mismatch); a *new* slot from that snapshot → `acquire_slot` with `snapshotId`
- "delete this snapshot / reclaim template quota" → `delete_snapshot {snapshotId}` (the only reclaim path for template snapshots — no TTL, nothing evicted automatically)
- "who created this slot" → `get_slot_history {slotId}` or `search_audit_events {slotId}`

Slots acquired via MCP carry `callerApp=kailash-mcp` (`callerRun` defaults to today's date) —
filter on these when cleaning up so you never touch slots owned by a running test batch.

## Which resources exist

Eleven categories ship out of the box: postgresql, elasticsearch, redis, redis-ns, redis-pinned,
hatchet, minio, mysql, chrome, demo (in-memory, zero containers — for integration/learning),
rabbitmq. Do not memorize
their spec fields: `list_categories` shows what is enabled at runtime (versions, instance counts,
capacity), and `describe_category {category}` returns the authoritative doc for one — generated
from each plugin's self-description, so it never drifts from the code. The docs site category pages
carry the long-form detail.

## Plugin SDK — teaching kailash a new category

A plugin adds one resource category with **zero changes to the kailash core**: one Maven aggregator
with two nested modules producing two jars — an **sdk jar** (contract: `SlotSpec`/`SeedSpec` DTOs +
`SpecModule` report) and a **driver jar** (runtime: the `SlotDriver` implementation + Spring
auto-configuration). Discovery uses two standard mechanisms and nothing else: `SpecModule` via
`ServiceLoader` (`META-INF/services/...` in the sdk jar), the driver bean via Spring Boot
auto-configuration (`AutoConfiguration.imports` in the driver jar). Third-party jars mount read-only
at the agent's `/plugins`; the eleven first-party plugins ship inside the `kailash-agent` image (the
engine image is driver-free). Both load
on restart only — no hot reload.

Drivers never start or manage containers: infrastructure instances are declared in the owning agent's
`agent.yml` and resolved by name at runtime. New categories start disabled
(`kailash.plugin.<cat>.enabled` defaults to false) — enable before the first acquire.

Authoring a plugin is its own workflow: use the **`kailash-plugin-dev` skill** for the full SPI
contract, packaging rules and test setup; the authoritative reference is the docs site
[Plugin Development](https://billgone.github.io/kailash/plugin-development/anatomy/) section, and
`kailash-plugin-demo` (in-memory, zero containers) is the template to copy from.

## Diagnosing problems

Two ways in, same API: the MCP tools above, or direct REST with curl (`http://<kailash-host>:<port>`,
Bearer auth) when no MCP client is at hand. Work the questions in order:

1. **Is the server up?** `curl -s http://<host>:<port>/actuator/health` (anonymous). Connection refused
   → the stack is down; ask the operator to start it. Nothing client-side fixes a down server.
2. **Which layer failed?** MCP connectivity (below), an API error code (table), or the resource behind
   the slot (slot health/logs/stats, or its history trail).
3. **What does the slot say?** `get_slot_health` / `get_slot_logs` / `get_slot_stats` (MCP) or the probe
   endpoints (REST) tell you whether the *resource* behind the slot is healthy, separately from kailash
   itself. `get_slot_history` / `GET /api/slots/{id}/history` reconstructs the full trail.

### API error signatures

| You see | It means | Do |
|---|---|---|
| `400 wxcount.validation.failed` | spec missing a required field / illegal value (`timeoutSeconds` absent, `callerApp`/`callerRun` over 64 chars) | cross-check the field list with `describe_category`; the message names the rejected field |
| `400 SLOT-1025 kailash.slot.spec_field_invalid` | a spec field failed validation (TTL 0 / negative / above the cap, identifier whitelist, credential shape, ...) | read the message — it carries the field, the rejected value and the expected rule (verbatim, e.g. `timeoutSeconds must be in [1, 3600], got: 0`); fix the value; cap = `kailash.slot.max-timeout` (default 1h) |
| `400 SLOT-1008 CATEGORY_DISABLED` | category exists but is disabled (plugins start disabled by default; the reference stack enables them) | a ROOT user enables it (`POST /api/categories/{cat}/enable`) — outside MCP's scope |
| `409 SLOT-1002` | a state conflict that will not heal by itself (e.g. disable with active slots) | resolve the conflict; do not blind-retry |
| `409 SLOT-1017 SLOT_TRANSITIONAL` | another operation is in flight on the slot (allocating/provisioning/releasing/...) | back off and retry the same request — it heals itself |
| `409 SLOT-1021` | acquire-with-snapshot found no candidate on the snapshot's owning side | it refuses rather than re-home; check instance health or release the source slot's constraints |
| `409 SLOT-1022` | placement conflict (tenant sites exhausted / group-pinned instance unavailable / provider quota) | the response `message` names the concrete cause — read it before retrying |
| `503 SLOT-1010 NO_AVAILABLE_INSTANCE` | no healthy registered instance (for the requested version), or none declared at all | `GET /api/categories/{cat}/instances`; a DOWN instance recovers via the agent's next healthy heartbeat report, a moved/rotated one needs an `agent.yml` edit + agent restart |
| `503 SLOT-1015 NO_CAPACITY` | healthy instances exist but all are full | release leaked slots, or declare more instances in the agent's inventory |
| `503 AGENT-1003 kailash.agent.disconnected` | the slot's owning agent is offline (WebSocket down, split deployments) | fail-fast by design; it heals when the agent reconnects — ask the operator |
| `422 AGENT-1004 kailash.agent.message_too_large` | a split-deployment channel message exceeds 8 MiB (UTF-8); `args = [bytes, limit, target]` where `target` names the operation type (`ACQUIRE`, `PROVISION`, ...), and `bytes` is normally a worst-case shell estimate (upper bound) for acquire, except that when the seed alone exceeds the limit the early rejection reports the seed's exact serialized size (a lower bound on the complete message); for provision it is the real size | the request was not sent and the agent stays online; reduce the seed/spec size and retry — do not retry unchanged |
| `502 AGENT-1005 kailash.agent.response_too_large` | the agent response exceeds 8 MiB (UTF-8); `args = [bytes, limit, target]` where `target` names the operation type | the instruction may already have executed; check the slot/resource state before retrying — the agent stays online |
| `411 SYS-3007` | the request body was sent chunked (`Transfer-Encoding: chunked`) with no `Content-Length` | send the body with a known length — `curl -d`, `curl --data-binary @file.json`; never stream it (`curl -T -`) |
| `413 SYS-3007` | the request body exceeds the 69 MiB per-request cap (checked before the handler runs) | shrink the body; split deployments also have a lower 8 MiB agent-channel cap (`AGENT-1004`) |
| `404` on a slot that worked minutes ago | its TTL expired and the sweeper reclaimed it (or someone released it) | size `timeoutSeconds` to the real need; release proactively |
| `410 SLOT-1016` on the Chrome relay | the slot behind the relay expired | same as above — re-acquire |
| `403` on release | the slot belongs to someone else (ownership isolation) | ask the owner to release it, or a ROOT user |
| `501 SLOT-1020` | the category deliberately does not support that operation (e.g. chrome snapshots) | by design — not a bug |
| `501 SLOT-1023` | the category does not support the logs probe (e.g. chrome slots) | by design — not a bug |

### MCP connectivity

- **All MCP tools unreachable**: the kailash stack is down → confirm with the health curl above; the MCP
  server is embedded, so a fully down stack takes it with you — fall back to container logs + curl and
  ask the operator.
- **Errors mentioning session / "Session not found"**: not possible anymore — the endpoint is
  stateless (see above). A kailash restart never invalidates your connection; if tools are
  unreachable after a restart, treat it as the stack being down (health curl above).
- **MCP connects but returns 401**: the token expired or was revoked (server lifetime: 12 hours) —
  log in again via `POST /api/auth/login`, replace `Authorization` in your MCP config, and restart
  the agent session. If login itself returns 401, the username or password is wrong.
- **MCP unreachable after the stack switches to external auth mode**: external mode only accepts Bearer
  tokens issued by IAM — they do not come from the local `/api/auth/login` endpoint. This guide assumes
  local mode (the deployment default); switching to external changes the token source, not the Authorization header shape.

### Instance health, explained

Health comes from the owning agent: it probes its own instances every heartbeat interval (default
10s) and reports the measured value, so "instance DOWN" shows up on the next report (~10s) and
recovers automatically on the next healthy one. If the whole agent is offline (its WebSocket is
down), all its instances are DOWN until it reconnects and re-registers. For a permanently moved
resource or rotated credentials, edit the agent's `agent.yml` and restart the agent — registration is
a declarative full-replacement upsert, not a REST call.

### Cleaning leftover slots

`list_slots` (filter by callerApp/callerRun/createdAt) → `release_slot` each. Only clean
`callerApp=kailash-mcp` slots or batches confirmed dead (old `callerRun` dates); **never touch slots
acquired by a running test suite**. Release always deprovisions the underlying resource too.

## Docs & references

- **Official docs site (English + Simplified Chinese)**: https://billgone.github.io/kailash/ — quickstart,
  concepts, one page per category, clients, guides (JUnit IT / pytest fixtures / credential groups /
  seeds & snapshots / chrome tunnel / web UI), administration, plugin development, API reference, and a
  symptom-first FAQ. When this skill and the docs site disagree, the docs site wins.
- **`describe_category` is the never-drifting per-resource doc** — generated from each plugin's
  self-description, so prefer it over any memorized field list.
- **Docs site source**: `kailash/docs-site/` in the kailash repo (MkDocs Material) — preview
  `python3 docs.py serve`, gate `python3 docs.py check`.

## Boundaries (do NOT do)

- Admin operations are not in MCP: category enable/disable, user management, deleting hatchet tenants — point the user to the curl/docs path instead of working around it. The instance inventory is not an API at all: it is the owning agent's `agent.yml` (operator-side file, declarative).
- Slots have a TTL (max 1h) and are auto-reclaimed — but release proactively after use; don't treat TTL as the default cleanup.
