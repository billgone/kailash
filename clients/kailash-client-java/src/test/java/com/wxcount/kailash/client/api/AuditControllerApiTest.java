/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: MIT
 */
package com.wxcount.kailash.client.api;

import com.wxcount.common.rest.ApiClient;
import com.wxcount.common.rest.HttpExchange;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@DisplayName("AuditControllerApi purge/export stream")
class AuditControllerApiTest {

  private static final Instant BEFORE = Instant.parse("2026-09-01T00:00:00Z");
  private static final Instant FROM = Instant.parse("2026-09-01T00:00:00Z");
  private static final Instant TO = Instant.parse("2026-09-09T00:00:00Z");

  private static final String BEFORE_ENCODED = "2026-09-01T00%3A00%3A00Z";
  private static final String FROM_ENCODED = "2026-09-01T00%3A00%3A00Z";
  private static final String TO_ENCODED = "2026-09-09T00%3A00%3A00Z";

  @Test
  @DisplayName("purge: DELETE /api/audit/events?before=... + deleted count passthrough")
  void purge_deletes_and_returns_count() {
    ApiClient apiClient = mock(ApiClient.class);
    HttpExchange exchange = mock(HttpExchange.class);
    when(apiClient.exchange()).thenReturn(exchange);
    when(exchange.delete(eq("/api/audit/events?before=" + BEFORE_ENCODED), eq(Long.class)))
        .thenReturn(42L);

    long deleted = new AuditControllerApi(apiClient).auditPurge(BEFORE);

    assertThat(deleted).isEqualTo(42L);
  }

  @Test
  @DisplayName("purge: null response (204-style) defends to 0")
  void purge_nullResponse_returnsZero() {
    ApiClient apiClient = mock(ApiClient.class);
    HttpExchange exchange = mock(HttpExchange.class);
    when(apiClient.exchange()).thenReturn(exchange);
    when(exchange.delete(eq("/api/audit/events?before=" + BEFORE_ENCODED), eq(Long.class)))
        .thenReturn(null);

    assertThat(new AuditControllerApi(apiClient).auditPurge(BEFORE)).isZero();
  }

  @Test
  @DisplayName(
      "auditEventsExport: GET via getStream + NDJSON line-by-line streaming consumption"
          + " (wrapper stream-reading pattern)")
  void auditEventsExport_streams_ndjson_lines() throws IOException {
    ApiClient apiClient = mock(ApiClient.class);
    HttpExchange exchange = mock(HttpExchange.class);
    when(apiClient.exchange()).thenReturn(exchange);
    String ndjson = "{\"eventId\":\"e1\"}\n{\"eventId\":\"e2\"}\n{\"eventId\":\"e3\"}\n";
    InputStream stream = new java.io.ByteArrayInputStream(ndjson.getBytes(StandardCharsets.UTF_8));
    when(exchange.getStream(
            eq(
                "/api/audit/events/export?slotId=kg-abc12345&category=postgresql"
                    + "&eventType=ACQUIRE&from="
                    + FROM_ENCODED
                    + "&to="
                    + TO_ENCODED)))
        .thenReturn(stream);

    tools.jackson.databind.ObjectMapper mapper = new tools.jackson.databind.ObjectMapper();
    List<String> eventIds = new ArrayList<>();
    try (InputStream in =
            new AuditControllerApi(apiClient)
                .auditEventsExport(
                    "kg-abc12345",
                    null,
                    null,
                    "postgresql",
                    null,
                    "ACQUIRE",
                    null,
                    null,
                    FROM,
                    TO);
        BufferedReader reader =
            new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8))) {
      String line;
      while ((line = reader.readLine()) != null) {
        eventIds.add(mapper.readTree(line).get("eventId").asString());
      }
    }

    assertThat(eventIds).containsExactly("e1", "e2", "e3");
  }

  @Test
  @DisplayName(
      "auditEventsExport: all filter params null → query section omitted entirely"
          + " (path-only URL, no ?)")
  void auditEventsExport_verifies_query() throws IOException {
    ApiClient apiClient = mock(ApiClient.class);
    HttpExchange exchange = mock(HttpExchange.class);
    when(apiClient.exchange()).thenReturn(exchange);
    String pathOnlyUrl = "/api/audit/events/export";
    when(exchange.getStream(eq(pathOnlyUrl))).thenReturn(java.io.InputStream.nullInputStream());

    try (InputStream in =
        new AuditControllerApi(apiClient)
            .auditEventsExport(null, null, null, null, null, null, null, null, null, null)) {
      assertThat(in.readAllBytes()).isEmpty();
    }

    verify(exchange).getStream(eq(pathOnlyUrl));
  }
}
