/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.cdprelay.remote;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.http.client.ClientHttpResponse;

import static org.assertj.core.api.Assertions.assertThat;

class ControlPlaneResponsesTest {

  private static ClientHttpResponse body(String content) throws IOException {
    ClientHttpResponse response = Mockito.mock(ClientHttpResponse.class);
    Mockito.when(response.getBody())
        .thenReturn(
            new ByteArrayInputStream(
                content == null ? new byte[0] : content.getBytes(StandardCharsets.UTF_8)));
    return response;
  }

  @Test
  void extractsMessageFieldFromErrorDto() throws IOException {
    assertThat(
            ControlPlaneResponses.message(
                body("{\"code\":\"SLOT-1001\",\"message\":\"slot expired\"}"), 404))
        .isEqualTo("slot expired");
  }

  @Test
  void nonStringMessageYieldsNull() throws IOException {
    assertThat(ControlPlaneResponses.message(body("{\"message\":42}"), 400)).isNull();
  }

  @Test
  void missingMessageKeyYieldsNull() throws IOException {
    assertThat(ControlPlaneResponses.message(body("{\"code\":\"X\"}"), 400)).isNull();
  }

  @Test
  void nonJsonBodyYieldsNull() throws IOException {
    assertThat(ControlPlaneResponses.message(body("<html>proxy error</html>"), 502)).isNull();
  }

  @Test
  void emptyBodyYieldsNull() throws IOException {
    assertThat(ControlPlaneResponses.message(body(null), 500)).isNull();
  }
}
