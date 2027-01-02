/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.sdk.audit;

/**
 * Audit event types (the enum name is the {@code ka_audit_event.event_type} storage value; the
 * count gate lives in {@code AuditEventTypeTest} — adding/removing enum values requires updating
 * the count assertion in the same change). Source designs: the audit design
 * kailash/docs/superpowers/specs/2026-09-02-kailash-acquire-release-audit-design.md §3.4/§4.1 +
 * auth additions + user/instance management additions + agent compensation failure additions +
 * multitenant placement additions (2026-10-17 multitenant placement design §8) + instance health
 * flip additions (2026-11-28).
 *
 * <p>"Marking FAILED" has no dedicated event type: it is covered by the FAILURE outcome of
 * ACQUIRE/PROVISION plus the {@code resultingStatus} field of detail_json, avoiding writing the
 * same failure twice
 * (kailash/docs/superpowers/specs/2026-09-02-kailash-acquire-release-audit-design.md §3.4). Two
 * dedicated exceptions: LOGIN_FAILED — a failed login is an independent security event that must be
 * independently queryable; AGENT_COMPENSATION_FAILED — a compensation DEPROVISION instruction has
 * no waiter (no {@code executeAndAwait} is waiting on it), so if its failure were not independently
 * audited it would be invisible to everyone (BYOC agent design
 * kailash/docs/superpowers/specs/2026-10-15-kailash-byoc-agent-design.md §4.4-7).
 *
 * @author kailash-sdk
 * @since 1.0
 */
