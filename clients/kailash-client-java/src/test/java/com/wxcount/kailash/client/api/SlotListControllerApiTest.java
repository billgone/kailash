/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: MIT
 */
package com.wxcount.kailash.client.api;

import com.wxcount.common.rest.ApiClient;
import com.wxcount.common.rest.HttpExchange;
import com.wxcount.kailash.sdk.dto.PageMetadata;
import com.wxcount.kailash.sdk.dto.PagedModelSlotView;
import com.wxcount.kailash.sdk.dto.PagedModelSnapshot;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@DisplayName("SlotListControllerApi")
class SlotListControllerApiTest {

  @Test
  @DisplayName(
      "listSlots: null filter params skipped (no =null appended) + PagedModelSlotView"
          + " passthrough")
  void listSlots_builds_query_and_returns_page() {
    ApiClient apiClient = mock(ApiClient.class);
    HttpExchange exchange = mock(HttpExchange.class);
    when(apiClient.exchange()).thenReturn(exchange);
    PagedModelSlotView stub = new PagedModelSlotView(List.of(), new PageMetadata(20, 0, 0L, 0L));
    when(exchange.get(
            eq("/api/slots?category=postgresql&status=ACTIVE&page=0&size=20"),
            eq(PagedModelSlotView.class)))
        .thenReturn(stub);

    PagedModelSlotView result =
        new SlotListControllerApi(apiClient)
            .listSlots("postgresql", "ACTIVE", null, null, null, null, 0, 20, null);

    assertThat(result.page().size()).isEqualTo(20);
  }

  @Test
  @DisplayName("listSnapshots: null filter params skipped + PagedModelSnapshot passthrough")
  void listSnapshots_builds_query_and_returns_page() {
    ApiClient apiClient = mock(ApiClient.class);
    HttpExchange exchange = mock(HttpExchange.class);
    when(apiClient.exchange()).thenReturn(exchange);
    PagedModelSnapshot stub = new PagedModelSnapshot(List.of(), new PageMetadata(10, 2, 25L, 3L));
    when(exchange.get(
            eq("/api/snapshots?slotId=kg-abc12345&page=2&size=10"), eq(PagedModelSnapshot.class)))
        .thenReturn(stub);

    PagedModelSnapshot result =
        new SlotListControllerApi(apiClient).listSnapshots("kg-abc12345", null, 2, 10, null);

    assertThat(result.page().totalElements()).isEqualTo(25L);
    assertThat(result.page().totalPages()).isEqualTo(3L);
  }

  @Test
  @DisplayName(
      "listSlots: after a leading null param is skipped, later non-null params join"
          + " correctly with ? (connector decision)")
  void listSlots_verifies_path() {
    ApiClient apiClient = mock(ApiClient.class);
    HttpExchange exchange = mock(HttpExchange.class);
    when(apiClient.exchange()).thenReturn(exchange);

    new SlotListControllerApi(apiClient)
        .listSlots(null, "ACTIVE", null, null, null, null, 0, 20, null);

    verify(exchange)
        .get(eq("/api/slots?status=ACTIVE&page=0&size=20"), eq(PagedModelSlotView.class));
  }

  @Test
  @DisplayName(
      "listSnapshots: query values URL-encoded — & space + # and non-ASCII become"
          + " %26/%20/%2B/%23/UTF-8 percent forms")
  void listSnapshots_encodes_query_values() {
    ApiClient apiClient = mock(ApiClient.class);
    HttpExchange exchange = mock(HttpExchange.class);
    when(apiClient.exchange()).thenReturn(exchange);
    PagedModelSnapshot stub = new PagedModelSnapshot(List.of(), new PageMetadata(10, 0, 0L, 0L));
    String expectedUrl =
        "/api/snapshots?slotId=kg-abc%26x&q=a%20b%2Bc%23d%C3%A9&page=0&size=10&sort=a%2Bb";
    when(exchange.get(eq(expectedUrl), eq(PagedModelSnapshot.class))).thenReturn(stub);

    PagedModelSnapshot result =
        new SlotListControllerApi(apiClient).listSnapshots("kg-abc&x", "a b+c#dé", 0, 10, "a+b");

    verify(exchange).get(eq(expectedUrl), eq(PagedModelSnapshot.class));
    assertThat(result.page().totalElements()).isZero();
  }
}
