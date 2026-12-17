/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: MIT
 */
package com.wxcount.kailash.client.api;

import com.wxcount.common.rest.ApiClient;
import com.wxcount.common.rest.HttpExchange;
import com.wxcount.kailash.sdk.dto.ProbeResult.LogsProbe;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@DisplayName("ProbeControllerApi")
class ProbeControllerApiTest {

  @Test
  @DisplayName(
      "logs: query=null skipped — primitive page/size always appended, first param joined"
          + " with ?")
  void logs_nullQuery_skipsQueryOnly() {
    ApiClient apiClient = mock(ApiClient.class);
    HttpExchange exchange = mock(HttpExchange.class);
    when(apiClient.exchange()).thenReturn(exchange);
    LogsProbe stub = new LogsProbe("s-abc", 0, 20, 0L, List.<Map<String, Object>>of());
    when(exchange.get(eq("/api/slots/s-abc/logs?page=0&size=20"), eq(LogsProbe.class)))
        .thenReturn(stub);

    LogsProbe result = new ProbeControllerApi(apiClient).logs("s-abc", 0, 20, null);

    assertThat(result).isSameAs(stub);
  }

  @Test
  @DisplayName("logs: non-null query encoded unchanged (space → %20)")
  void logs_encodesQuery() {
    ApiClient apiClient = mock(ApiClient.class);
    HttpExchange exchange = mock(HttpExchange.class);
    when(apiClient.exchange()).thenReturn(exchange);
    LogsProbe stub = new LogsProbe("s-abc", 1, 50, 0L, List.<Map<String, Object>>of());
    when(exchange.get(
            eq("/api/slots/s-abc/logs?page=1&size=50&query=err%20or"), eq(LogsProbe.class)))
        .thenReturn(stub);

    new ProbeControllerApi(apiClient).logs("s-abc", 1, 50, "err or");

    verify(exchange)
        .get(eq("/api/slots/s-abc/logs?page=1&size=50&query=err%20or"), eq(LogsProbe.class));
  }
}
