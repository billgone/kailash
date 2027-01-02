---
tags: [guide]
---

# Web UI

To inspect a slot, check a connection, or acquire a resource manually, you
don't need a script. Open `http://<your-host>:48080/` for the management UI
bundled with Kailash—no separate deployment. It manages resources through
REST and uses hash-based routing in a single-page application (SPA).

## Signing in

![The sign-in page](../assets/images/ui-login.png)

Sign in with the username and password of your kailash account. The top-right
menu of every page carries the language switch, a dark-mode toggle, and your
profile (own nickname/password) and sign-out.

The management UI is for **USER and ROOT**, not AGENT service accounts. Both
user roles can access **Slots**, **Snapshots**, and **Instances**; USER sees
instances in its own tenant. **Categories**, **Users**, and **Audit** are
ROOT-only pages; USER is redirected to Slots when opening them. AGENT access
to some read-only APIs does not imply access to the management UI. See
[Auth & Ownership](../concepts/auth-ownership.md) for the full rules.

## Slots: the landing page

![The slots list](../assets/images/ui-slots.png)

After signing in, you'll see your slots; ROOT sees all. Search by id, resource
name, or connection URL, or narrow the paged list by category, state, owner,
caller app, and caller run. Each row has a TTL countdown and these actions:

- **probe** — a drawer with the slot's health, logs and stats;
- **provision** — apply a seed to an `ALLOCATED` slot (shown only in that
  state);
- **snapshot** — capture the slot into a snapshot (not offered for `FAILED`);
- **credentials** — the credentials dialog: connection URLs (plain keys —
  credential-carrying `Auth` keys are never shown by default), username and
  password, each individually copyable, the password masked until you reveal
  it;
- **history** — the slot's event trail;
- **connectivity test** — runs the slot's health check and reports the result
  (connected, or the failure detail);
- **release** — behind a confirm popover; drops the underlying resource.

## Acquiring a slot from the browser

![The acquire dialog](../assets/images/ui-acquire.png)

**+ Acquire Slot** opens a form that mirrors the acquire API: `callerApp` and
`callerRun` (required audit attribution), the category (only enabled ones are
offered, and `demo` is excluded), the category-specific fields (e.g. PostgreSQL's `schemaSuffix`,
Elasticsearch's `indexSuffix`/`indexConfig`/`templates`), `timeoutSeconds` (1–3600
seconds), and the advanced fields — `precreateResource`, `version`,
`requestedCredentials` and an inline JSON `seed`. Validation happens inline
(required fields, JSON well-formedness) before the request is sent.

## The other pages

- **Instances** — the read-only instance pool view: pick a category, see each
  registered instance's reported health, `activeSlots` (leased-slot count), capacity, and numeric
  gauges; expand a row for probe details. `activeSlots` is slots without
  a pool resource plus non-`READY` PostgreSQL pool resources; `READY` pool
  resources do not count, and other categories do not read the pool table.
- **Snapshots** — your snapshots with their source slot and age; restore one
  onto its slot. Deletion is not in the UI — use `DELETE /api/snapshots/{id}`.
  Default baseline snapshots are deleted automatically when their source slot is
  released; template snapshots (`autoDeleteOnRelease: false`) do not cascade and
  require this explicit delete (see
  [Seeds & Snapshots](seeds-and-snapshots.md)).
- **Categories** (ROOT) — every registered category with its enabled state,
  supported versions and sdk version; the toggle hot-switches a category
  (disabling one with active slots is refused with `409`).
- **Users** (ROOT) — create users (password min. 8 chars), change anyone's
  password, delete users (refused with `409` while they own active slots), or
  jump to a user's slots.
- **Audit** (ROOT) — the audit trail, as an event list and as stats.

## What's next

Once an operation works manually, put it in your tests. The [Clients](../clients/index.md)
chapter has examples for each language; the UI and your code use the same
resource-management APIs.
