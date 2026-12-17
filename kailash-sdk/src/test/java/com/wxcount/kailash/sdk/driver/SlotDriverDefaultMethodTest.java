/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.sdk.driver;

import com.wxcount.kailash.sdk.test.harness.InMemoryContractDriver;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class SlotDriverDefaultMethodTest {

  @Test
  void performsInlineSeedProvision_defaultFalse() {
    assertThat(new InMemoryContractDriver(true, true).performsInlineSeedProvision()).isFalse();
  }
}
