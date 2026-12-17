/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.sdk.dto;

import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class InstanceHealthTest {

  @Test
  void upFactory_noContexts() {
    InstanceHealth h = InstanceHealth.up("tcp reachable");
    assertTrue(h.up());
    assertEquals("tcp reachable", h.detail());
    assertTrue(h.discoveredContexts().isEmpty());
  }

  @Test
  void upFactory_withContexts() {
    InstanceHealth h = InstanceHealth.up("cdp ok", Set.of("ctx-1", "ctx-2"));
    assertTrue(h.up());
    assertEquals("cdp ok", h.detail());
    assertEquals(Set.of("ctx-1", "ctx-2"), h.discoveredContexts());
  }

  @Test
  void downFactory() {
    InstanceHealth h = InstanceHealth.down("connection refused");
    assertFalse(h.up());
    assertEquals("connection refused", h.detail());
    assertTrue(h.discoveredContexts().isEmpty());
  }

  @Test
  void nullContexts_normalizedToEmptySet() {
    InstanceHealth h = new InstanceHealth(true, "ok", null, null);
    assertTrue(h.discoveredContexts().isEmpty());

    assertNull(h.gauges());
  }

  @Test
  void defensiveCopy_originalSetMutationDoesNotAffect() {
    Set<String> original = new java.util.HashSet<>(Set.of("a"));
    InstanceHealth h = new InstanceHealth(true, "ok", original, null);
    original.add("b");
    assertEquals(Set.of("a"), h.discoveredContexts());
  }

  @Test
  void upWithGaugesCarriesWatermark() {
    InstanceHealth h =
        InstanceHealth.up("SELECT 1 ok", Map.of("connections", 26L, "connections_limit", 100L));
    assertTrue(h.up());
    assertEquals(26L, h.gauges().get("connections"));
    assertEquals(100L, h.gauges().get("connections_limit"));
    assertNull(InstanceHealth.up("ok").gauges());
  }

  @Test
  void equality_sameValues() {
    InstanceHealth a = InstanceHealth.up("ok");
    InstanceHealth b = InstanceHealth.up("ok");
    assertEquals(a, b);
    assertEquals(a.hashCode(), b.hashCode());
  }
}
