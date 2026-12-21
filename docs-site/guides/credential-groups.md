---
tags: [guide]
---

# Credential Groups

If your app accepts one username/password pair but tests need several
resources, you needn't change the app's configuration scheme. Supply
`requestedCredentials` to share an account among eligible slots. Groups are
identified by category, instance name, tenant, and username. Start with the
example below; grouping and counters are covered in
[Specs & Credentials](../concepts/specs-credentials.md).

## When you need a group

By default, each slot gets an independently generated account. If the
application under test has **one** configured username/password pair for both
PostgreSQL and MinIO, pass the same `requestedCredentials` in both acquire
requests. Each category creates a separate credential group with the same
username and password; the two slots do not share one group. The application
can use that pair to connect to both resources.

## How to write it

Add `requestedCredentials` with `username` + `password` to each spec that
should share the login:

The Kailash API curl examples require `curl` and `jq`. Replace `<user>` and `<password>` with your Kailash account credentials. The token is valid for 12 hours; log in again after it expires.

```bash
TOKEN=$(curl -sS -X POST http://<your-host>:48080/api/auth/login \
  -H 'Content-Type: application/json' \
  -d '{"username":"<user>","password":"<password>"}' | jq -r .token)

curl -sS -H "Authorization: Bearer $TOKEN" -X POST http://<your-host>:48080/api/slots \
  -H 'Content-Type: application/json' \
  --data @- <<'JSON'
{"spec":{"category":"postgresql","schemaSuffix":"app",
          "callerApp":"my-suite","callerRun":"run-001","timeoutSeconds":900,
          "requestedCredentials":{"username":"it-suite","password":"<group-password>"}}}
JSON

curl -sS -H "Authorization: Bearer $TOKEN" -X POST http://<your-host>:48080/api/slots \
  -H 'Content-Type: application/json' \
  --data @- <<'JSON'
{"spec":{"category":"minio","bucket":"uploads",
          "callerApp":"my-suite","callerRun":"run-001","timeoutSeconds":900,
          "requestedCredentials":{"username":"it-suite","password":"<group-password>"}}}
JSON
```

Both responses return `credentials.username = "it-suite"` and your chosen
password. Configure each resource's URL separately: PostgreSQL sets the schema's
`search_path`, while MinIO requests use the corresponding bucket. Credentials
can have the same values, but addresses and resource names still come from each slot.

## Rules that matter

- **Group creation sets the password.** The first acquire for the group's
  username creates the account with your supplied password. Later joins need
  that same password; a mismatch returns `400` without replacing it.
- **Groups are keyed per category, per instance, and per tenant.** `it-suite`
  on PostgreSQL and `it-suite` on MinIO are two groups that happen to share a
  username and password — which is exactly the "one login" effect you want.
  The same username on two instances or across different tenants (platform/ROOT
  uses its own namespace) are isolated groups: a tenant cannot join another
  tenant's group or probe its password.
- **On a shared physical instance, the underlying account name is unique.** The
  group ledger is tenant-isolated, but the account created on the instance is
  not — it is unique per physical instance. If a username is already held by
  another tenant (or by infrastructure) on the same shared instance (for
  example a provider-pool instance serving several tenants), an acquire with
  that username is rejected with `400 ... already exists on the instance`
  instead of overwriting the existing account. That message says only that the
  name is taken on that instance — it never reveals or depends on the other
  group's password, and each tenant on its own instance can use the same
  username freely.
- **Weak passwords and brute-force attempts are rejected.** New groups reject
  passwords on the built-in top-100 weak-password list with `400`. Five password
  errors for the same `(tenant, category, instance, username)` in the last five
  minutes lock join requests. A successful join before lockout clears the
  counter. Once locked, even a correct password is rejected until fewer than
  five errors remain in the sliding window. Lockout returns the same `400` as
  a mismatch; it is not a fixed five minutes after the fifth error.
- **Reserved names and internal prefixes are blocked.** `requestedCredentials.username`
  rejects reserved infrastructure account names (`root`, `admin`, `elastic`,
  `postgres`, `kailash`, `default`, etc., case-insensitive) and
  internal derived prefixes (`ku_`, `kr_`, `kg-`, `ku-`, `kp-`, `kg_`) with `400`.
- **A group pins its slots to one instance.** The shared account physically
  exists on one instance, so every slot of the group lands there; group
  capacity is that one instance's capacity. See
  [Instances & Placement](../concepts/instances-placement.md).
- **Not every category supports groups.** `postgresql`, `elasticsearch`,
  `minio`, `mysql` and `rabbitmq` do; `redis`, `hatchet`, `chrome` and `demo`
  answer any non-null `requestedCredentials` with a fail-fast `400` — never a
  silent ignore.
- **The last slot release removes the group account.** The engine joins a
  group at acquire, confirms the count after infrastructure account creation,
  and decrements it at release. At zero, the account or role is deleted; it is
  retained while other group slots still use it.

## Cleaning up

Release each slot, or let the client fixture's teardown do it. The last
release brings the count to zero and removes the account; no separate
"delete group" operation is needed.

## What's next

Resetting shared state between tests of a suite is covered in
[Seeds & Snapshots](seeds-and-snapshots.md); per-category privilege flags that
interact with groups (e.g. PostgreSQL's `createSchemaPrivilege`) are on the
[Categories](../categories/postgresql.md) pages.
