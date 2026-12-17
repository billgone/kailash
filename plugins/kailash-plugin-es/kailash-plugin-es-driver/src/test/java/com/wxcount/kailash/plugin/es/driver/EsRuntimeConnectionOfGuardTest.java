/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.es.driver;

import com.wxcount.common.exception.BadRequestException;
import com.wxcount.common.exception.InternalErrorException;
import com.wxcount.kailash.plugin.es.EsConnection;
import com.wxcount.kailash.sdk.dto.InstanceHandle;
import com.wxcount.kailash.sdk.dto.SlotCredentials;
import java.util.concurrent.ExecutorService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class EsRuntimeConnectionOfGuardTest {

  private static InstanceHandle handle(String endpoint) {
    return new InstanceHandle("it-es", "elasticsearch", null, endpoint, null, null, null);
  }

  @Test
  @DisplayName("happy path: http URL → EsConnection(scheme, host, port)")
  void happyPath() {
    EsConnection connection = EsRuntime.connectionOf(handle("http://10.0.0.8:19200"));

    assertThat(connection.scheme()).isEqualTo("http");
    assertThat(connection.host()).isEqualTo("10.0.0.8");
    assertThat(connection.port()).isEqualTo(19200);
  }

  @Test
  @DisplayName("not a URL → 400")
  void malformedUrl_rejected() {
    assertThatThrownBy(() -> EsRuntime.connectionOf(handle("::::not-a-uri")))
        .isInstanceOf(BadRequestException.class)
        .hasMessageContaining("invalid elasticsearch instance endpoint");
  }

  @Test
  @DisplayName("scheme not http/https → 400")
  void nonHttpScheme_rejected() {
    assertThatThrownBy(() -> EsRuntime.connectionOf(handle("ftp://10.0.0.8:19200")))
        .isInstanceOf(BadRequestException.class)
        .hasMessageContaining("scheme must be http or https");
  }

  @Test
  @DisplayName("missing host → 400")
  void missingHost_rejected() {
    assertThatThrownBy(() -> EsRuntime.connectionOf(handle("http:///19200")))
        .isInstanceOf(BadRequestException.class)
        .hasMessageContaining("missing host");
  }

  @Test
  @DisplayName("missing port → 400")
  void missingPort_rejected() {
    assertThatThrownBy(() -> EsRuntime.connectionOf(handle("http://10.0.0.8")))
        .isInstanceOf(BadRequestException.class)
        .hasMessageContaining("missing port");
  }

  @Test
  @DisplayName("sharedEsExecutor 恒返进程共享单例（忽略句柄）")
  void sharedEsExecutor_returnsSingletonIgnoringHandle() {
    ExecutorService a = EsRuntime.sharedEsExecutor(handle("http://10.0.0.8:19200"));
    ExecutorService b = EsRuntime.sharedEsExecutor(handle("http://other:9200"));

    assertThat(a).isSameAs(b);
  }

  @Test
  @DisplayName("performRawRequest: path 解析出无处理器协议的 URL → InternalErrorException（343-344 防御行）")
  void performRawRequest_malformedUrl_throwsInternalError() {

    assertThatThrownBy(
            () ->
                EsRuntime.performRawRequest(
                    "http://10.0.0.8:19200",
                    new SlotCredentials("elastic", "pw", null),
                    "GET",
                    "nosuchproto://host",
                    null))
        .isInstanceOf(InternalErrorException.class)
        .hasMessageContaining("invalid ES endpoint or path");
  }
}
