# Redis Isolation Tiers

Choose a Redis category based on whether you trust the client and how much
freedom its Lua scripts need. `redis` connects directly, `redis-pinned` fixes
the database through a proxy, and `redis-ns` adds key prefixes through a proxy.
Existing clients needn't migrate; if you do switch, the connection changes are
listed below. For parameters, see [Redis](../categories/redis.md),
[Redis (Pinned)](../categories/redis-pinned.md), and
[Redis (Namespace)](../categories/redis-ns.md).

## The three answers to one question

- **`redis` — the client selects the db.** Each slot gets a db index and a
  dedicated ACL user. The ACL restricts commands, but the user can still switch
  databases with `SELECT <other-db>`. This category requires trusted clients to
  use their assigned db; db access isolation is not enforced server-side.
- **`redis-pinned` — the proxy fixes the db.** The proxy routes all slot
  connections to the assigned backend db. Keys remain unchanged; only channels
  are rewritten. The proxy handles `SELECT` locally without forwarding it, and
  the backend ACL also denies the command.
- **`redis-ns` — the proxy adds a prefix.** The proxy adds `1|<slotId>|` to
  keys and channels before accessing the backend and converts the corresponding
  names in commands, replies, and transactions. Backend ACLs restrict access to
  other slots' data, but Lua scripts can still enumerate their key names, as
  explained below.

All three categories use dedicated slot ACL users, server-generated passwords,
and username + password AUTH. Acquire clears the assigned resource; release
removes the resource and credentials. Their security requirements differ:
`redis` is for trusted clients, while `redis-pinned` and `redis-ns` use proxy
routing and backend ACLs to restrict access. The namespace category still allows
script-side key-name enumeration. These mechanisms do not protect against the
instance host operator or kailash administrator and do not replace backend
network access controls. None limits per-slot CPU, memory, connections, or QPS.

## Side by side

| | `redis` | `redis-pinned` | `redis-ns` |
| --- | --- | --- | --- |
| You connect to | the Redis instance | a proxy's data port | a proxy's data port |
| Key isolation | db index — the client selects the correct db | db pinned in the route; `SELECT` answered locally, backend denies it | physical prefix `1|<slotId>|`, rewritten both ways |
| Key names on the wire | yours | yours (unchanged) | prefixed (hidden from you) |
| Channel isolation | you concatenate the `channelPrefix` the response gives you | proxy rewrites channels | proxy rewrites channels |
| `channelPrefix` in responses | `kg_<8hex>` | `null` | `null` |
| `resourceName` | db index, e.g. `"3"` | db index, e.g. `"3"` | the slotId |
| db in client URL | required (`/3`) | ignored | ignored |
| `EVAL` / `EVALSHA` | available | **registered Lua rules only** — Redisson's script families are pre-registered; anything else is rejected | available — scripts can enumerate other slots' key *names* and counts, never their values |
| `PUBSUB` management queries | available | denied (direct and inside Lua) | denied (direct and inside Lua) |
| `MULTI` / `EXEC` | available | available | available |
| Capacity per instance | 16 (db indexes 0–15) | 16 (db indexes 0–15) | operator-declared (no db-index ceiling) |
| BYOC (agent-registered instances) | supported | not offered | not offered |

## Choosing a tier

- **Stay on `redis`** when your consumers are trusted code doing normal
  test work and the 16-per-instance ceiling is fine. It is the only tier
  with zero proxy in the path and zero restrictions on scripts; it is also
  the only tier whose isolation is not server-enforced.
- **Move to `redis-pinned`** when slot credentials may be held by
  untrusted code and data confidentiality must be enforced server-side,
  *and* your Lua usage is Redisson-shaped (locks and friends) or
  script-free. The registered-rules-only EVAL is the price of "keys are
  never rewritten": the proxy cannot tell a script's `KEYS[2]` from a
  channel, so it refuses to guess.
- **Choose `redis-ns`** when you need server-enforced access restrictions and
  arbitrary Lua scripts or more than 16 slots per instance, and can accept
  other slots' scripts seeing your key *names* but not their values. This
  limitation comes from Redis ACLs not filtering script return values.
- If neither trade is acceptable, run separate instances — isolation by
  deployment is always the fourth option.

## What migration involves

Switching from `redis` to either proxy category mainly changes connection
setup and command usage. You can keep the acquire/release flow:

1. **Change the `category`** in the acquire spec. Field shape is the same:
   a `seed.entries` list of `key`/`value`/`ttlSeconds` (ns expects logical
   keys — no prefix).
2. **Point the client at the response's `urls`** — the target is now the
   proxy (`redis://<host>:<proxy-port>`, no `/db` segment on either proxy
   tier). Drop any `SELECT` logic: both proxy tiers answer `SELECT` locally
   (`+OK`) and
   it never reaches the backend (the pinned tier routes to one fixed db; the
   ns tier keeps everything in db0 — an in-script `SELECT` is additionally
   denied there by the backend ACL).
3. **Delete the channel-prefix plumbing.** On `redis` you concatenate
   `connection.channelPrefix` into your channel names; on both proxy tiers
   the connection carries no channel prefix and you use bare channel names —
   the proxy namespaces them.
4. **Re-check every Lua script** if moving to `redis-pinned`: anything
   outside the pre-registered Redisson families fails with
   `ERR lua script is not registered` until an operator registers a rule
   for it. On `redis-ns` scripts run, but audit them for the key-name
   boundary.
5. **Release as usual.** Release is identical on every tier — the proxy
   routes and the backend data are torn down with the slot.
6. **Snapshots do not cross tiers.** A snapshot taken on one tier restores
   into slots of that tier (same-category rollback and distribution); plan
   a data reload if you need to move a dataset across tiers.

Nothing about ownership, TTLs, the sweeper or the probe endpoints changes —
those are category-independent ([Slots & Lifecycle](slots-lifecycle.md)).
