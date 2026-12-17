/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.sdk.dto;

import java.util.HashSet;
import java.util.Set;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ReconcileResultTest {

  @Test
  void nullSets_normalizedToEmptySets() {
    ReconcileResult r = new ReconcileResult(null, null, null, false);
    assertTrue(r.missingResourceSlotIds().isEmpty());
    assertTrue(r.deletedRouteSlotIds().isEmpty());
    assertTrue(r.deletedAclUsernames().isEmpty());
    assertFalse(r.helperUserRestored());
  }

  @Test
  void defensiveCopy_originalSetMutationDoesNotAffect() {
    Set<String> missing = new HashSet<>(Set.of("slot-1"));
    Set<String> routes = new HashSet<>(Set.of("slot-2"));
    Set<String> acls = new HashSet<>(Set.of("slot-3"));
    ReconcileResult r = new ReconcileResult(missing, routes, acls, true);
    missing.add("slot-9");
    routes.add("slot-9");
    acls.add("slot-9");
    assertEquals(Set.of("slot-1"), r.missingResourceSlotIds());
    assertEquals(Set.of("slot-2"), r.deletedRouteSlotIds());
    assertEquals(Set.of("slot-3"), r.deletedAclUsernames());
    assertTrue(r.helperUserRestored());
  }

  @Test
  void equality_sameValues() {
    ReconcileResult a = new ReconcileResult(Set.of("slot-1"), Set.of(), Set.of("u-1"), true);
    ReconcileResult b = new ReconcileResult(Set.of("slot-1"), Set.of(), Set.of("u-1"), true);
    assertEquals(a, b);
    assertEquals(a.hashCode(), b.hashCode());
  }
}
