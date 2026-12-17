/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.sdk.audit;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class TriggerSourceTest {

  @Test
  void values_countIs2() {
    assertEquals(2, TriggerSource.values().length);
  }

  @Test
  void valueOf_roundTrip() {
    for (TriggerSource t : TriggerSource.values()) {
      assertEquals(t, TriggerSource.valueOf(t.name()));
    }
  }

  @Test
  void allSources_present() {
    assertEquals(TriggerSource.API, TriggerSource.valueOf("API"));
    assertEquals(TriggerSource.SWEEPER, TriggerSource.valueOf("SWEEPER"));
  }
}
