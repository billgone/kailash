/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.sdk.error;

import com.wxcount.common.error.ErrorCodeRegistry;
import com.wxcount.common.error.StandardErrorCode;

/**
 * Slot lifecycle error codes (prefix SLOT, number range 1xxx).
 *
 * <p>The enum static block self-registers into {@link ErrorCodeRegistry}. The messageKey maps to an
 * i18n resource key and the message text is provided by the resource files (following the tangka
 * pattern — no Chinese message hardcoded inside the enum).
 */
public enum SlotErrorCode implements StandardErrorCode {

  /**
   * The slot does not exist (404 Not Found).
   *
   * <p><b>preserveRawMessage = keep the original message</b>: the detail carries the slotId ("slot
   * not found: &lt;id&gt;") — troubleshooting a 404 requires knowing which id was looked up; all 5
   * production throw points carry a detail, leaving no messageKey degradation path.
   */
  SLOT_NOT_FOUND("SLOT", 1001, "kailash.slot.not_found", 404) {
    @Override
    public boolean preserveRawMessage() {
      return true;
    }
  },

  /**
   * The slot state does not satisfy the operation's precondition (409 Conflict, does not self-heal
   * — e.g. calling provision again on a PROVISIONED slot, or disabling a category that still has
   * active slots).
   */
  SLOT_STATE_CONFLICT("SLOT", 1002, "kailash.slot.state_conflict", 409),

  /**
   * Unknown category (400 Bad Request, spec.category has no matching implementation in the driver
   * registry — e.g. a misspelled category name or an unmounted plugin).
   */
  UNKNOWN_CATEGORY("SLOT", 1003, "kailash.slot.unknown_category", 400),

  /**
   * Provision failed (500 Internal Server Error, an infrastructure error while allocating the
   * slot).
   */
  PROVISION_FAILED("SLOT", 1004, "kailash.slot.provision_failed", 500),

  /**
   * Deprovision failed (500 Internal Server Error, an infrastructure error while releasing the
   * slot).
   */
  DEPROVISION_FAILED("SLOT", 1005, "kailash.slot.deprovision_failed", 500),

  /** Snapshot failed (500 Internal Server Error, an error while snapshotting the slot state). */
  SNAPSHOT_FAILED("SLOT", 1006, "kailash.slot.snapshot_failed", 500),

  /**
   * Restore failed (500 Internal Server Error, an error while restoring the slot from a snapshot).
   */
  RESTORE_FAILED("SLOT", 1007, "kailash.slot.restore_failed", 500),

  /**
   * The category is disabled (400 Bad Request, rejected by the enablement precondition check at the
   * interaction entry point,
   * kailash/docs/superpowers/specs/2026-08-28-kailash-plugin-arch-improvement-design.md §4.8).
   */
  CATEGORY_DISABLED("SLOT", 1008, "kailash.slot.category_disabled", 400),

  /**
   * The category does not exist (404 Not Found, the enable/disable endpoint called for an unknown
   * category, kailash/docs/superpowers/specs/2026-08-28-kailash-plugin-arch-improvement-design.md
   * §4.8).
   */
  CATEGORY_NOT_FOUND("SLOT", 1009, "kailash.slot.category_not_found", 404),

  /**
   * No available instance (503 Service Unavailable, no healthy registered instance for the
   * category/version at acquire time).
   */
  NO_AVAILABLE_INSTANCE("SLOT", 1010, "kailash.slot.no_available_instance", 503),

  /**
   * The instance version is not supported by the resource category (400 Bad Request, the version
   * does not match the supportedVersions pattern when registering or selecting an instance).
   */
  INSTANCE_VERSION_UNSUPPORTED("SLOT", 1011, "kailash.slot.instance_version_unsupported", 400),

  /**
   * The instance is unreachable (400 Bad Request, the connectivity probe in the registration
   * validation chain failed).
   */
  INSTANCE_UNREACHABLE("SLOT", 1012, "kailash.slot.instance_unreachable", 400),

  /**
   * The instance still has active slots (409 Conflict, blocked by the delete-instance precondition
   * check).
   */
  INSTANCE_HAS_ACTIVE_SLOTS("SLOT", 1013, "kailash.slot.instance_has_active_slots", 409),

  /** The instance does not exist (404 Not Found). */
  INSTANCE_NOT_FOUND("SLOT", 1014, "kailash.slot.instance_not_found", 404),

  /**
   * Healthy instances exist but all are at full capacity (503 Service Unavailable, no candidates
   * left after the placement layer's capacity filter).
   */
  NO_CAPACITY("SLOT", 1015, "kailash.slot.no_capacity", 503),

