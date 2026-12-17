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

class SlotTimeoutPropertiesTest {

  @Test
  void defaults_passValidation() {
    SlotTimeoutProperties props = new SlotTimeoutProperties();

    assertThat(props.getMaxTimeout()).isEqualTo(Duration.ofHours(1));
    assertThat(props.getScanInterval()).isEqualTo(Duration.ofSeconds(60));
    assertThat(props.getTransitionReconcile()).isEqualTo(Duration.ofMinutes(10));
    assertThat(props.getSweepBatchSize()).isEqualTo(10);
    assertThat(props.getClaimRetryAttempts()).isEqualTo(3);
    assertThat(props.getClaimRetryBackoff()).isEqualTo(Duration.ofSeconds(5));
    assertThatCode(props::validate).doesNotThrowAnyException();
  }

  @Test
  void sweepBatchSizeZero_rejected() {
    SlotTimeoutProperties props = new SlotTimeoutProperties();
    props.setSweepBatchSize(0);
    assertThatThrownBy(props::validate)
        .isInstanceOf(InternalErrorException.class)
        .hasMessageContaining("sweep-batch-size");
  }

  @Test
  void claimRetryAttemptsZero_rejected() {
    SlotTimeoutProperties props = new SlotTimeoutProperties();
    props.setClaimRetryAttempts(0);
    assertThatThrownBy(props::validate)
        .isInstanceOf(InternalErrorException.class)
        .hasMessageContaining("claim-retry-attempts");
  }

  @Test
  void claimRetryBackoffNegative_rejected() {
    SlotTimeoutProperties props = new SlotTimeoutProperties();
    props.setClaimRetryBackoff(Duration.ofSeconds(-1));
    assertThatThrownBy(props::validate)
        .isInstanceOf(InternalErrorException.class)
        .hasMessageContaining("claim-retry-backoff");
  }

  @Test
  void maxBelowOneSecond_rejected() {
    SlotTimeoutProperties props = new SlotTimeoutProperties();
    props.setMaxTimeout(Duration.ofMillis(500));
    assertThatThrownBy(props::validate)
        .isInstanceOf(InternalErrorException.class)
        .hasMessageContaining("max-timeout");
  }

  @Test
  void maxAtOneSecond_allowed() {
    SlotTimeoutProperties props = new SlotTimeoutProperties();
    props.setMaxTimeout(Duration.ofSeconds(1));
    assertThatCode(props::validate).doesNotThrowAnyException();
  }

  @Test
  void scanIntervalBelowOneSecond_rejected() {
    SlotTimeoutProperties props = new SlotTimeoutProperties();
    props.setScanInterval(Duration.ofMillis(500));
    assertThatThrownBy(props::validate)
        .isInstanceOf(InternalErrorException.class)
        .hasMessageContaining("scan-interval");
  }

  @Test
  void transitionReconcileBelowScanInterval_rejected() {
    SlotTimeoutProperties props = new SlotTimeoutProperties();
    props.setScanInterval(Duration.ofSeconds(60));
    props.setTransitionReconcile(Duration.ofSeconds(30));
    assertThatThrownBy(props::validate)
        .isInstanceOf(InternalErrorException.class)
        .hasMessageContaining("transition-reconcile");
  }

  @Test
  void transitionReconcileEqualsScanInterval_allowed() {
    SlotTimeoutProperties props = new SlotTimeoutProperties();
    props.setScanInterval(Duration.ofSeconds(5));
    props.setTransitionReconcile(Duration.ofSeconds(5));
    assertThatCode(props::validate).doesNotThrowAnyException();
  }
}
