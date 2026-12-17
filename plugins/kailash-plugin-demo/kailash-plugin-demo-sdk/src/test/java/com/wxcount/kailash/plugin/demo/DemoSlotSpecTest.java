/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.demo;

import java.util.List;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DemoSlotSpecTest {

  @Test
  void category_isDemo() {
    assertEquals("demo", new DemoSlotSpec("lbl", null).category());
  }

  @Test
  void resourceName_isSlotIdPlaceholder() {

    assertEquals("demo-slot-9", new DemoSlotSpec("lbl", null).resourceName("slot-9"));
  }

  @Test
  void nullSeed_normalizeToEmptySeed() {
    DemoSlotSpec spec = new DemoSlotSpec("lbl", null);
    assertNotNull(spec.seed());
    assertTrue(spec.seed().isEmpty());
  }

  @Test
  void label_accessorReturnsConstructorValue() {
    DemoSlotSpec spec = new DemoSlotSpec("my-label", new DemoSeedSpec(List.of("x")));
    assertEquals("my-label", spec.label());
    assertEquals(List.of("x"), spec.seed().entries());
  }
}
