/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.hatchet;

import com.wxcount.kailash.sdk.dto.SlotSpec;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.ObjectMapper;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

class HatchetSlotSpecTest {

  private final ObjectMapper mapper =
      new ObjectMapper().rebuild().registerSubtypes(HatchetSlotSpec.class).build();

  @Test
  void category_isHatchet() {
    assertEquals("hatchet", new HatchetSlotSpec().category());
  }

  @Test
  void resourceName_isSlotIdPlaceholder() {

    assertEquals("kailash-slot-slot-123", new HatchetSlotSpec().resourceName("slot-123"));
  }

  @Test
  void seed_defaultNull() {

    org.junit.jupiter.api.Assertions.assertNull(new HatchetSlotSpec().seed());
  }

  @Test
  void polymorphicSerialization_roundTrip() throws Exception {
    SlotSpec spec = new HatchetSlotSpec();
    String json = mapper.writeValueAsString(spec);
    assertTrue(json.contains("\"category\":\"hatchet\""), json);
    SlotSpec back = mapper.readValue(json, SlotSpec.class);
    assertInstanceOf(HatchetSlotSpec.class, back);
  }
}
