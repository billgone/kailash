---
tags: [administration]
---

# Metrics & Monitoring

Everything kailash exposes comes out of one place: the engine's
`/actuator/prometheus` endpoint. It is ROOT-only — anonymous requests get 401,
USER and AGENT get 403 — so your Prometheus scrape config must send a ROOT
token in the `Authorization: Bearer <token>` header (see
[Auth & Ownership](../concepts/auth-ownership.md)). The token comes from
`POST /api/auth/login` and expires 12 hours after it is issued by default
(`KAILASH_AUTH_TOKEN_TTL` overrides this; a bare number means hours, or use an
`s` / `m` / `h` suffix). A token pasted into a static scrape config stops
working once it expires and every scrape returns 401 until it is replaced; HTTP Basic is disabled by default and
is not a way around this. Engine's own series carry
the common label `kailash_source=engine`; metrics recorded inside a remote
agent are pulled by the engine over the agent's WebSocket connection,
validated, and merged into the same endpoint with
`kailash_source=<agentId>` on every data point. **The agent opens no metrics
port of its own** — `/actuator/prometheus` and `/actuator/metrics` are 404 on
an agent — so Prometheus only ever scrapes the engine. Because the label is
set by the engine from the connection's identity (a snapshot-provided
`kailash_source` label is always discarded), one agent cannot pass its data
off as another.

## What happens at scrape time

Families with the same name and type are merged under a single `# TYPE` line.
A forwarded family that collides with the engine's own series (or with
another agent's) on name but not on type is withheld — it is counted in
`kailash_agent_metrics_withheld_families` and does not appear in the output.
No forwarding failure can take the endpoint down: if anything goes wrong
during the merge, the endpoint falls back to writing only the engine's own
result and increments `kailash_agent_metrics_forwarding_errors_total`.

## How agent metrics get pulled

Pull triggers for each connected remote agent: the fixed schedule (interval
`kailash.agent-metrics.pull-interval`, default 10s), right after an agent
registers or reconnects, and the manual refresh endpoint below. At most one
pull runs per agent at a time; the scheduler skips an agent whose previous
pull has not finished.

The remaining `kailash.agent-metrics.*` keys (the application refuses to start
on invalid values):

| Key | Default | Meaning |
| --- | --- | --- |
| `pull-timeout` | 5s | Timeout for a single pull |
| `stale-after` | 30s | When no pull has succeeded for this long, the agent's forwarded families stop being exposed |
| `failure-log-interval` | 5m | Minimum interval between failure logs for the same agent and reason |
| `max-snapshot-bytes` | 4MiB | Size cap for one snapshot, measured after re-encoding to JSON |
| `max-snapshot-families` | 2000 | Family count cap per snapshot |
| `max-snapshot-points` | 50000 | Data point cap per snapshot |

## Status metrics

These are the engine's own Micrometer meters, one set per agent, created when
the agent's state record is created and removed when the agent account is
deleted. `kailash_source` carries the agent id.

| Prometheus name | Labels | Meaning |
| --- | --- | --- |
| `kailash_agent_metrics_up` | `kailash_source` | 1 if the last pull succeeded and the agent is connected, else 0 |
| `kailash_agent_metrics_pull_failures_total` | `kailash_source`, `reason` | Cumulative pull failures (`reason` such as `timeout`, `disconnected`, `agent_error`, `invalid_snapshot`) |
| `kailash_agent_metrics_pull_seconds` | `kailash_source`, `trigger` | Pull duration (`trigger` = `scheduled` / `register` / `manual`) |
| `kailash_agent_metrics_withheld_families` | `kailash_source` | Forwarded families currently withheld due to type conflicts |
| `kailash_agent_metrics_forwarding_errors_total` | none | Times forwarding data made the scrape endpoint fall back to engine-only output |

## Manual refresh: POST /api/agent-metrics/refresh

ROOT-only. Without parameters it refreshes every connected remote agent;
`?agentId=<id>` narrows it to one (a present-but-blank parameter is a 400).
The call is synchronous — agents are pulled in parallel and the request
returns after all of them finish, taking about two `pull-timeout` periods
at worst. A valid request always answers 200; partial failures do
not change the status code and are reported per agent:

```bash
curl -sS -X POST 'http://<your-host>:48080/api/agent-metrics/refresh' \
  -H 'Authorization: Bearer <ROOT-token>'
```

```json
{
  "succeeded": 1,
  "failed": 1,
  "skipped": 0,
  "results": [
    { "agentId": "agent-a", "outcome": "success", "elapsedMs": 12,   "familyCount": 67,   "reason": null },
    { "agentId": "agent-c", "outcome": "failed",  "elapsedMs": 5000, "familyCount": null, "reason": "timeout" }
  ]
}
```

`outcome` is `success`, `failed` or `skipped`; `reason` is only set when the
outcome is not `success` (for example `not_connected` — the named agent is
currently offline, or `embedded_agent` — the embedded agent was addressed; in
embedded deployments the drivers run inside the engine process, so their
metrics are already the engine's own series with `kailash_source=engine`).

When an agent disconnects, its snapshot is dropped and its forwarded families
stop being emitted immediately (`up=0`); after it reconnects and registers,
pulling resumes automatically — no manual refresh needed. After an agent
restarts its counters start from zero again and the engine forwards them
as-is, without adjustment: Prometheus's `rate()` and `increase()` absorb
counter resets on their own, and the agent's `process_start_time_seconds` is
among the forwarded series, so the restart moment is directly visible.

## Naming conventions for driver metrics

A driver's timers and counters use the Micrometer name `kailash.<category>.driver`.
In Prometheus output, `.` and `-` become `_` and timers end in `_seconds`
(`kailash.redis-ns.driver` → `kailash_redis_ns_driver_seconds`). Labels are
restricted to `operation`, `phase` and `outcome`; time units are always
seconds. Histogram buckets are configured identically in two application
files — the agent's and the engine's `application.yml` — because with
embedded deployments the same driver code runs in both processes; if the
buckets differed, the same family would be a histogram on one side and a
summary on the other, and the engine would withhold the forwarded copy. Only
buckets are configured, no client-side quantiles (a timer with buckets emits
a histogram, not a summary); compute quantiles at query time with
`histogram_quantile()` so they aggregate across agents and time windows.

## Upgrade order

Upgrade the engine first, then the agents. An old agent has no snapshot
handler, so the engine's pull fails with a "method not found" error and shows
up as `agent_error` with `up=0` for that agent until it is upgraded. The reverse
combination is not safe: `agent.register` is an agent-to-engine JSON-RPC
request, which an old engine does not handle, so a new agent waits until
register timeout. A new engine also rejects an agent newer than itself with
`409 AGENT-1006`. The internal-test protocol retains no old register-notify
compatibility; upgrade the engine before starting the new agent.

## What's next

The endpoint inventory, including the refresh endpoint, is in
[API Reference](../api-reference.md).
