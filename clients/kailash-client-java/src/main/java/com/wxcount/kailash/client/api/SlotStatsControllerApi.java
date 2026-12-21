/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: MIT
 */
package com.wxcount.kailash.client.api;

import com.wxcount.common.rest.ApiClient;
import com.wxcount.kailash.client.KailashClient;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.List;

@SuppressWarnings("PMD.ExcessiveParameterList")
public class SlotStatsControllerApi implements com.wxcount.kailash.sdk.api.SlotStatsApi {

  private final ApiClient apiClient;

  public SlotStatsControllerApi(KailashClient client) {
    this(client.apiClient());
  }

  public SlotStatsControllerApi(ApiClient apiClient) {
    this.apiClient = apiClient;
  }

  @SuppressWarnings({"PMD.NPathComplexity", "PMD.ConsecutiveAppendsShouldReuse"})
  @Override
  public com.wxcount.kailash.sdk.dto.SlotStatsHourlyPage listHourly(
      List<String> category,
      java.time.Instant from,
      java.time.Instant to,
      int page,
      int size,
      String sort,
      String owner) {
    String path = "/api/slot-stats/hourly";

    StringBuilder queryBuilder = new StringBuilder(256);
    if (category != null) {

      for (String item : category) {
        queryBuilder
            .append(queryBuilder.length() == 0 ? "?category=" : "&category=")
            .append(
                URLEncoder.encode(String.valueOf(item), StandardCharsets.UTF_8)
                    .replace("+", "%20"));
      }
    }
    if (from != null) {
      queryBuilder
          .append(queryBuilder.length() == 0 ? "?from=" : "&from=")
          .append(
              URLEncoder.encode(String.valueOf(from), StandardCharsets.UTF_8).replace("+", "%20"));
    }
    if (to != null) {
      queryBuilder
          .append(queryBuilder.length() == 0 ? "?to=" : "&to=")
          .append(
              URLEncoder.encode(String.valueOf(to), StandardCharsets.UTF_8).replace("+", "%20"));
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
    if (owner != null) {
      queryBuilder
          .append(queryBuilder.length() == 0 ? "?owner=" : "&owner=")
          .append(
              URLEncoder.encode(String.valueOf(owner), StandardCharsets.UTF_8).replace("+", "%20"));
    }
    if (queryBuilder.length() > 0) {
      path = path + queryBuilder;
    }
    return apiClient.exchange().get(path, com.wxcount.kailash.sdk.dto.SlotStatsHourlyPage.class);
  }

  @SuppressWarnings({"PMD.NPathComplexity", "PMD.ConsecutiveAppendsShouldReuse"})
  @Override
  public com.wxcount.kailash.sdk.dto.SlotStatsSamplePage listSamples(
      String slotId,
      List<String> category,
      java.time.Instant from,
      java.time.Instant to,
      int page,
      int size,
      String sort,
      String owner) {
    String path = "/api/slot-stats/samples";

    StringBuilder queryBuilder = new StringBuilder(256);
    if (slotId != null) {
      queryBuilder
          .append(queryBuilder.length() == 0 ? "?slotId=" : "&slotId=")
          .append(
              URLEncoder.encode(String.valueOf(slotId), StandardCharsets.UTF_8)
                  .replace("+", "%20"));
    }
    if (category != null) {

      for (String item : category) {
        queryBuilder
            .append(queryBuilder.length() == 0 ? "?category=" : "&category=")
            .append(
                URLEncoder.encode(String.valueOf(item), StandardCharsets.UTF_8)
                    .replace("+", "%20"));
      }
    }
    if (from != null) {
      queryBuilder
          .append(queryBuilder.length() == 0 ? "?from=" : "&from=")
          .append(
              URLEncoder.encode(String.valueOf(from), StandardCharsets.UTF_8).replace("+", "%20"));
    }
    if (to != null) {
      queryBuilder
          .append(queryBuilder.length() == 0 ? "?to=" : "&to=")
          .append(
              URLEncoder.encode(String.valueOf(to), StandardCharsets.UTF_8).replace("+", "%20"));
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
    if (owner != null) {
      queryBuilder
          .append(queryBuilder.length() == 0 ? "?owner=" : "&owner=")
          .append(
              URLEncoder.encode(String.valueOf(owner), StandardCharsets.UTF_8).replace("+", "%20"));
    }
    if (queryBuilder.length() > 0) {
      path = path + queryBuilder;
    }
    return apiClient.exchange().get(path, com.wxcount.kailash.sdk.dto.SlotStatsSamplePage.class);
  }
}
