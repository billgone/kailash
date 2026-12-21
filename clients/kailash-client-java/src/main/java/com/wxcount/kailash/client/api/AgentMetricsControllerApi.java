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
public class AgentMetricsControllerApi implements com.wxcount.kailash.sdk.api.AgentMetricsApi {

  private final ApiClient apiClient;

  public AgentMetricsControllerApi(KailashClient client) {
    this(client.apiClient());
  }

  public AgentMetricsControllerApi(ApiClient apiClient) {
    this.apiClient = apiClient;
  }

  @SuppressWarnings({"PMD.NPathComplexity", "PMD.ConsecutiveAppendsShouldReuse"})
  @Override
  public com.wxcount.kailash.sdk.dto.AgentMetricsRefreshResponse refresh(String agentId) {
    String path = "/api/agent-metrics/refresh";

    StringBuilder queryBuilder = new StringBuilder(256);
    if (agentId != null) {
      queryBuilder
          .append(queryBuilder.length() == 0 ? "?agentId=" : "&agentId=")
          .append(
              URLEncoder.encode(String.valueOf(agentId), StandardCharsets.UTF_8)
                  .replace("+", "%20"));
    }
    if (queryBuilder.length() > 0) {
      path = path + queryBuilder;
    }
    return apiClient
        .exchange()
        .post(path, null, com.wxcount.kailash.sdk.dto.AgentMetricsRefreshResponse.class);
  }
}
