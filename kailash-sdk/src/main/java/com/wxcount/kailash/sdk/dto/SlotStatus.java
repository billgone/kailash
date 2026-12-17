/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.sdk.dto;

/**
 * slot state machine (see kailash/docs/superpowers/specs/2026-08-05-kailash-lraas-design.md §4.2).
 *
 * <p>Transitions (2026-09-19 short-transaction refactor,
 * kailash/docs/superpowers/specs/2026-09-19-kailash-meta-db-short-tx-design.md §2.1): acquire
 * creates an ALLOCATING row → (driver IO outside the transaction) → ALLOCATED (no seed) /
 * PROVISIONED (with seed); provision: ALLOCATED → PROVISIONING → PROVISIONED | FAILED; release: any
 * non-transitional state → RELEASING → physical row deletion; snapshot/restore are state-neutral
 * side paths: record the prior state → SNAPSHOTTING/RESTORING → restore the prior state. Write
 * operations on a transitional state always yield 409 SLOT_TRANSITIONAL; if a transitional state
 * exceeds {@code kailash.slot.transition-reconcile} (default 10min) without moving on, the sweeper
 * reconciles it as a fallback
 * (kailash/docs/superpowers/specs/2026-09-19-kailash-meta-db-short-tx-design.md §3).
 *
 * @author kailash-sdk
 * @since 1.0
 */
public enum SlotStatus {
  /**
   * The acquire transaction segment has committed and driver.acquire (shell-creation IO) is in
   * progress — a transient state visible externally (2026-09-19 short-transaction refactor,
   * kailash/docs/superpowers/specs/2026-09-19-kailash-meta-db-short-tx-design.md §2).
   */
  ALLOCATING,
  /**
   * After acquire, before provision (logical slot allocated, provisioning incomplete, not usable).
   */
  ALLOCATED,
  /**
   * The provision transaction segment has committed and driver.provision (seed-loading IO) is in
   * progress.
   */
  PROVISIONING,
  /** Provision complete, usable (serves external reads and writes). */
  PROVISIONED,
  /** Provision failed, not operable (terminal state, requires manual intervention). */
  FAILED,
  /**
   * The release transaction segment has committed and driver.deprovision (resource-teardown IO) is
   * in progress.
   */
  RELEASING,
  /**
   * The snapshot transaction segment has committed and driver.snapshot (IO) is in progress; the
   * slot data plane is untouched and the prior state is restored afterwards.
   */
  SNAPSHOTTING,
  /**
   * The restore transaction segment has committed and driver.restore (IO) is in progress; the slot
   * is temporarily unavailable and the prior state is restored afterwards.
   */
  RESTORING;

  /**
   * Whether this state is transitional (the single definition point of the five-value transitional
   * list — the transitional checks and sets in the service/repository layers are all derived
   * through this method).
   *
   * <p>Transitional = the intermediate state of the three-segment short transaction (the
   * transaction segment has committed and driver IO is in progress outside it; see the class
   * javadoc for transitions). While a row is in a transitional state, non-read operations always
   * yield 409 SLOT_TRANSITIONAL; if a row stays transitional beyond the threshold, the sweeper
   * reconciles it as a fallback. The switch covers every constant — adding a state without
   * classifying it is a compile error, so drift of the five-value list is caught at compile time.
   *
   * @return {@code true} for the five transitional states {@code ALLOCATING}/{@code
   *     PROVISIONING}/{@code RELEASING}/{@code SNAPSHOTTING}/{@code RESTORING}; {@code false} for
   *     all other states
   */
  public boolean isTransitional() {
    return switch (this) {
      case ALLOCATING, PROVISIONING, RELEASING, SNAPSHOTTING, RESTORING -> true;
      case ALLOCATED, PROVISIONED, FAILED -> false;
    };
  }
}
