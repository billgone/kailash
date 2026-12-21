/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: MIT
 */
package com.wxcount.kailash.client.api;

import com.wxcount.common.rest.ApiClient;
import com.wxcount.kailash.client.KailashClient;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;

@SuppressWarnings("PMD.ExcessiveParameterList")
public class SlotListControllerApi {

  private final ApiClient apiClient;

  public SlotListControllerApi(KailashClient client) {
    this(client.apiClient());
  }

  public SlotListControllerApi(ApiClient apiClient) {
    this.apiClient = apiClient;
  }

  @SuppressWarnings({"PMD.NPathComplexity", "PMD.ConsecutiveAppendsShouldReuse"})
  public com.wxcount.kailash.sdk.dto.PagedModelSlotView listSlots(
      String category,
      String status,
      String ownerUsername,
      String callerApp,
      String callerRun,
      String q,
      int page,
      int size,
      String sort) {
    String path = "/api/slots";

    StringBuilder queryBuilder = new StringBuilder(256);
    if (category != null) {
      queryBuilder
          .append(queryBuilder.length() == 0 ? "?category=" : "&category=")
          .append(
              URLEncoder.encode(String.valueOf(category), StandardCharsets.UTF_8)
                  .replace("+", "%20"));
    }
    if (status != null) {
      queryBuilder
          .append(queryBuilder.length() == 0 ? "?status=" : "&status=")
          .append(
              URLEncoder.encode(String.valueOf(status), StandardCharsets.UTF_8)
                  .replace("+", "%20"));
    }
    if (ownerUsername != null) {
      queryBuilder
          .append(queryBuilder.length() == 0 ? "?ownerUsername=" : "&ownerUsername=")
          .append(
              URLEncoder.encode(String.valueOf(ownerUsername), StandardCharsets.UTF_8)
                  .replace("+", "%20"));
    }
    if (callerApp != null) {
      queryBuilder
          .append(queryBuilder.length() == 0 ? "?callerApp=" : "&callerApp=")
          .append(
              URLEncoder.encode(String.valueOf(callerApp), StandardCharsets.UTF_8)
                  .replace("+", "%20"));
    }
    if (callerRun != null) {
      queryBuilder
          .append(queryBuilder.length() == 0 ? "?callerRun=" : "&callerRun=")
          .append(
              URLEncoder.encode(String.valueOf(callerRun), StandardCharsets.UTF_8)
                  .replace("+", "%20"));
    }
    if (q != null) {
      queryBuilder
          .append(queryBuilder.length() == 0 ? "?q=" : "&q=")
          .append(URLEncoder.encode(String.valueOf(q), StandardCharsets.UTF_8).replace("+", "%20"));
    }
    queryBuilder
        .append(queryBuilder.length() == 0 ? "?page=" : "&page=")
        .append(
            URLEncoder.encode(String.valueOf(page), StandardCharsets.UTF_8).replace("+", "%20"));
    queryBuilder
        .append(queryBuilder.length() == 0 ? "?size=" : "&size=")
        .append(
            URLEncoder.encode(String.valueOf(size), StandardCharsets.UTF_8).replace("+", "%20"));
    if (sort != null) {
      queryBuilder
          .append(queryBuilder.length() == 0 ? "?sort=" : "&sort=")
          .append(
              URLEncoder.encode(String.valueOf(sort), StandardCharsets.UTF_8).replace("+", "%20"));
    }
    if (queryBuilder.length() > 0) {
      path = path + queryBuilder;
    }
    return apiClient.exchange().get(path, com.wxcount.kailash.sdk.dto.PagedModelSlotView.class);
  }

  @SuppressWarnings({"PMD.NPathComplexity", "PMD.ConsecutiveAppendsShouldReuse"})
  public com.wxcount.kailash.sdk.dto.PagedModelSnapshot listSnapshots(
      String slotId, String q, int page, int size, String sort) {
    String path = "/api/snapshots";

    StringBuilder queryBuilder = new StringBuilder(256);
    if (slotId != null) {
      queryBuilder
          .append(queryBuilder.length() == 0 ? "?slotId=" : "&slotId=")
          .append(
              URLEncoder.encode(String.valueOf(slotId), StandardCharsets.UTF_8)
                  .replace("+", "%20"));
    }
    if (q != null) {
      queryBuilder
          .append(queryBuilder.length() == 0 ? "?q=" : "&q=")
          .append(URLEncoder.encode(String.valueOf(q), StandardCharsets.UTF_8).replace("+", "%20"));
    }
    queryBuilder
        .append(queryBuilder.length() == 0 ? "?page=" : "&page=")
        .append(
            URLEncoder.encode(String.valueOf(page), StandardCharsets.UTF_8).replace("+", "%20"));
    queryBuilder
        .append(queryBuilder.length() == 0 ? "?size=" : "&size=")
        .append(
            URLEncoder.encode(String.valueOf(size), StandardCharsets.UTF_8).replace("+", "%20"));
    if (sort != null) {
      queryBuilder
          .append(queryBuilder.length() == 0 ? "?sort=" : "&sort=")
          .append(
              URLEncoder.encode(String.valueOf(sort), StandardCharsets.UTF_8).replace("+", "%20"));
    }
    if (queryBuilder.length() > 0) {
      path = path + queryBuilder;
    }
    return apiClient.exchange().get(path, com.wxcount.kailash.sdk.dto.PagedModelSnapshot.class);
  }
}
