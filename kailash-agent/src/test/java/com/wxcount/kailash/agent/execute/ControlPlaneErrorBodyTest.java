/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.agent.execute;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.client.ClientHttpResponse;

import static org.assertj.core.api.Assertions.assertThat;

class ControlPlaneErrorBodyTest {

  private static final int STATUS = 503;

  @Test
  void readsMessageFromUnifiedErrorDto() {
    ClientHttpResponse response = bodyOf("{\"message\":\"control plane busy\",\"other\":1}");

    assertThat(ControlPlaneErrorBody.message(response, STATUS)).isEqualTo("control plane busy");
  }

  @Test
  void nonStringOrMissingMessageReturnsNull() {
    assertThat(ControlPlaneErrorBody.message(bodyOf("{\"message\":123,\"other\":\"x\"}"), STATUS))
        .isNull();
    assertThat(ControlPlaneErrorBody.message(bodyOf("{\"other\":\"x\"}"), STATUS)).isNull();
    assertThat(ControlPlaneErrorBody.message(bodyOf("{\"message\":null}"), STATUS)).isNull();
  }

  @Test
  void malformedBodyReturnsNullInsteadOfThrowing() {

    assertThat(ControlPlaneErrorBody.message(bodyOf("<html>proxy error</html>"), STATUS)).isNull();
    assertThat(ControlPlaneErrorBody.message(bodyOf("{\"message\":\"trunc"), STATUS)).isNull();
    assertThat(ControlPlaneErrorBody.message(bodyOf(""), STATUS)).isNull();
  }

  private static ClientHttpResponse bodyOf(String content) {
    return new ClientHttpResponse() {
      @Override
      public HttpStatusCode getStatusCode() {
        return HttpStatusCode.valueOf(STATUS);
      }

      @Override
      public String getStatusText() {
        return "Service Unavailable";
      }

      @Override
      public HttpHeaders getHeaders() {
        return new HttpHeaders();
      }

      @Override
      public InputStream getBody() {
        return new ByteArrayInputStream(content.getBytes(StandardCharsets.UTF_8));
      }

      @Override
      public void close() {

      }
    };
  }
}
