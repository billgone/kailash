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
public class UsageControllerApi implements com.wxcount.kailash.sdk.api.UsageApi {

  private final ApiClient apiClient;

  public UsageControllerApi(KailashClient client) {
    this(client.apiClient());
  }

  public UsageControllerApi(ApiClient apiClient) {
    this.apiClient = apiClient;
  }

  @SuppressWarnings({"PMD.NPathComplexity", "PMD.ConsecutiveAppendsShouldReuse"})
  @Override
  public com.wxcount.kailash.sdk.dto.UsageSummaryPage usageSummary(
      java.time.Instant from, java.time.Instant to, int page, int size, String owner) {
    String path = "/api/usage/summary";

    StringBuilder queryBuilder = new StringBuilder(256);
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
    if (owner != null) {
      queryBuilder
          .append(queryBuilder.length() == 0 ? "?owner=" : "&owner=")
          .append(
              URLEncoder.encode(String.valueOf(owner), StandardCharsets.UTF_8).replace("+", "%20"));
    }
    if (queryBuilder.length() > 0) {
      path = path + queryBuilder;
    }
    return apiClient.exchange().get(path, com.wxcount.kailash.sdk.dto.UsageSummaryPage.class);
  }
}
