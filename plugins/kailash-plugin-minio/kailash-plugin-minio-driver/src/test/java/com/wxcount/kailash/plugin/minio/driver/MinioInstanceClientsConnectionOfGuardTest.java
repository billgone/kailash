/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.minio.driver;

import com.wxcount.common.exception.BadRequestException;
import com.wxcount.kailash.plugin.minio.MinioConnection;
import com.wxcount.kailash.sdk.dto.InstanceHandle;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class MinioInstanceClientsConnectionOfGuardTest {

  private static InstanceHandle handle(String endpoint) {
    return new InstanceHandle("it-minio", "minio", null, endpoint, null, null, null);
  }

  @Test
  @DisplayName("happy path: http URL → MinioConnection(scheme, host, port)")
  void happyPath() {
    MinioConnection connection = MinioInstanceClients.connectionOf(handle("http://10.0.0.9:19000"));

    assertThat(connection.scheme()).isEqualTo("http");
    assertThat(connection.host()).isEqualTo("10.0.0.9");
    assertThat(connection.port()).isEqualTo(19000);
  }

  @Test
  @DisplayName("not a URL → 400")
  void malformedUrl_rejected() {
    assertThatThrownBy(() -> MinioInstanceClients.connectionOf(handle("::::not-a-uri")))
        .isInstanceOf(BadRequestException.class)
        .hasMessageContaining("invalid minio instance endpoint");
  }

  @Test
  @DisplayName("scheme not http/https → 400")
  void nonHttpScheme_rejected() {
    assertThatThrownBy(() -> MinioInstanceClients.connectionOf(handle("ftp://10.0.0.9:19000")))
        .isInstanceOf(BadRequestException.class)
        .hasMessageContaining("scheme must be http or https");
  }

  @Test
  @DisplayName("missing host → 400")
  void missingHost_rejected() {
    assertThatThrownBy(() -> MinioInstanceClients.connectionOf(handle("http:///19000")))
        .isInstanceOf(BadRequestException.class)
        .hasMessageContaining("missing host");
  }

  @Test
  @DisplayName("missing port → 400")
  void missingPort_rejected() {
    assertThatThrownBy(() -> MinioInstanceClients.connectionOf(handle("http://10.0.0.9")))
        .isInstanceOf(BadRequestException.class)
        .hasMessageContaining("missing port");
  }
}