  /**
   * The slot TTL has expired (410 Gone, on the chrome CDP relay handshake and on idempotent acquire
   * prechecks (a slot bound to the key is past its deadline, reclamation pending) — release
   * physically deletes the row and there is no "released" tombstone state (a deleted row is
   * expressed as a 404 on the same path), so 410 carries the "row still there but past its time"
   * window before the sweeper reclaims it — on expiry the sweeper reclaims automatically by reusing
   * release).
   *
   * <p><b>preserveRawMessage = keep the original message</b> (same discipline as {@link
   * #SPEC_FIELD_INVALID}): both throw points carry a self-sufficient message with the actual slotId
   * ("slot &lt;id&gt; TTL expired, reclaim pending (retry after reclamation)" on the relay
   * handshake; "slot &lt;id&gt; bound to idempotencyKey '&lt;key&gt;' has expired, reclamation
   * pending; retry after reclamation to acquire a fresh slot" on the idempotent acquire precheck) —
   * the client must learn <i>which</i> slot expired from the response alone, not from a generic
   * i18n line. Pinned by {@code IdempotencyAcquireIT.expiredHitReturns410}.
   */
  SLOT_TTL_EXPIRED("SLOT", 1016, "kailash.slot.ttl_expired", 410) {
    @Override
    public boolean preserveRawMessage() {
      return true;
    }
  },

  /**
   * The slot or credential group is temporarily busy (409 Conflict). Slot handshakes, pending
   * snapshots, idempotent-acquire collisions, and credential-group account creation can be retried
   * after the in-flight work completes; an idempotent acquire can also find its bound slot still
   * being built or released. A confirm attempted while its credential group is releasing is not
   * retryable: the group no longer accepts that confirm. Deliberately a separate code from {@link
   * #SLOT_STATE_CONFLICT}: the latter means the state does not satisfy the precondition and never
   * self-heals (kailash/docs/superpowers/specs/2026-09-19-kailash-meta-db-short-tx-design.md §2.3).
   *
   * <p><b>preserveRawMessage = keep the original message</b> (same discipline as {@link
   * #SPEC_FIELD_INVALID}): every throw point carries a self-sufficient message naming the busy
   * resource, in one of four forms — the slot id (handshake "slot &lt;id&gt; is in transitional
   * state &lt;status&gt;, retry later" — pinned verbatim by {@code SlotRelayTransitionalIT}; the
   * idempotent precheck form is "slot &lt;id&gt; bound to idempotencyKey '&lt;key&gt;' is in
   * transitional state &lt;status&gt;, retry later"), the snapshotId for the PENDING snapshot case
   * ("snapshot &lt;id&gt; is still being created (PENDING), retry later"), the idempotency key for
   * the idempotent-collision case ("idempotencyKey '&lt;key&gt;' is under concurrent acquisition,
   * retry later"), or the credential group. While the group is creating or releasing, the message
   * is "credential group &lt;id&gt; is creating or releasing, slot &lt;slotId&gt;; retry later";
   * this acquire can be retried after the in-flight group operation completes. For release, the
   * message is "credential group &lt;id&gt; is releasing, confirm is not allowed"; retrying the
   * same confirm cannot succeed. The client must learn <i>which</i> resource is busy and <i>why</i>
   * from the response alone. Pinned by {@code IdempotencyAcquireIT.transitionalHitReturns409}.
   */
  SLOT_TRANSITIONAL("SLOT", 1017, "kailash.slot.transitional", 409) {
    @Override
    public boolean preserveRawMessage() {
      return true;
    }
  },

  /**
   * The snapshot does not exist (404 Not Found, the operation referenced a nonexistent snapshotId —
   * the snapshot lookup in restore / acquire-with-snapshot came up empty: the snapshot was already
   * explicitly DELETEd, or the id is mistyped). Deliberately a separate code from {@link
   * #SLOT_NOT_FOUND}: that one refers to a missing ka_slot row, this one to a missing ka_snapshot
   * row — when the slot is not lost and only the snapshot is, the error does not answer the wrong
   * question.
   *
   * <p><b>preserveRawMessage = keep the original message</b>: the detail carries the snapshotId
   * ("snapshot not found: &lt;id&gt;"). <b>Anti-enumeration constraint</b>: the non-owner 404 of
   * {@code Authz.checkSnapshotOwner} takes the same shape as "snapshot does not exist" — the two
   * throw points' messages must match verbatim (both are "snapshot not found: &lt;id&gt;"), so a
   * non-owner cannot distinguish "exists but not yours" from "does not exist" by the message.
   */
  SNAPSHOT_NOT_FOUND("SLOT", 1018, "kailash.slot.snapshot_not_found", 404) {
    @Override
    public boolean preserveRawMessage() {
      return true;
    }
  },

