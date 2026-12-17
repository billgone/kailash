/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.placement;

import com.wxcount.common.exception.InternalErrorException;
import java.time.Duration;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PlacementPropertiesTest {

  @Test
  void validate_passesOnPositiveDurations() {
    PlacementProperties props = new PlacementProperties();
    props.setAffinityTtl(Duration.ofMinutes(10));
    props.setAffinityScanInterval(Duration.ofSeconds(30));
    assertThatCode(props::validate).doesNotThrowAnyException();
  }

  @Test
  void validate_rejectsNonPositiveTtl() {
    PlacementProperties props = new PlacementProperties();
    props.setAffinityTtl(Duration.ZERO);
    props.setAffinityScanInterval(Duration.ofSeconds(30));
    assertThatThrownBy(props::validate)
        .isInstanceOf(InternalErrorException.class)
        .hasMessageContaining("kailash.placement.affinity-ttl")
        .extracting(e -> ((InternalErrorException) e).getErrorCode().httpStatus())
        .isEqualTo(500);
  }

  @Test
  void validate_rejectsNegativeScanInterval() {
    PlacementProperties props = new PlacementProperties();
    props.setAffinityTtl(Duration.ofMinutes(10));
    props.setAffinityScanInterval(Duration.ofSeconds(-1));
    assertThatThrownBy(props::validate)
        .isInstanceOf(InternalErrorException.class)
        .hasMessageContaining("kailash.placement.affinity-scan-interval");
  }
}
