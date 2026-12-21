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
public class ProbeControllerApi implements com.wxcount.kailash.sdk.api.ProbeApi {

  private final ApiClient apiClient;

  public ProbeControllerApi(KailashClient client) {
    this(client.apiClient());
  }

  public ProbeControllerApi(ApiClient apiClient) {
    this.apiClient = apiClient;
  }

  @Override
  public com.wxcount.kailash.sdk.dto.ProbeResult.HealthProbe health(String slotId) {
    String path =
        "/api/slots/{slotId}/health".replace("{" + "slotId" + "}", String.valueOf(slotId));

    return apiClient
        .exchange()
        .get(path, com.wxcount.kailash.sdk.dto.ProbeResult.HealthProbe.class);
  }

  @SuppressWarnings({"PMD.NPathComplexity", "PMD.ConsecutiveAppendsShouldReuse"})
  @Override
  public com.wxcount.kailash.sdk.dto.ProbeResult.LogsProbe logs(
      String slotId, int page, int size, String query) {
    String path = "/api/slots/{slotId}/logs".replace("{" + "slotId" + "}", String.valueOf(slotId));

    StringBuilder queryBuilder = new StringBuilder(256);
    queryBuilder
        .append(queryBuilder.length() == 0 ? "?page=" : "&page=")
        .append(
            URLEncoder.encode(String.valueOf(page), StandardCharsets.UTF_8).replace("+", "%20"));
    queryBuilder
        .append(queryBuilder.length() == 0 ? "?size=" : "&size=")
        .append(
            URLEncoder.encode(String.valueOf(size), StandardCharsets.UTF_8).replace("+", "%20"));
    if (query != null) {
      queryBuilder
          .append(queryBuilder.length() == 0 ? "?query=" : "&query=")
          .append(
              URLEncoder.encode(String.valueOf(query), StandardCharsets.UTF_8).replace("+", "%20"));
    }
    if (queryBuilder.length() > 0) {
      path = path + queryBuilder;
    }
    return apiClient.exchange().get(path, com.wxcount.kailash.sdk.dto.ProbeResult.LogsProbe.class);
  }

  @Override
  public com.wxcount.kailash.sdk.dto.ProbeResult.StatsProbe stats(String slotId) {
    String path = "/api/slots/{slotId}/stats".replace("{" + "slotId" + "}", String.valueOf(slotId));

    return apiClient.exchange().get(path, com.wxcount.kailash.sdk.dto.ProbeResult.StatsProbe.class);
  }
}
