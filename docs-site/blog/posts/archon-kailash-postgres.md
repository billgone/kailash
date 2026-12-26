---
date: 2026-12-18
slug: archon-kailash-postgres
tags: [case-study, postgresql, testing]
draft: true

---

# Archon and Kailash: less database lifecycle code, but a slower suite

Archon's PostgreSQL parity job is a useful test of what Kailash changes in
practice. We replaced hand-written scratch-database setup and teardown with
Kailash schema slots, kept the existing tests and CI sequence intact, and ran
both versions three times. The result is mixed: there is less test
infrastructure to maintain, but the converted suite became **35.465 seconds
slower at the median**.

This is a maintenance reduction, not a speed win.

## What we changed

The baseline was Archon commit
`0bfbe2e55a23bd6a469765f300b972c435d5f59d`, on the `postgres-parity` CI job. Its
14 test commands ran serially. At each resource point, test code opened an
administrative PostgreSQL connection and managed a scratch database with
`CREATE DATABASE` and `DROP DATABASE`.

We replaced **33 hand-written database lifecycle sites across 14 CI test
files** with one test-only helper,
`packages/core/src/db/postgres-kailash-test-resource.ts`. The helper uses
`kailash-client-ts@0.10.3` to acquire a real PostgreSQL schema slot and its
dedicated role, then checks `SELECT current_schema()` through node-postgres
before handing the connection URL to the test.

The tests still use real PostgreSQL, node-postgres (`pg`), and `Bun.SQL`. They
still run migrations and advisory locks. No SQLite, mock resource, or parallel
test runner replaced the database under test.

The change preserved:

- all **807** JUnit test elements in each round;
- all assertions and test timeouts;
- **17 → 17** skip markers, in the same files;
- the 14 step names, order, and commands;
- job dependencies and the existing job parallel structure;
- **zero production-code changes**.

The converted test files added 354 lines and removed 267. The new helper and
its unit tests add 1,184 lines, so this is not a claim that total line count
fell. The specific reduction is repeated lifecycle and administrative
connection code: one shared helper now owns configuration validation,
readiness, credential redaction, and the close-before-release order. Its 34
unit tests include cases where closing or releasing fails, verifying that
multiple errors are preserved in an `AggregateError` rather than swallowed.

The CI workflow changed only how `postgres-parity` obtains resources. Its
per-step PostgreSQL service and administrative URL were replaced by Kailash
configuration and a fail-fast preflight check. Other jobs were untouched.

## The suite became slower

Both phases ran all 14 commands for three complete rounds on the same local
machine:

| Round | Baseline | Kailash |
|---|---:|---:|
| 1 | 224.897s | 254.993s |
| 2 | 220.153s | 255.980s |
| 3 | 217.101s | 255.618s |
| **Median** | **220.153s** | **255.618s** |

The Kailash median was **+35.465s**. Every round had 807 tests, zero failures,
and zero skips. Across three rounds, Kailash recorded **538 acquires and 538
releases per round**, with zero acquire/release errors. Eight live listSlots
sweeps returned zero residual slots; two additional probe runs had successful
release events but no post-teardown listSlots verification.

Step 10, `Run Postgres workflow-store conformance`, explains most of the wall
clock change: its median rose from **190.580s to 223.139s**, or **+32.559s**,
about 92% of the total regression. That step acquires **501 per-test slots**
in each round.

That count does not mean we can multiply the acquire median by 501 and call
the result the regression. The baseline already paid its own `CREATE/DROP
DATABASE` cost inside step 10's 190.580s, and the acquire timing excludes the
rest of each test's work. The evidence establishes where the extra time
appeared, not a complete latency breakdown. If runtime is the deciding factor,
this measurement does not favor Kailash.

There is also a compatibility variable: the baseline used **PostgreSQL 17.12**,
while Kailash used **18.4 (Debian 18.4-1.pgdg13+1)**. This was not a same-version
comparison, and we do not treat the two versions as equivalent. Gate 0 did
verify that both `pg` and `Bun.SQL` reached the expected schema, ran migration
probes and advisory locks, and reported PostgreSQL 18.4 in the Kailash stack.

## Preparation feedback, with different units

The baseline started one local PostgreSQL container per round and polled
`pg_isready`. Its preparation times were 2.572s, 2.350s, and 2.314s: median
**2.350s once per round**.

For Kailash, the runner's stack-preparation field was 0.0s because the stack
was already running. The actual resource-preparation measurement happened
inside the suite: from acquire through a real `current_schema()` readiness
check for **538 resource points per round**. The per-round p50 values were
0.104s, 0.105s, and 0.104s; maxima were 0.174s, 0.187s, and 0.166s.

These measurements have different denominators: **one container startup**
versus **hundreds of individual resource acquisitions**. They cannot be
subtracted or presented as a same-unit speedup. They show that an individual
slot became ready quickly; they do not erase the slower end-to-end result.

## Local resource cost is not zero

The baseline phase ran one local PostgreSQL container. The Kailash phase ran a
local one-shot Kailash stack comprising **19 containers** on the same machine.
The recorded container peak is host-wide and includes unrelated containers,
so it is not a measurement-specific count either.

We therefore make no claim that this experiment reduced container count or
made total resource consumption zero. The maintenance benefit is specific:
the 14 test files no longer each implement database provisioning and cleanup.
A shared deployment may avoid running a one-shot stack for every test run,
but its resource usage was not measured here.

## Isolation means schemas, not databases

A Kailash PostgreSQL slot is a **schema with a dedicated role inside one shared
database**. `current_database()` does not change. Advisory locks share the
database-wide namespace, not a separate namespace per schema. Any test whose
correctness depends on database identity or database-scoped advisory locks
needs that distinction checked before conversion.

