/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.sdk.dto;

import java.util.Set;

/**
 * The per-instance reconciliation result (the return value of {@code SlotDriver#reconcile},
 * redis-pinned/ns delivery decision 33, spec §10.2 — spec = workspace
 * docs/superpowers/specs/2026-11-11-redis-pinned-ns-design.md).
 *
 * <p>After a driver reconciles one instance it reports the facts of "what was missing / what was
 * cleaned up / what was repaired" to the engine — <b>a driver only reports and cleans up
 * infrastructure (orphan routes, leftover ACLs), it never changes slot state directly</b>: turning
 * the ids in {@code missingResourceSlotIds} into FAILED is the engine's job (a conditional database
 * update, see the FAILED semantics section of the {@code SlotDriver#reconcile} javadoc).
 *
 * @param missingResourceSlotIds the slotIds of active slots whose underlying resource can no longer
 *     be found on the instance (e.g. the db was deleted / the route was lost) — the engine
 *     conditionally updates each id to FAILED (only ALLOCATED/PROVISIONED may be set; 0 rows
 *     affected = the state was already changed by a concurrent flow, give up). Report only, never
 *     rebuild slot credentials
 * @param deletedRouteSlotIds the slotIds of the orphan routes deleted in this run (orphan = a route
 *     outside the accidental-deletion guard set — all undeleted slot rows of that instance; when
 *     the data source read fails nothing is cleaned in this run at all, see the reconcile exception
 *     semantics)
 * @param deletedAclUsernames the orphan ACL usernames deleted in this run (orphan rule same as
 *     above)
 * @param helperUserRestored whether the idempotent restore of the restricted helper account (the
 *     {@code kailash-db-mover} of redis-pinned/ns) ran in this pass — {@code false} = it was
 *     already healthy and needed no restore, or this category has no helper-account concept
 * @author kailash-sdk
 * @since 0.5.26
 */
public record ReconcileResult(
    Set<String> missingResourceSlotIds,
    Set<String> deletedRouteSlotIds,
    Set<String> deletedAclUsernames,
    boolean helperUserRestored) {

  public ReconcileResult {
    missingResourceSlotIds =
        missingResourceSlotIds == null ? Set.of() : Set.copyOf(missingResourceSlotIds);
    deletedRouteSlotIds = deletedRouteSlotIds == null ? Set.of() : Set.copyOf(deletedRouteSlotIds);
    deletedAclUsernames = deletedAclUsernames == null ? Set.of() : Set.copyOf(deletedAclUsernames);
  }
}