public enum AuditEventType {
  /** Slot allocation (detail_json: full spec JSON + effective TTL + expiresAt). */
  ACQUIRE,
  /** Slot seed loading (detail_json: seed summary — category + empty flag, no content). */
  PROVISION,
  /** Slot release/reclamation (detail_json: expiresAt; SUCCESS rows fill slot_lifetime_ms). */
  RELEASE,
  /** Snapshot taken (detail_json: snapshotRef). */
  SNAPSHOT_CREATE,
  /** Restore from snapshot (detail_json: snapshotRef). */
  SNAPSHOT_RESTORE,
  /**
   * Snapshot deleted (detail_json: sizeBytes + autoDeleteOnRelease + cascade + snapshotRef — the
   * same reference lifecycle chain as SNAPSHOT_CREATE/RESTORE). Shared by the two delete paths,
   * distinguished by {@code cascade}: the explicit {@code DELETE /api/snapshots/{id}} endpoint
   * records {@code cascade=false} (operator = the authenticated user, triggerSource=API), while the
   * release cascade (the {@code autoDeleteOnRelease} loop in the slot row deletion) records {@code
   * cascade=true} with the originating release's triggerSource and operator (sweeper reclamation →
   * SWEEPER/operator=system; manual release → API). Attribution columns (owner/tenant/agent) are
   * frozen from the snapshot row, so deleting an orphaned snapshot (its slot row already gone)
   * still attributes. Rows kept on release ({@code autoDeleteOnRelease=false} template snapshots)
   * are never recorded here — their only reclamation path is the explicit delete above.
   */
  SNAPSHOT_DELETE,
  /** Category hot-enabled (detail_json: target enabled value). */
  CATEGORY_ENABLE,
  /**
   * Category hot-disabled (detail_json: target enabled value; a FAILURE rejected with 409 carries
   * the active slot count).
   */
  CATEGORY_DISABLE,
  /** ROOT-triggered manual audit purge (detail_json: before/filter criteria/affected row count). */
  AUDIT_PURGE,
  /** ROOT-triggered manual audit export (detail_json: filter criteria/affected row count). */
  AUDIT_EXPORT,
  /** Login success (detail_json: username + ip; no password/token). */
  LOGIN,
  /** Login failure (detail_json: username + ip; failureReason=BAD_CREDENTIALS; no password). */
  LOGIN_FAILED,
  /** Logout (detail_json: username; the revoked token fingerprint, never the raw token). */
  LOGOUT,
  /** ROOT created a user (detail_json: username + role; no password). */
  USER_CREATE,
  /** ROOT deleted a user (detail_json: username). */
  USER_DELETE,
  /**
   * Password change (ROOT changing another user's / self-service change; detail_json: username +
   * selfService flag; no old or new password).
   */
  USER_PASSWORD_CHANGE,
  /** Instance registration (detail_json: category + name + endpoint + version + capacity). */
  INSTANCE_REGISTER,
  /**
   * PostgreSQL pool prewarm start/completion/failure (resourceId + instance + generation +
   * attempt).
   */
  POOL_PREWARM,
  /**
   * PostgreSQL pool resource recycled successfully or unsuccessfully (resourceId + instance +
   * generation + attempt).
   */
  POOL_RECYCLE,
  /** PostgreSQL pool resource physically discarded. */
  POOL_DISCARD,
  /** PostgreSQL instance disabled its empty pool; READY resources are revoked one by one. */
  POOL_DISABLE,
  /**
   * PostgreSQL pool resource kept the same error beyond the threshold; alert only, never
   * auto-delete.
   */
  POOL_UNRECOVERABLE,
  /** Instance deregistration (detail_json: category + name). */
  INSTANCE_DEREGISTER,
  /**
   * Instance health flip (detail_json: name + agentId + healthy + wasHealthy + probeFailures + leg
   * context — heartbeat legs add threshold + detail, the DOWN leg adds reason + lastHeartbeatAt +
   * detail, the register leg adds previousAgentId + detail; operator: heartbeat/register legs = the
   * reporting/registering agent, DOWN leg = system; resourceName = instance name — the audit query
   * endpoint has no resourceName filter, so query by category + eventType and locate the instance
   * in the returned rows). Four write points in {@code AgentRegistryFacade}: heartbeat uses a
   * direction-split guarded UPDATE ({@code updateAgentHealthGuarded} for flip/stay-unhealthy —
   * {@code WHERE healthy=:wasHealthy AND probeFailures=:wasFailures}, episode column untouched —
   * and {@code updateAgentHealthRecovered} for recover/stay-healthy, which additionally clears the
   * DOWN-episode column {@code down_since}), DOWN uses {@code markAgentDown} ({@code WHERE
   * healthy=true}, {@code SET down_since=:at}) evaluated inside the per-instance {@code
   * PESSIMISTIC_WRITE} row-lock critical section, and register evaluates the prior state inside the
   * same row-lock critical section ({@code findByCategoryAndNameForUpdate} with post-lock refresh,
   * unified {@code (name, category)} ascending lock order) — all three serialize on the instance
   * row lock so every committed real flip (including cross-agent name-collision takeovers) is
   * recorded exactly once on the normal transaction + audit-write path even when the legs race: the
   * heartbeat N-strikes flip to unhealthy, the immediate heartbeat recovery flip, the WS-disconnect
   * DOWN flip, and the register upsert's unhealthy→healthy reset (instance-level complement to the
   * agent-level AGENT_DOWN/AGENT_UP episodes — different anchor granularity, not a duplicate
   * record).
   */
  INSTANCE_HEALTH_CHANGE,
  /**
   * Agent WS disconnect flips DOWN (detail_json: agentId + reason + lastHeartbeatAt + list of
   * instance names brought into DOWN state by this disconnect; operator=system,
   * resourceName=agentId for querying by episode). Trigger: the agent's WebSocket connection is
   * truly removed (reverse JSON-RPC rework design §5.3 — disconnect = DOWN, replacing the former
   * heartbeat-timeout sweep). Episode marking (V026) is judged inside the per-instance {@code
   * PESSIMISTIC_WRITE} row-lock critical section on the dedicated {@code down_since} column: each
   * instance is locked in {@code (name, category)} ascending order, instances still healthy are
   * flipped unhealthy with {@code down_since=:at} (a real flip, audited as {@code
   * INSTANCE_HEALTH_CHANGE}), instances already unhealthy with no open episode get the episode
   * opened plus a human-readable stale detail (no duplicate {@code INSTANCE_HEALTH_CHANGE}), and
   * instances already inside this episode are skipped idempotently — so {@code AGENT_DOWN} and the
   * subsequent reconnect {@code AGENT_UP} are preserved exactly once even when in-flight heartbeats
   * overwrite the stale detail (the column, not the detail text, is the only decision basis).
   */
  AGENT_DOWN,
  /**
   * Agent recovery flips back UP (detail_json: agentId + list of instance names flipped back;
   * operator=the registering agent, resourceName=agentId). Trigger: an {@code agent.register}
   * request (sent on every WS reconnect; the REST registration endpoints are retired) re-declares
   * instances currently inside a WS disconnect DOWN episode — the register upsert reads {@code
   * down_since} inside the instance row-lock critical section, clears the episode column and
   * restores the instances to placement candidates (per-instance measured health follows in the
   * next heartbeat report); exactly one {@code AGENT_UP} per episode even with concurrent double
   * registers (the second register reads the already-cleared column under the lock). A heartbeat
   * recovery also closes the episode (clears {@code down_since}) without emitting {@code AGENT_UP}
   * — recovery auditing stays on register only.
   */
  AGENT_UP,
  /**
   * Agent long-running DOWN alert (detail_json: agentId + down duration + downAlertThreshold;
   * outcome is always FAILURE, operator=system, resourceName=agentId). Trigger: the agent has no WS
   * connection and the DOWN episode (anchored at the frozen {@code ka_agent.last_heartbeat_at})
   * persists beyond {@code kailash.agent.down-alert-threshold} — the same DOWN episode alerts only
   * once, never silently pretending the resources were reclaimed (BYOC design spec §3.3).
   */
  AGENT_DOWN_ALERT,
  /**
   * Compensation DEPROVISION instruction failure converged (detail_json: reason + operationId +
   * slotId + agentId + instanceName, failureReason=reason; outcome is always FAILURE; the
   * instruction stays in the CANCELLED terminal state with no automatic retry). Three trigger
   * paths, distinguished by the reason field (write point: AgentOperationService's {@code
   * auditCompensationFailure}): the agent reports FAILED for the compensation instruction
   * (reason=AGENT_RESULT_FAILED); the dispatch invoke times out (reason=AGENT_DISPATCH_TIMEOUT); or
   * the compensation instruction is stuck in DISCONNECTED — in-flight when the connection dropped
   * and the agent never reconnects — beyond the deprovision wait tier and a sweep flips it to
   * CANCELLED (reason=AGENT_DISCONNECTED_TIMEOUT, operator=system).
   */
  AGENT_COMPENSATION_FAILED,
  /**
   * An ordinary (non-compensation) operation row stuck unresolved past the stuck threshold
   * (detail_json: operationId + op + slotId + agentId + instanceName + status + age + threshold;
   * resourceName=operationId — the per-row alert-once dedup anchor, mirroring how agent-domain
   * health events anchor episodes by agentId; outcome is always FAILURE, operator=system,
   * triggerSource=SWEEPER). Trigger: an SENT/DISCONNECTED non-compensation row older than 1h
   * (review-2 N1) — no live waiter can still be waiting at that age (the longest operation wait
   * tier is 30min), so the row is stranded until the agent reconnects and reconciles. The sweep
   * <b>never auto-finalizes the row</b> (the outcome is legitimately unknown); the alert only makes
   * the strand visible to operations.
   */
  AGENT_OPERATION_STUCK,
  /**
   * An acquire fell into the PROVIDER pool after exhausting the site sequence (detail_json:
   * tenantId + slotId + category; multitenant and placement design
   * kailash/docs/superpowers/specs/2026-10-17-kailash-multitenant-placement-design.md §8 — the
   * audit trail of the "tenant data egresses to the shared pool" fact). Trigger: the placement
   * pipeline's step 6 fallback leg delivers (the event is written within tx1).
   */
  TENANT_FALLBACK_PROVIDER,
  /**
   * An affinity record exists but this acquire landed on a non-affinity site (detail_json: tenantId
   * + clientId + category + fromSite + toSite; §8 site-switch fact). Trigger: the affinity upsert
   * of a successful acquire ({@code AffinityService.remember}) detects a site change.
   */
  TENANT_SITE_SWITCH,
  /**
   * A client-category affinity record was rewritten — the original instance became unavailable or
   * the site changed and a new acquire landed elsewhere (detail_json: tenantId + clientId +
   * category + oldInstance + newInstance; §8). Trigger: {@code AffinityService.remember} detects an
   * instance change; affinity hits and first-time writes are not audited (high-frequency happy
   * path).
   */
  AFFINITY_REBIND,
  /**
   * ROOT changed a tenant placement policy (detail_json: tenantId + action + the post-change
   * sitePriority/providerFallback/providerSlotQuota; UPDATE additionally carries the three previous
   * values; multitenant and placement design
   * kailash/docs/superpowers/specs/2026-10-17-kailash-multitenant-placement-design.md §8). Trigger:
   * {@code TenantFacade}'s POST /api/tenants (create) and PUT /api/tenants/{tenantId} (policy
   * update); the "tenant membership" change (the tenantId assigned at account creation) is already
   * covered by USER_CREATE — this event only records changes to the tenant configuration row
   * itself.
   */
  TENANT_POLICY_CHANGE
}
