/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.cdprelay.core;

import com.wxcount.common.exception.InternalErrorException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.util.unit.DataSize;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class RelayPropertiesTest {

  @Test
  @DisplayName(
      "① default maxFrameSize = 64MB"
          + " (kailash/docs/superpowers/specs/2026-09-05-kailash-chrome-cdp-design.md §6)")
  void defaultIs64Mb() {
    assertThat(new RelayProperties().getMaxFrameSize()).isEqualTo(DataSize.ofMegabytes(64));
  }

  @Test
  @DisplayName("② valid boundaries: 1B and Integer.MAX_VALUE bytes both pass validation")
  void validBoundaries_pass() {
    RelayProperties lower = new RelayProperties();
    lower.setMaxFrameSize(DataSize.ofBytes(1));
    lower.validate();
    assertThat(lower.getMaxFrameSize().toBytes()).isEqualTo(1L);

    RelayProperties upper = new RelayProperties();
    upper.setMaxFrameSize(DataSize.ofBytes(Integer.MAX_VALUE));
    upper.validate();
    assertThat(upper.getMaxFrameSize().toBytes()).isEqualTo((long) Integer.MAX_VALUE);
  }

  @Test
  @DisplayName("④ maxConnectionsPerSlot defaults to 4 and accepts 1")
  void connectionLimit_defaultAndLowerBoundary() {
    RelayProperties properties = new RelayProperties();
    assertThat(properties.getMaxConnectionsPerSlot()).isEqualTo(4);
    properties.setMaxConnectionsPerSlot(1);
    properties.validate();
    assertThat(properties.getMaxConnectionsPerSlot()).isEqualTo(1);
  }

  @Test
  @DisplayName("⑤ maxConnectionsPerSlot below 1 fails fast")
  void connectionLimit_belowMinimumThrows() {
    RelayProperties properties = new RelayProperties();
    properties.setMaxConnectionsPerSlot(0);
    assertThatThrownBy(properties::validate)
        .isInstanceOf(InternalErrorException.class)
        .hasMessageContaining("max-connections-per-slot");
  }

  @Test
  @DisplayName(
      "③ invalid values: 0B / above Integer.MAX_VALUE bytes → InternalErrorException"
          + " (fail-fast)")
  void invalidValues_throw() {
    RelayProperties zero = new RelayProperties();
    zero.setMaxFrameSize(DataSize.ofBytes(0));
    assertThatThrownBy(zero::validate)
        .isInstanceOf(InternalErrorException.class)
        .hasMessageContaining("max-frame-size");

    RelayProperties overflow = new RelayProperties();
    overflow.setMaxFrameSize(DataSize.ofBytes((long) Integer.MAX_VALUE + 1));
    assertThatThrownBy(overflow::validate)
        .isInstanceOf(InternalErrorException.class)
        .hasMessageContaining("max-frame-size");
  }

  @Test
  @DisplayName("⑥ default maxRequestSize = 8MiB, independent of maxFrameSize")
  void maxRequestSize_defaultIs8MiB() {
    RelayProperties properties = new RelayProperties();
    assertThat(properties.getMaxRequestSize()).isEqualTo(DataSize.ofMegabytes(8));

    assertThat(properties.getMaxFrameSize()).isEqualTo(DataSize.ofMegabytes(64));
    properties.setMaxRequestSize(DataSize.ofMegabytes(16));
    properties.validate();
    assertThat(properties.getMaxRequestSize()).isEqualTo(DataSize.ofMegabytes(16));
    assertThat(properties.getMaxFrameSize()).isEqualTo(DataSize.ofMegabytes(64));
  }

  @Test
  @DisplayName("⑦ maxRequestSize valid boundaries: 1B and Integer.MAX_VALUE bytes both pass")
  void maxRequestSize_validBoundaries_pass() {
    RelayProperties lower = new RelayProperties();
    lower.setMaxRequestSize(DataSize.ofBytes(1));
    lower.validate();
    assertThat(lower.getMaxRequestSize().toBytes()).isEqualTo(1L);

    RelayProperties upper = new RelayProperties();
    upper.setMaxRequestSize(DataSize.ofBytes(Integer.MAX_VALUE));
    upper.validate();
    assertThat(upper.getMaxRequestSize().toBytes()).isEqualTo((long) Integer.MAX_VALUE);
  }

  @Test
  @DisplayName(
      "⑧ maxRequestSize invalid values: 0B / above Integer.MAX_VALUE bytes → fail-fast message"
          + " names max-request-size")
  void maxRequestSize_invalidValues_throw() {
    RelayProperties zero = new RelayProperties();
    zero.setMaxRequestSize(DataSize.ofBytes(0));
    assertThatThrownBy(zero::validate)
        .isInstanceOf(InternalErrorException.class)
        .hasMessageContaining("max-request-size")
        .hasMessageNotContaining("max-frame-size");

    RelayProperties overflow = new RelayProperties();
    overflow.setMaxRequestSize(DataSize.ofBytes((long) Integer.MAX_VALUE + 1));
    assertThatThrownBy(overflow::validate)
        .isInstanceOf(InternalErrorException.class)
        .hasMessageContaining("max-request-size")
        .hasMessageNotContaining("max-frame-size");
  }
}
