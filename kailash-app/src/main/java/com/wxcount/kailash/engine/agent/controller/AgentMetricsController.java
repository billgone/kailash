/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.agent.controller;

import com.wxcount.kailash.engine.agent.facade.AgentMetricsFacade;
import com.wxcount.kailash.sdk.api.AgentMetricsApi;
import com.wxcount.kailash.sdk.dto.AgentMetricsRefreshResponse;
import io.swagger.v3.oas.annotations.Operation;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api")
public class AgentMetricsController implements AgentMetricsApi {

  private final AgentMetricsFacade facade;

  public AgentMetricsController(AgentMetricsFacade facade) {
    this.facade = facade;
  }

  @Operation(operationId = "refresh")
  @PostMapping("/agent-metrics/refresh")
  public AgentMetricsRefreshResponse refreshEndpoint(
      @RequestParam(name = "agentId", required = false) String agentId) {
    return refresh(agentId);
  }

  @Override
  public AgentMetricsRefreshResponse refresh(String agentId) {
    return facade.refresh(agentId);
  }
}
