/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.sdk.dto.audit;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class GranularityTest {

  @Test
  void values_countIs2() {
    assertEquals(2, Granularity.values().length);
  }

  @Test
  void valueOf_roundTrip() {
    for (Granularity g : Granularity.values()) {
      assertEquals(g, Granularity.valueOf(g.name()));
    }
  }

  @Test
  void allGranularities_present() {
    assertEquals(Granularity.HOUR, Granularity.valueOf("HOUR"));
    assertEquals(Granularity.DAY, Granularity.valueOf("DAY"));
  }
}
