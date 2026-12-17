/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.audit;

import com.wxcount.common.exception.InternalErrorException;
import java.time.Duration;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AuditRetentionPropertiesTest {

  @Test
  void defaults_passValidation() {
    AuditRetentionProperties props = new AuditRetentionProperties();

    assertThat(props.getRetention()).isEqualTo(Duration.ofHours(720));
    assertThat(props.getRetentionScanInterval()).isEqualTo(Duration.ofHours(1));
    assertThatCode(props::validate).doesNotThrowAnyException();
  }

  @Test
  void scanIntervalBelowOneSecond_rejected() {
    AuditRetentionProperties props = new AuditRetentionProperties();
    props.setRetentionScanInterval(Duration.ofMillis(500));
    assertThatThrownBy(props::validate)
        .isInstanceOf(InternalErrorException.class)
        .hasMessageContaining("retention-scan-interval");
  }

  @Test
  void scanIntervalAtOneSecond_allowed() {
    AuditRetentionProperties props = new AuditRetentionProperties();
    props.setRetention(Duration.ofHours(24));
    props.setRetentionScanInterval(Duration.ofSeconds(1));
    assertThatCode(props::validate).doesNotThrowAnyException();
  }

  @Test
  void retentionZero_permanent_isLegal() {

    AuditRetentionProperties props = new AuditRetentionProperties();
    props.setRetention(Duration.ZERO);
    assertThatCode(props::validate).doesNotThrowAnyException();
  }

  @Test
  void retentionNegative_permanent_isLegal() {
    AuditRetentionProperties props = new AuditRetentionProperties();
    props.setRetention(Duration.ofHours(-1));
    assertThatCode(props::validate).doesNotThrowAnyException();
  }
}