  /**
   * Snapshot quota exceeded (400 Bad Request, the per-owner count/byte quota or the global byte
   * quota re-check blocks snapshot creation
   * (kailash/docs/superpowers/specs/2026-10-08-kailash-acquire-with-snapshot-design.md D3);
   * creation is only rejected, never automatically evicted — the message guides deleting old
   * snapshots).
   *
   * <p><b>preserveRawMessage = keep the original message</b>: the detail carries the quota values
   * and the exit guidance ("(delete old snapshots via DELETE /api/snapshots/{id})") — the javadoc's
   * "message guides deleting old snapshots" promise is delivered to the response surface through
   * verbatim pass-through.
   */
  SNAPSHOT_QUOTA_EXCEEDED("SLOT", 1019, "kailash.slot.snapshot_quota_exceeded", 400) {
    @Override
    public boolean preserveRawMessage() {
      return true;
    }
  },

  /**
   * Snapshot template distribution is not supported by the category (501 Not Implemented, when
   * acquire carries a snapshotId and the category's driver explicitly declares no cross-namespace
   * distribution capability — currently only chrome/hatchet, unsupported by design (the other seven
   * have cross restore implemented). The {@link UnsupportedOperationException} thrown by the driver
   * is caught and translated into this code by the engine orchestration layer instead of bubbling
   * up raw into the 500 fallback ("unsupported" disguised as "internal error")).
   */
  TEMPLATE_DISTRIBUTION_UNSUPPORTED(
      "SLOT", 1020, "kailash.snapshot.template_distribution_unsupported", 501),

  /**
   * No available instance on the snapshot's owning side (409 Conflict, no candidates remain after
   * the agent affinity filter in acquire-with-snapshotId placement — control plane/data plane
   * separation phase 3 Task 7, BYOC design spec §8.1 placement constraint: a snapshot must be
   * routed back to its owning side (an AGENT snapshot is limited to the same agent instance / a
   * LOCAL snapshot to control-plane-owned instances); when all candidates are filtered out the
   * request is explicitly rejected rather than switched to another host. Deliberately a separate
   * code and state from {@link #NO_CAPACITY} (503, "healthy instances exist but all are at full
   * capacity"): this code means "no candidate instance exists on the owning side at all" —
   * waiting/scaling does not self-heal, and the error message guides verifying the registration and
   * ownership of the instance on the snapshot's owning side).
   */
  SNAPSHOT_AGENT_UNAVAILABLE("SLOT", 1021, "kailash.slot.snapshot_agent_unavailable", 409),

  /**
   * Placement conflict (409 Conflict, a new failure class of the multitenant placement pipeline —
   * multitenancy and placement design
   * kailash/docs/superpowers/specs/2026-10-17-kailash-multitenant-placement-design.md §5 (7)/§9:
   * the site sequence is exhausted with the PROVIDER fallback disabled / the credential group's
   * bound instance is unavailable (§5.4 no cross-site migration) / the PROVIDER quota is exhausted
   * (§7 hard cap) / PROVIDER snapshot with the fallback disabled (§7 forbids everything including
   * snapshots). Deliberately a separate code and state from {@link #NO_CAPACITY} (503, the existing
   * capacity contract of "healthy instances exist but all are at full capacity"): this code means
   * "rejected by placement policy" — waiting/scaling does not necessarily self-heal (disabling the
   * fallback requires changing the tenant policy, a group binding requires the instance to recover
   * or be reorganized, and a quota requires release or a raise).
   *
   * <p><b>preserveRawMessage = keep the original message (the delivery channel for the §9 "message
   * distinction")</b>: one messageKey carries four rejection reasons, and the concrete reason
   * (bound instance name / tenant ID / quota numbers / snapshot-owning pool) is only composed into
   * a sentence at the throw site — i18n templates cannot parameterize every case, so per the
   * framework {@code ErrorCode#preserveRawMessage()} semantics the raw message is preserved and
   * emitted directly in the response body (client-side localization reproduces it from the
   * messageKey), so the four reasons are distinguishable on the REST surface — PlacementConflictIT
   * pins the key message phrases for each reason.
   */
  SLOT_PLACEMENT_CONFLICT("SLOT", 1022, "kailash.slot.placement_conflict", 409) {
    @Override
    public boolean preserveRawMessage() {
      return true;
    }
  },

