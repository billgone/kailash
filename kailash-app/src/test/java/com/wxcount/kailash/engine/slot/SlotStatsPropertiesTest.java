/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.slot;

import com.wxcount.common.exception.InternalErrorException;
import java.time.Duration;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class SlotStatsPropertiesTest {

  @Test
  void defaults_passValidation() {
    SlotStatsProperties props = new SlotStatsProperties();

    assertThat(props.getSampleInterval()).isEqualTo(Duration.ofMinutes(5));
    assertThat(props.isEnabled()).isTrue();
    assertThat(props.getRetention()).isEqualTo(Duration.ofDays(30));
    assertThat(props.getRollupInterval()).isEqualTo(Duration.ofMinutes(5));
    assertThat(props.getRetentionScanInterval()).isEqualTo(Duration.ofHours(1));
    assertThatCode(props::validate).doesNotThrowAnyException();
  }

  @Test
  void sampleIntervalZero_rejected() {
    SlotStatsProperties props = new SlotStatsProperties();
    props.setSampleInterval(Duration.ZERO);
    assertThatThrownBy(props::validate)
        .isInstanceOf(InternalErrorException.class)
        .hasMessageContaining("sample-interval");
  }

  @Test
  void sampleIntervalNegative_rejected() {
    SlotStatsProperties props = new SlotStatsProperties();
    props.setSampleInterval(Duration.ofSeconds(-1));
    assertThatThrownBy(props::validate)
        .isInstanceOf(InternalErrorException.class)
        .hasMessageContaining("sample-interval");
  }

  @Test
  void rollupIntervalZeroOrNegative_rejected() {
    SlotStatsProperties props = new SlotStatsProperties();
    props.setRollupInterval(Duration.ZERO);
    assertThatThrownBy(props::validate)
        .isInstanceOf(InternalErrorException.class)
        .hasMessageContaining("rollup-interval");
    props.setRollupInterval(Duration.ofMinutes(-5));
    assertThatThrownBy(props::validate)
        .isInstanceOf(InternalErrorException.class)
        .hasMessageContaining("rollup-interval");
  }

  @Test
  void retentionZero_permanent_isLegal() {

    SlotStatsProperties props = new SlotStatsProperties();
    props.setRetention(Duration.ZERO);
    assertThatCode(props::validate).doesNotThrowAnyException();
  }

  @Test
  void retentionNegative_permanent_isLegal() {
    SlotStatsProperties props = new SlotStatsProperties();
    props.setRetention(Duration.ofDays(-1));
    assertThatCode(props::validate).doesNotThrowAnyException();
  }

  @Test
  void retentionScanIntervalBelowOneSecond_rejected() {
    SlotStatsProperties props = new SlotStatsProperties();
    props.setRetentionScanInterval(Duration.ofMillis(500));
    assertThatThrownBy(props::validate)
        .isInstanceOf(InternalErrorException.class)
        .hasMessageContaining("retention-scan-interval");
  }
}
