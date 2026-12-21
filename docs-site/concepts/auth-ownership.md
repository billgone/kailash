# Auth & Ownership

To use a shared Kailash deployment, get your own account and check what it
can access. Test users, administrators, and data-plane agents have different
permissions; being on the same team doesn't grant access to each other's slots.
Here's how local accounts and resource ownership work.

## Local authentication

**`local` (default)** — kailash manages its own accounts. There is one seeded
`root` user (its password comes from the `KAILASH_ROOT_PASSWORD` environment
variable; kailash refuses to start without it), and ROOT creates further USER
accounts for people and AGENT accounts for data-plane processes via the API.
Every `/api/*` request is authenticated; the login endpoint itself,
`/actuator/health`, and `/v3/api-docs` are anonymous. `/actuator/metrics` and
`/actuator/prometheus` require ROOT. Authenticate in this order:

1. Call `POST /api/auth/login` with the account's username and password. The
   response contains a Bearer token.
2. Send `Authorization: Bearer <token>` on every protected request. The token
   is valid for `kailash.auth.token-ttl` (default **12 hours**). When it expires,
   log in again and use the new token; a `401` does not trigger automatic
   re-login or replay the request.
3. Call `POST /api/auth/logout` with the same Bearer header to revoke the token
   early. Only the token's SHA-256 is stored, and expired tokens are purged by a
   periodic sweep.

**HTTP Basic is disabled by default.** Set
`KAILASH_AUTH_BASIC_ENABLED=true` only when deliberately testing the Basic
channel itself; normal API clients must use the Bearer flow above.

The server keeps each token's identity in an in-memory cache. That cache entry
is dropped immediately after `POST /api/auth/logout`, a password change, deleting
the user, or a profile update. You can turn the cache off with
`kailash.auth.bearer-cache.enabled=false` if you ever need to.

That cache has two boundaries. It is per-process: kailash currently supports
single-instance deployments only, and cross-instance invalidation (a logout on
instance A also expiring the token on instance B) is not implemented — one of the
reasons multi-instance deployments are not supported yet. The cache also does not
watch the database: if you revoke or edit tokens by writing directly to the meta
database (bypassing the API), the running engine keeps serving the cached identity
until the entry expires — at the latest when the token TTL (default 12h) ends;
restarting the engine drops it. Logout, password change, account deletion, and
profile updates through the API drop the cache entry as soon as their transaction
commits. If you need frequent direct database edits, turn the cache off with the
environment variable `KAILASH_AUTH_BEARER_CACHE_ENABLED=false`; in container
deployments the service must be recreated for a new variable to take effect
(`docker compose restart` does not recreate the container, so the new value never
gets in).

The login endpoint and the optional Basic channel are enumeration-safe: a wrong
password and a nonexistent user return the identical `401 AUTH-1002` and take the
same time. An expired, revoked, or unknown Bearer token returns `401 AUTH-1003`.

In local mode, CDP (Chrome DevTools Protocol) clients that cannot set
WebSocket request headers may use `?token=<bearer>`, but **only on CDP paths**:
the WebSocket upgrade `/api/slots/{slotId}/cdp` and the
`/cdp/json/version|list` discovery endpoints. Other authenticated REST endpoints
require the `Authorization` header and return 401 without it. Do not put tokens
in those endpoints' URLs.

## Observability endpoints

`/actuator/health` and `/v3/api-docs` stay anonymous so liveness probes and
OpenAPI client generation keep working without credentials.
`/actuator/metrics` and `/actuator/prometheus` are ROOT-only: a request without
credentials receives 401, while an authenticated USER or AGENT receives 403.
Prometheus collectors must send a ROOT Bearer token in the
`Authorization: Bearer ...` header; do not configure them with an ordinary
USER or AGENT token.

## Browser security headers

Every response carries `Referrer-Policy: no-referrer`,
`Permissions-Policy: camera=(), microphone=(), geolocation=()`, and
`Strict-Transport-Security: max-age=31536000`. HSTS only takes effect when
clients reach kailash over HTTPS; deployments must terminate TLS in front of
the service and continue to enforce HTTPS there.

The Content Security Policy includes `object-src 'none'; base-uri 'self';
frame-ancestors 'none'`. The SPA loads only external scripts and does not require
`unsafe-eval`; the brand SVG is loaded as an image rather than inserted as
document HTML.

The management UI still stores its Bearer token in `localStorage`, so these
headers and text-rendering safeguards do not eliminate XSS risk. Any script
that executes in the management origin can read that token. Hostile slot names,
error messages, and URL values are covered by frontend regression tests, and
the dependency audit fails on known vulnerabilities. The Maven test phase and the
daily UT web task run both full and production dependency audits before lint and
unit tests, so an audit failure fails the build. Neither control makes
`localStorage` safe against arbitrary script execution.

