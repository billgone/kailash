# Specs & Credentials

For most acquires, choose a category, identify your test run, and set a
lifetime. The three optional fields below become useful when you need fixed
credentials, control over resource creation, or a particular MySQL version.
They belong in the acquire `spec`; resource-specific options such as schema
suffixes are listed on each category's page.

## One spec, many categories

`SlotSpec` is a polymorphic type: the JSON `category` discriminator decides
which plugin DTO your spec is parsed as (`"category": "postgresql"` → the pg
plugin's spec, and so on). The engine knows no concrete spec class itself —
each plugin registers its DTOs at startup — which is why adding a category
never touches the engine. Every spec carries the common base fields
(`callerApp`, `callerRun`, `timeoutSeconds`) plus its category-specific ones,
and three **optional** engine-wide fields described below.

## `requestedCredentials` — join a credential group

If your application accepts only one set of credentials, pass `username` and
`password` in `requestedCredentials`. Slots using that username within the
same category, instance, and tenant join one credential group and share its
infrastructure account. Omit the field to get a newly generated account per slot.

Rules that matter:

- The first acquire with a given username **creates** the group with the
  password you passed; later acquires with the same username must present the
  **same** password, or the request is rejected with `400` — a group can never
  have two passwords.
- Groups are per category, per instance **and per tenant** (`tenantId`;
  platform/ROOT runs in its own namespace): the same username on two instances
  or in two tenants is two different groups. A tenant can never join another
  tenant's group, and no request ever exposes another tenant's
  password-verification signal. One boundary lives below the ledger: the
  underlying account is unique per physical instance — on a shared instance
  (for example a provider-pool instance) a name already held by another tenant
  is rejected with `400 ... already exists on the instance` (anti-overwrite),
  never silently shared. Because the group's account physically exists on one
  instance, all group slots are pinned there (see
  [Instances & Placement](instances-placement.md)).
- New groups reject passwords on the built-in top-100 weak-password list with
  `400`. Five password errors for the same `(tenant, category, instance, username)`
  in the last five minutes lock join requests. A successful join before lockout
  clears the counter. Once locked, correct passwords are also rejected until
  fewer than five errors remain in the sliding window. Lockout and mismatches
  return the same `400`.
- Reserved infrastructure account names (`root`, `admin`, `elastic`,
  `postgres`, `kailash`, `default`, …) and internal derived prefixes (`ku_`,
  `kr_`, `kg-`, `ku-`, `kp-`, `kg_`) are rejected as
  `requestedCredentials.username` with `400`.
- Support matrix: `minio`, `postgresql`, `elasticsearch`, `mysql` and
  `rabbitmq` support groups. `redis`, `hatchet`, `chrome` and `demo` do not —
  a non-null `requestedCredentials` there is a fail-fast `400`, never silently
  ignored.

## `precreateResource` — when the resource is created

A tri-state Boolean controlling whether the driver creates the primary
resource (schema, bucket, index…) at acquire time:

- `null` (omitted) — the driver default. For Elasticsearch that is "create the
  index only if `indexConfig` is given"; for MinIO "do not create the bucket";
  for PostgreSQL/MySQL/hatchet/RabbitMQ the resource is always created because
  the application consumes it directly.
- explicit `true` / `false` — consumer override.
- Drivers that cannot honor an override fail fast with `400` rather than
  ignoring it: `redis` has no resource entity at all, `chrome` and `demo` have
  no primary-resource semantics, and the always-created categories reject
  `false`.

## `version` — pick a resource version

Set `version` when you need a particular release, such as MySQL `"8.4"`.
The engine validates it against agents' reported `supportedVersions()` and
selects only healthy matching instances. `null` skips version filtering.
See [Instances & Placement](instances-placement.md) for the full selection rules.

## Credential group lifecycle

Acquire and release slots as usual; you don't need to maintain group membership
yourself. The control plane stores each slot's foreign key to its group, the
slot's leave timestamp, and the group state; the driver manages the account in
this order:

1. **join** — at acquire, the driver receives `CREATE`, `REUSE`, or
   `IN_PROGRESS`. `CREATE` makes this slot the creator of a `PENDING` group;
   `REUSE` uses the existing account; `IN_PROGRESS` means another slot is
   creating or releasing the account, so no DDL runs and the acquire is retried
   later.
2. **confirm** — after the creator successfully creates the account, `confirm`
   changes the group from `PENDING` to `ACTIVE`.
3. **leave** — at release, `leave` writes `credential_group_left_at`; it does
   not clear the slot's `credential_group_id`, which remains until the slot row
   is deleted. The last-member check counts only linked slots whose leave
   timestamp is null and whose status is not `FAILED`. If other members remain,
   the account stays. If this was the last member, the group enters `RELEASING`,
   rejects new joins, and the driver removes the account or role before the slot
   row and empty group are deleted. If release fails after leaving the group,
   the slot becomes `FAILED`, the group remains `RELEASING`, and the sweeper
   retries cleanup.

Successfully releasing the final slot therefore removes the shared account and
group. Failed releases are retried by the sweeper; this is not an absolute
guarantee that no orphan can exist between a failure and successful cleanup.

## Random resource names and dedicated credentials { #the-random-name-per-slot-credential-paradigm }

Across the data-plane plugins the same isolation pattern repeats:

- the driver generates a **random resource name** — for example, PostgreSQL
  schemas use `kg_<8hex>` plus an optional suffix, where `<8hex>` is eight
  random hexadecimal characters;
- the slot gets **its own credentials** (a dedicated database role, an ACL
  user, a token), never the instance admin account;
- extra privileges are **not granted by default** — drivers expose explicit
  request flags (PostgreSQL's and MySQL's `createSchemaPrivilege`) that stay
  off unless you ask, so a slot can do exactly what the test needs and no
  more. Elasticsearch no longer has such a flag: its template capability is
  declarative (`templates` installed by kailash, the slot user gets no cluster
  privileges) — see the [Elasticsearch category](../categories/elasticsearch.md).

The admin side of the channel is locked down the same way. What an instance
declaration in the owning agent's `agent.yml` calls
`admin-username`/`admin-password` should be a **least-privilege account** —
just enough to manage the slot resources under its prefix and create/drop slot
accounts (for example PostgreSQL gets `CREATEROLE` + database-level `CREATE`,
not `SUPERUSER`). Declaring a true superuser works, but it hands the
long-running agent far more power than slot lifecycle needs. hatchet and
rabbitmq are the documented exceptions — neither upstream
offers a finer permission model.

## What's next

What a snapshot preserves of all this — data, DDL, but not credentials — is
covered in [Snapshots](snapshots.md).
