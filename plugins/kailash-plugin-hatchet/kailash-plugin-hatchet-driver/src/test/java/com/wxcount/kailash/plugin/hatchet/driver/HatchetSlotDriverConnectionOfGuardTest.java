/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.hatchet.driver;

import com.wxcount.common.exception.BadRequestException;
import com.wxcount.kailash.plugin.hatchet.HatchetConnection;
import com.wxcount.kailash.sdk.dto.InstanceHandle;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.entry;

class HatchetSlotDriverConnectionOfGuardTest {

  private static InstanceHandle handle(String endpoint, String managementUrl) {
    return new InstanceHandle("it-hatchet", "hatchet", null, endpoint, managementUrl, null, null);
  }

  @Test
  @DisplayName("happy path: bare host:port → HatchetConnection(host, port, managementUrl 透传)")
  void happyPath() {
    HatchetConnection connection =
        HatchetSlotDriver.connectionOf(handle("10.0.0.5:7077", "http://mgmt:18888"));

    assertThat(connection.scheme()).isNull();
    assertThat(connection.host()).isEqualTo("10.0.0.5");
    assertThat(connection.port()).isEqualTo(7077);
    assertThat(connection.managementUrl()).isEqualTo("http://mgmt:18888");
  }

  @Test
  @DisplayName("null endpoint → 400")
  void nullEndpoint_rejected() {
    assertThatThrownBy(() -> HatchetSlotDriver.connectionOf(handle(null, null)))
        .isInstanceOf(BadRequestException.class)
        .hasMessageContaining("invalid hatchet instance endpoint");
  }

  @Test
  @DisplayName("URL 形态（含 ://）→ 400（注册形态是裸 host:port）")
  void urlForm_rejected() {
    assertThatThrownBy(() -> HatchetSlotDriver.connectionOf(handle("http://10.0.0.5:7077", null)))
        .isInstanceOf(BadRequestException.class)
        .hasMessageContaining("bare <host>:<port>");
  }

  @Test
  @DisplayName("missing :<port> → 400")
  void missingPortSegment_rejected() {
    assertThatThrownBy(() -> HatchetSlotDriver.connectionOf(handle("10.0.0.5", null)))
        .isInstanceOf(BadRequestException.class)
        .hasMessageContaining("missing :<port>");
  }

  @Test
  @DisplayName("non-numeric port → 400")
  void nonNumericPort_rejected() {
    assertThatThrownBy(() -> HatchetSlotDriver.connectionOf(handle("10.0.0.5:grpc", null)))
        .isInstanceOf(BadRequestException.class)
        .hasMessageContaining("port is not a number");
  }

  @Test
  @DisplayName("IPv6 方括号形态：[::1]:7077 → host 裸值 ::1（不含方括号），urls.grpc 单层括号 [::1]:7077")
  void ipv6Bracketed_hostBareAndUrlSingleBracketed() {
    HatchetConnection connection =
        HatchetSlotDriver.connectionOf(handle("[::1]:7077", "http://mgmt:18888"));

    assertThat(connection.host()).isEqualTo("::1");
    assertThat(connection.port()).isEqualTo(7077);
    assertThat(connection.scheme()).isNull();
    assertThat(connection.managementUrl()).isEqualTo("http://mgmt:18888");

    assertThat(connection.deriveUrls(null)).containsExactly(entry("grpc", "[::1]:7077"));
  }

  @Test
  @DisplayName("IPv4 不变式：192.0.2.1:17077 → host/port 原样，urls.grpc 不加括号")
  void ipv4HostPort_invariant() {
    HatchetConnection connection = HatchetSlotDriver.connectionOf(handle("192.0.2.1:17077", null));

    assertThat(connection.host()).isEqualTo("192.0.2.1");
    assertThat(connection.port()).isEqualTo(17077);
    assertThat(connection.deriveUrls(null)).containsExactly(entry("grpc", "192.0.2.1:17077"));
  }

  @Test
  @DisplayName("畸形 [::1:7077（缺右括号）→ 400")
  void unterminatedBracket_rejected() {
    assertThatThrownBy(() -> HatchetSlotDriver.connectionOf(handle("[::1:7077", null)))
        .isInstanceOf(BadRequestException.class)
        .hasMessageContaining("unterminated IPv6 bracket");
  }

  @Test
  @DisplayName("方括号后缺端口（[::1]）→ 400")
  void bracketWithoutPort_rejected() {
    assertThatThrownBy(() -> HatchetSlotDriver.connectionOf(handle("[::1]", null)))
        .isInstanceOf(BadRequestException.class)
        .hasMessageContaining("missing :<port>");
  }

  @Test
  @DisplayName("空括号 host（[]:7077）→ 400 empty host")
  void emptyBracketedHost_rejected() {
    assertThatThrownBy(() -> HatchetSlotDriver.connectionOf(handle("[]:7077", null)))
        .isInstanceOf(BadRequestException.class)
        .hasMessageContaining("empty host");
  }
}
