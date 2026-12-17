/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.cdprelay.core;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class UpstreamCloseCodeTest {

  @Test
  @DisplayName("sendable codes pass through unchanged: 1000/1001/1008/1011/3000/4999")
  void sendableCodes_passThrough() {
    assertThat(UpstreamConnection.sendableCloseCode(1000)).isEqualTo(1000);
    assertThat(UpstreamConnection.sendableCloseCode(1001)).isEqualTo(1001);
    assertThat(UpstreamConnection.sendableCloseCode(1008)).isEqualTo(1008);
    assertThat(UpstreamConnection.sendableCloseCode(1011)).isEqualTo(1011);
    assertThat(UpstreamConnection.sendableCloseCode(3000)).isEqualTo(3000);
    assertThat(UpstreamConnection.sendableCloseCode(4999)).isEqualTo(4999);
  }

  @Test
  @DisplayName(
      "JDK-forbidden codes normalized to 1011:"
          + " 1002/1003/1004/1005/1006/1007/1009/1010/1012/1013/1014/1015")
  void jdkForbiddenCodes_normalizedTo1011() {
    assertThat(UpstreamConnection.sendableCloseCode(1002)).isEqualTo(1011);
    assertThat(UpstreamConnection.sendableCloseCode(1003)).isEqualTo(1011);
    assertThat(UpstreamConnection.sendableCloseCode(1004)).isEqualTo(1011);
    assertThat(UpstreamConnection.sendableCloseCode(1005)).isEqualTo(1011);
    assertThat(UpstreamConnection.sendableCloseCode(1006)).isEqualTo(1011);
    assertThat(UpstreamConnection.sendableCloseCode(1007)).isEqualTo(1011);
    assertThat(UpstreamConnection.sendableCloseCode(1009)).isEqualTo(1011);
    assertThat(UpstreamConnection.sendableCloseCode(1010)).isEqualTo(1011);
    assertThat(UpstreamConnection.sendableCloseCode(1012)).isEqualTo(1011);
    assertThat(UpstreamConnection.sendableCloseCode(1013)).isEqualTo(1011);
    assertThat(UpstreamConnection.sendableCloseCode(1014)).isEqualTo(1011);
    assertThat(UpstreamConnection.sendableCloseCode(1015)).isEqualTo(1011);
  }

  @Test
  @DisplayName(
      "out-of-range/undefined segments normalized to 1011: below 1000, [1016, 2999],"
          + " above 4999")
  void undefinedAndOutOfRangeCodes_normalizedTo1011() {
    assertThat(UpstreamConnection.sendableCloseCode(0)).isEqualTo(1011);
    assertThat(UpstreamConnection.sendableCloseCode(999)).isEqualTo(1011);
    assertThat(UpstreamConnection.sendableCloseCode(1016)).isEqualTo(1011);
    assertThat(UpstreamConnection.sendableCloseCode(2000)).isEqualTo(1011);
    assertThat(UpstreamConnection.sendableCloseCode(2999)).isEqualTo(1011);
    assertThat(UpstreamConnection.sendableCloseCode(5000)).isEqualTo(1011);
    assertThat(UpstreamConnection.sendableCloseCode(65535)).isEqualTo(1011);
  }
}
