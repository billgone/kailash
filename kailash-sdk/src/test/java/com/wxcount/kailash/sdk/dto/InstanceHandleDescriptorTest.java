/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.sdk.dto;

import java.util.Map;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class InstanceHandleDescriptorTest {

  private static final SlotCredentials ADMIN = new SlotCredentials("kailash", "kailash", null);

  @Test
  void toDescriptor_stripsAdminCredentialsAndAttributes() {
    InstanceHandle handle =
        new InstanceHandle(
            "it-pg",
            "postgresql",
            "18",
            "jdbc:pg://h:5432/db",
            null,
            ADMIN,
            Map.of("zone", "east"));
    InstanceDescriptor desc = handle.toDescriptor(true, 3L, 10);
    assertEquals("it-pg", desc.name());
    assertEquals("postgresql", desc.category());
    assertEquals("18", desc.version());
    assertEquals("jdbc:pg://h:5432/db", desc.endpoint());
    assertNull(desc.managementUrl());
    assertTrue(desc.healthy());
    assertEquals(3L, desc.activeSlots());
    assertEquals(10, desc.capacity());

    assertNull(desc.lastProbedAt());
    assertNull(desc.lastProbeDetail());
    assertNull(desc.gauges());
  }

  @Test
  void toDescriptor_nullVersion_preservesNull() {
    InstanceHandle handle =
        new InstanceHandle("it-redis", "redis", null, "redis://h:6379", null, null, null);
    InstanceDescriptor desc = handle.toDescriptor(false, 0L, 16);
    assertNull(desc.version());
    assertEquals(false, desc.healthy());
    assertEquals(0L, desc.activeSlots());
    assertEquals(16, desc.capacity());
  }

  @Test
  void toDescriptor_withManagementUrl() {
    InstanceHandle handle =
        new InstanceHandle(
            "it-hatchet", "hatchet", null, "hatchet:7077", "http://hatchet:8888", ADMIN, null);
    InstanceDescriptor desc = handle.toDescriptor(true, 1L, 50);
    assertEquals("http://hatchet:8888", desc.managementUrl());
  }
}