`/api/*` and `/actuator/*` responses also carry `Cache-Control: no-store`.
Static SPA resources do not receive this header, so their normal caching
behavior is preserved.

## ROOT, USER and AGENT

Use an AGENT account, not USER, for a standalone CDP relay or `kailash-agent`.
Give each agent process its own account: instance ownership, operation claims,
and heartbeats use the username to identify it. Agents can run beside the
engine, on your LAN, or on your own machines (BYOC, bring-your-own-compute).
The embedded agent instead runs inside the engine JVM.

| API area | USER | AGENT | ROOT |
| --- | --- | --- | --- |
| Slot day-to-day: acquire, provision, release, snapshot, restore — **own** slots/snapshots only | yes | — | yes |
| Category discovery and read-only instance lists | yes | yes | yes |
| Other read-only views: slot lists (own), `/api/users/me` | yes | — | yes |
| Dataplane `authorize` | yes, subject to slot ownership | yes, subject to the same checks | yes |
| Dataplane `alive` | — | yes | yes |
| Agent WS channel (`agent-ws` handshake / notify / reverse RPC) | — | yes | yes |
| Login/logout and token self-management | yes | yes | yes |
| Actuator `/actuator/metrics` and `/actuator/prometheus` | — | — | yes |
| User management: create / list / delete users, reset passwords | — | — | yes |
| Category enable/disable (`POST /api/categories/{cat}/enable\|disable`) | — | — | yes |

In `local` mode the full reference stack's `kailash-init-accounts` creates the AGENT
accounts with `POST /api/users` using `role=AGENT` — one for the standalone
CDP relay, one for the stack's data-plane agent. Each uses its account's
username/password at `POST /api/auth/login` and sends the resulting Bearer token.
A `401` is returned to the caller; the client does not automatically log in again
or replay the request. A fail-closed allowlist rejects every other `/api/*` path
for AGENT; it cannot acquire slots, manage users, or administer instances.

## Tenants

Every user account belongs to a **tenant** — the boundary placement uses to
pick instances (a USER's slots only land on own-tenant instances). A tenant is
an allocation boundary, not a permission escalation: slot ownership stays
per-user even inside one tenant. ROOT accounts are platform-level (no tenant)
and see everything.

A user's tenant id comes from the `tenantId` stored on the account row, set by
ROOT at account creation; ROOT-created accounts without a tenant live in the
built-in `default` tenant. Callers can never declare it in a request body.
AGENT accounts use the tenant on the service account, fixed at creation. A BYOC
agent's registration cannot self-declare tenant or pool; both are account
attributes.

## The clientId placement hint { #the-clientid-placement-hint }

The optional `clientId` on an acquire request (≤ 128 printable ASCII
characters) is
a **placement preference**, keyed as (tenant, clientId, category): repeated
acquires with the same id try to return to the same instance (useful when
several runners share one service account — give each runner its own
`clientId`). It is **not a security boundary**: it feeds no permission check,
and forging someone else's `clientId` can at most take over their affinity
preference *within the same tenant*. Affinity records are best-effort — they
expire after 24h without use and are rewritten when the target instance is
unavailable.

## Ownership isolation

Every slot records its owner (the acquiring user's id), and every snapshot
records the owner of the slot it was taken from. Operating on someone else's
slot — read or write — is `403 AUTH-1004`; a nonexistent slot returns `404`
before the ownership check. Snapshots use a different rule: another user's
snapshot and a nonexistent snapshot both return the same `404`, so snapshot
existence is not disclosed. ROOT can access every user's resources, and rows
without an owner are ROOT-only.

Internal system operations use the same permission rules: the timeout sweeper
reclaims expired slots under the system identity, which acts as ROOT — see
[Slots & Lifecycle](slots-lifecycle.md).

## IDs are unguessable

`slotId` and `snapshotId` are server-generated nanoIDs — a `slot-` / `snap-`
prefix plus 21 URL-safe characters, about 126 bits of entropy, comparable to a
UUID v4 but shorter. Clients never choose ids, and guessing another user's id
is not a realistic attack. Slot ownership checks return `403` for another
user's existing slot, while snapshot reads hide both foreign and unknown ids
behind the same `404`.

## What's next

The quota rules that apply per owner are in [Snapshots](snapshots.md); the
credential groups that let your own slots share one login are in
[Specs & Credentials](specs-credentials.md).
