/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.agent.scheduler;

import com.wxcount.kailash.engine.agent.AgentMetricsProperties;
import com.wxcount.kailash.engine.agent.facade.AgentMetricsFacade;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.SchedulingConfigurer;
import org.springframework.scheduling.config.ScheduledTaskRegistrar;
import org.springframework.stereotype.Component;

@Slf4j
@Component
public class AgentMetricsPullScheduler implements SchedulingConfigurer {

  private final AgentMetricsFacade agentMetricsFacade;
  private final AgentMetricsProperties properties;

  public AgentMetricsPullScheduler(
      AgentMetricsFacade agentMetricsFacade, AgentMetricsProperties properties) {
    this.agentMetricsFacade = agentMetricsFacade;
    this.properties = properties;
  }

  @Override
  public void configureTasks(ScheduledTaskRegistrar taskRegistrar) {
    taskRegistrar.addFixedDelayTask(this::pullAllConnectedSafely, properties.getPullInterval());
  }

  private void pullAllConnectedSafely() {
    try {
      agentMetricsFacade.pullAllConnected();
    } catch (RuntimeException exception) {
      log.error("[agent-metrics] scheduled pull round failed unexpectedly", exception);
    }
  }
}