  /**
   * Log probing is not supported by the category (501 Not Implemented, the driver explicitly
   * declares that logs have no semantics — currently only chrome: a browser context has no concept
   * of logs, so {@code probeLogs} always throws {@link UnsupportedOperationException}). Following
   * the translation precedent of {@link #TEMPLATE_DISTRIBUTION_UNSUPPORTED} (1020): the driver's
   * UOE is caught by the probe facade and translated into this code instead of bubbling up raw into
   * the 500 fallback ("unsupported" disguised as "internal error"); detail carries the category and
   * the driver's original error.
   */
  PROBE_LOGS_UNSUPPORTED("SLOT", 1023, "kailash.slot.probe_logs_unsupported", 501),

  /**
   * Spec field validation failed (400 Bad Request, a spec/seed field or a directly consumed
   * configuration value on the slot lifecycle chain failed validation — identifier whitelist,
   * timeout/version range, credential shape, snapshot/template match).
   *
   * <p><b>preserveRawMessage = keep the original message</b>: this code's response message is the
   * throw point's detail verbatim (the preserveRawMessage branch of
   * GlobalExceptionHandler.resolveMessage); the i18n text serves only as fallback and as the
   * client-side localization source.
   *
   * <p><b>Three-part message rule (common to every preserveRawMessage code in this repository, the
   * design-discipline anchor of kailash/AGENTS.md)</b>: the throw point's message must be
   * self-sufficient in three parts — ① what went wrong ② which field/resource (with the actual
   * value) ③ what is expected / what to do. Example: {@code schemaSuffix 'relay-cp-it' is invalid:
   * PG unquoted identifiers must match ^[a-zA-Z_][a-zA-Z0-9_]{0,62}$; use underscores}. Rationale:
   * a preserveRawMessage code's response message no longer falls back to i18n — a non
   * self-sufficient message degrades the response surface directly, and a throw point without a
   * detail degrades further to a messageKey string. Test: the reader knows what to fix from the
   * message alone, without consulting any docs.
   */
  SPEC_FIELD_INVALID("SLOT", 1025, "kailash.slot.spec_field_invalid", 400) {
    @Override
    public boolean preserveRawMessage() {
      return true;
    }
  },

  /**
   * Instance name already owned by another agent (409 Conflict, does not self-heal — the register
   * declaration ownership re-check at {@code InstanceService.persistAgentInstance} blocks the
   * upsert; 2026-12-02 security audit H1: without this gate any AGENT account could re-declare an
   * existing (category, name) and silently take ownership of the instance row, hijacking an
   * instance another agent registered). Same-agent re-registration of its own instances is a normal
   * upsert and never throws this code.
   *
   * <p><b>preserveRawMessage = keep the original message</b> (same discipline as {@link
   * #SPEC_FIELD_INVALID}, the three-part message rule applies): the throw point's message is
   * self-sufficient — ① what went wrong ② which instance with the actual key ③ who owns it and who
   * was rejected, e.g. {@code instance mysql/pg-1 is owned by agent agent-a; registration by agent
   * agent-b rejected} — the operator must learn the conflicting instance and both agentIds from the
   * response alone. Taking over an instance legitimately = remove it from the owning agent's
   * declaration first (full-replacement register retires it once it has no active slots) or clear
   * the row via an operator DB intervention, then re-register. Pinned by {@code
   * InstanceServiceTest} (UT) and the dual-agent register IT.
   */
  INSTANCE_AGENT_MISMATCH("SLOT", 1026, "kailash.slot.instance_agent_mismatch", 409) {
    @Override
    public boolean preserveRawMessage() {
      return true;
    }
  },

  /** PostgreSQL pool resource does not exist (404); used by the ROOT-only pool admin API. */
  POOL_RESOURCE_NOT_FOUND("SLOT", 1027, "kailash.slot.pool_resource_not_found", 404) {
    @Override
    public boolean preserveRawMessage() {
      return true;
    }
  },

  /** The category does not implement the requested pooled action (501 Not Implemented). */
  POOL_ACTION_UNSUPPORTED("SLOT", 1028, "kailash.slot.pool_action_unsupported", 501);

  private final String modulePrefix;
  private final int sequence;
  private final String messageKey;
  private final int httpStatus;

  SlotErrorCode(String modulePrefix, int sequence, String messageKey, int httpStatus) {
    this.modulePrefix = modulePrefix;
    this.sequence = sequence;
    this.messageKey = messageKey;
    this.httpStatus = httpStatus;
  }

  @Override
  public String modulePrefix() {
    return modulePrefix;
  }

  @Override
  public int sequence() {
    return sequence;
  }

  @Override
  public String messageKey() {
    return messageKey;
  }

  @Override
  public int httpStatus() {
    return httpStatus;
  }

  static {
    for (SlotErrorCode c : values()) {
      ErrorCodeRegistry.register(c);
    }
  }
}
