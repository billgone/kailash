/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.demo;

import com.wxcount.kailash.sdk.dto.SeedPayload;
import com.wxcount.kailash.sdk.dto.SeedSpec;
import com.wxcount.kailash.sdk.dto.ShellSpec;
import com.wxcount.kailash.sdk.dto.SlotSpec;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DemoSpecModuleTest {

  private final DemoSpecModule module = new DemoSpecModule();

  @Test
  void slotSpecType_isDemoSlotSpec() {
    assertEquals(DemoSlotSpec.class, module.slotSpecType());
    assertTrue(SlotSpec.class.isAssignableFrom(module.slotSpecType()));
  }

  @Test
  void seedSpecType_isDemoSeedSpec() {
    assertEquals(DemoSeedSpec.class, module.seedSpecType());
    assertTrue(SeedSpec.class.isAssignableFrom(module.seedSpecType()));
  }

  @Test
  void description_nonBlank() {
    org.junit.jupiter.api.Assertions.assertFalse(module.description().isBlank());
  }

  @Test
  void usage_nonBlank() {
    org.junit.jupiter.api.Assertions.assertFalse(module.usage().isBlank());
  }

  @Test
  void toShellSpec_and_toSeedPayload() {
    DemoSlotSpec spec = new DemoSlotSpec("label", null);
    spec.setPrecreateResource(Boolean.TRUE);
    ShellSpec shell = module.toShellSpec(spec);
    assertTrue(shell.precreateResource());
    assertNull(module.toSeedPayload(spec));

    DemoSlotSpec withSeed =
        new DemoSlotSpec("label", new DemoSeedSpec(java.util.List.of("a", "b")));
    DemoSeedPayload payload = (DemoSeedPayload) module.toSeedPayload(withSeed);
    assertNotNull(payload);
    assertTrue(java.util.List.of("a", "b").equals(payload.entries()));
  }

  @Test
  void payloadType_isDemoSeedPayload() {

    assertEquals(DemoSeedPayload.class, module.payloadType());
    assertTrue(SeedPayload.class.isAssignableFrom(module.payloadType()));
  }
}