The fault-injection run passed all six checks:

- Two slots could each create and read the same table name without seeing the
  other's row. Cross-schema access was denied: `42501` for a qualified read,
  and `42P01` when the other schema was placed on `search_path` but remained
  inaccessible.
- Releasing with an open transaction failed loudly with `SLOT-1005`; after
  the connection closed, the sweeper reclaimed the slot and its old credential
  stopped working.
- Normal release removed the schema, role, and table: the local administrator
  check found **0 schema rows, 0 role rows, and 0 tables left**.
- After `SIGKILL`, a **60-second** time-to-live plus sweeping reclaimed the slot
  in **64.406s**, one sample rather than a median. Old credentials then failed.
- An unreachable control plane and invalid credentials both failed acquisition.
  A planted fallback PostgreSQL URL was not consulted, and no slot was created.
- The helper's **34 tests** passed, including close-and-release failure
  aggregation.

The release order matters. The helper requires stopping test background
activity, closing every test-owned connection, and only then releasing the
slot. Kailash's release operation does not close consumer connections for the
caller. This is enforced cleanup discipline, not a claim that Kailash fixes
background watches or makes an abandoned transaction safe to leave running.
Kailash also does not solve file HOME isolation, business-level locks, or
ordinary compute.

The full agent-side exception stack from the open-transaction injection was
observed during the run but was not saved verbatim. The saved control-plane
error (`SLOT-1005`), the failed release response, the agent's deprovision error
line, and the later reclamation independently support the reported behavior.

## What remains untested

The modified branch was not pushed, so hosted GitHub Actions status is
**`not_measured_push_forbidden`**. Local wall time divided by 60 gives a
Kailash median of **4.26 local-equivalent minutes**; that is not GitHub hosted
runner billing time. Hosted runner minutes were not measured.

Timed Kailash rounds used the local one-shot stack, as required by the test
plan. The remote shared Kailash deployment received a functional smoke check
only. We did **not** run the converted suite's timing or behavioral rounds
there: at the observed **9.5ms round-trip time**, long sequential cases hit
Bun's existing **5000ms ambient per-test timeout** before they could complete.
Remote suite behavior remains **UNTESTED**, and remote host resource usage and
physical cleanup were not measured.

Host-wide CPU, memory, disk, and network samples were collected, but dedicated
PostgreSQL traffic could not be isolated. Test-process RSS was not tracked.
Those gaps prevent a complete resource-cost comparison.

## When this tradeoff makes sense

For Archon, Kailash replaced 33 copies of database lifecycle handling with one
test-only helper while preserving all 807 tests, assertions, timeouts, skip
structure, production code, and CI sequencing. Acquire-to-readiness feedback
was fast per resource, and cleanup behaved as expected under both normal and
injected failures.

The price was explicit: **220.153s → 255.618s at the median, +35.465s**. This
case supports Kailash as a way to reduce test-infrastructure maintenance, not
as a proven runtime optimization. Teams evaluating it should measure their own
slot-acquisition pattern, PostgreSQL version, deployment distance, and runtime
budget rather than assume the tradeoff goes away.

If you want to try the mechanism, start with the
[PostgreSQL resource guide](../../categories/postgresql.md) and the
[slot lifecycle](../../concepts/slots-lifecycle.md).

## Follow-up (2026-12-22): the regression flipped

After publication, the consumer-side stack (Chrome whitelist, SOCKS tunnel
registration) and the stale page-level assertions were fixed, and the
Kailash control plane shipped the Bearer auth channel with a server-side
token cache (0.11.x). The helper now logs in once per process and reuses
that client. Re-running the full 14-step kailash phase, three rounds with
the same 807 tests (`kailash-client-ts@0.11.4`, server 0.11.4, same local
stack form and PG 18.4):

| | Basic rounds (0.10.4) | **Bearer rounds (0.11.4)** |
|---|---:|---:|
| suite wall median | 255.618 s | **210.049 s** |
| vs baseline (220.153 s) | +35.465 s | **−10.104 s** |
| slot acquire p50 | 0.104 s | **0.051–0.058 s** |
| K3 / slot events | 0 flips, 538=538 | 0 flips, 538=538, 0 errors |

The +35.465 s regression did not just recover — the Bearer phase now runs
**10.1 s faster than the hand-written baseline** (the 501-slot conformance
step: 223.139 → 179.395 s). Honest attribution: this comparison bundles
Bearer auth, the server-side identity cache, and per-process client reuse,
shipped together in 0.11.x, on a different control-plane version than the
Basic rounds (0.10.4); the per-change isolation is the controlled A/B
published alongside the cache work. The new rounds are reported separately
and are not pooled with the Basic rounds above. Raw artifacts and the
comparison live in the companion repository under
`results/archon/kailash-bearer/`.

## Network-distance follow-up (2026-12-23)

The Bearer suite was then run against two remote positions. The LAN deployment
(the LAN deployment, 0.475 ms average RTT) completed all 807 tests in 277.113 s with
538 acquire / 538 release events and zero residuals. The cross-segment shared
deployment (the cross-segment deployment, 12.838 ms average RTT) stopped at step 10 after
1319.455 s: 43 tests hit the existing 5000 ms per-test timeout and 3 failed
timing assertions; steps 11–14 were not run.

The same three timing assertions pass in every local Bearer round and in the
LAN round. An isolated cross-segment re-run produced 1 pass and 2 timeouts, so
these are latency-sensitive timing failures rather than stable functional
defects. The measured matrix is therefore: loopback 210.049 s median, LAN
277.113 s, cross-segment failed at 1319.455 s before completing the suite.
Raw evidence is in `results/archon/network-matrix.json` and the two remote
result directories.
