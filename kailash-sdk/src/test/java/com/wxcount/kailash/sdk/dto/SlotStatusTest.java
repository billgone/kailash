/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.sdk.dto;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertArrayEquals;

class SlotStatusTest {

  @Test
  void values_containsLifecycleOrderedStatuses() {
    SlotStatus[] expected = {
      SlotStatus.ALLOCATING,
      SlotStatus.ALLOCATED,
      SlotStatus.PROVISIONING,
      SlotStatus.PROVISIONED,
      SlotStatus.FAILED,
      SlotStatus.RELEASING,
      SlotStatus.SNAPSHOTTING,
      SlotStatus.RESTORING
    };
    assertArrayEquals(expected, SlotStatus.values());
  }

  @Test
  void isTransitional_trueForAllFiveTransitionalStates() {
    assertThat(SlotStatus.ALLOCATING.isTransitional()).isTrue();
    assertThat(SlotStatus.PROVISIONING.isTransitional()).isTrue();
    assertThat(SlotStatus.RELEASING.isTransitional()).isTrue();
    assertThat(SlotStatus.SNAPSHOTTING.isTransitional()).isTrue();
    assertThat(SlotStatus.RESTORING.isTransitional()).isTrue();
  }

  @Test
  void isTransitional_falseForAllThreeStableStates() {
    assertThat(SlotStatus.ALLOCATED.isTransitional()).isFalse();
    assertThat(SlotStatus.PROVISIONED.isTransitional()).isFalse();
    assertThat(SlotStatus.FAILED.isTransitional()).isFalse();
  }
}
