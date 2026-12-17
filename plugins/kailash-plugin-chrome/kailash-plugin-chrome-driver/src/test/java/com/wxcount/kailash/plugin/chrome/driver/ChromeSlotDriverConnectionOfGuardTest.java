/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.chrome.driver;

import com.wxcount.kailash.plugin.chrome.ChromeConnection;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ChromeSlotDriverConnectionOfGuardTest {

  @Test
  @DisplayName("happy path: http URL → ChromeConnection(scheme, host, port, cdp path)")
  void happyPath() {
    ChromeConnection connection = ChromeSlotDriver.connectionOf("http://127.0.0.1:9222", "kg-x");

    assertThat(connection.scheme()).isEqualTo("http");
    assertThat(connection.host()).isEqualTo("127.0.0.1");
    assertThat(connection.port()).isEqualTo(9222);
    assertThat(connection.path()).isEqualTo("/api/slots/kg-x/cdp");
  }

  @Test
  @DisplayName("scheme not http/https → IllegalArgumentException")
  void nonHttpScheme_rejected() {
    assertThatThrownBy(() -> ChromeSlotDriver.connectionOf("ftp://127.0.0.1:9222", "kg-x"))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("scheme must be http or https");
  }

  @Test
  @DisplayName("missing host → IllegalArgumentException")
  void missingHost_rejected() {
    assertThatThrownBy(() -> ChromeSlotDriver.connectionOf("http:///9222", "kg-x"))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("missing host");
  }

  @Test
  @DisplayName("missing port → IllegalArgumentException")
  void missingPort_rejected() {
    assertThatThrownBy(() -> ChromeSlotDriver.connectionOf("http://127.0.0.1", "kg-x"))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("missing port");
  }
}
