/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.hatchet;

import com.wxcount.kailash.sdk.dto.SlotSpec;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class HatchetSpecModuleTest {

  private final HatchetSpecModule module = new HatchetSpecModule();

  @Test
  void slotSpecType_isHatchetSlotSpec() {
    assertEquals(HatchetSlotSpec.class, module.slotSpecType());
  }

  @Test
  void seedSpecType_defaultNull() {
    assertNull(module.seedSpecType());
  }

  @Test
  void slotSpecType_isSlotSpecSubtype() {

    org.junit.jupiter.api.Assertions.assertTrue(
        SlotSpec.class.isAssignableFrom(module.slotSpecType()));
  }

  @Test
  void description_nonBlank() {
    org.junit.jupiter.api.Assertions.assertFalse(module.description().isBlank());
    org.junit.jupiter.api.Assertions.assertTrue(module.description().contains("Hatchet"));
  }

  @Test
  void usage_nonBlank() {
    org.junit.jupiter.api.Assertions.assertFalse(module.usage().isBlank());
  }
}
