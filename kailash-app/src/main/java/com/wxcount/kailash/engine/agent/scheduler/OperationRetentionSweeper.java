/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.agent.scheduler;

import com.wxcount.kailash.engine.agent.AgentOperationProperties;
import com.wxcount.kailash.engine.agent.facade.AgentOperationFacade;
import java.time.Duration;
import java.time.Instant;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.SchedulingConfigurer;
import org.springframework.scheduling.config.ScheduledTaskRegistrar;
import org.springframework.stereotype.Component;

@Slf4j
@Component
public class OperationRetentionSweeper implements SchedulingConfigurer {

  private final AgentOperationFacade agentOperationFacade;
  private final AgentOperationProperties properties;

  public OperationRetentionSweeper(
      AgentOperationFacade agentOperationFacade, AgentOperationProperties properties) {
    this.agentOperationFacade = agentOperationFacade;
    this.properties = properties;
  }

  @Override
  public void configureTasks(ScheduledTaskRegistrar taskRegistrar) {

    taskRegistrar.addFixedDelayTask(
        this::alertStuckOnce, properties.getOperationRetentionScanInterval());

    if (properties.getOperationRetention().compareTo(Duration.ZERO) <= 0) {
      log.info(
          "[agent-operation-retention] retention={} (permanent), cleanup task not registered,"
              + " stuck alert task registered",
          properties.getOperationRetention());
      return;
    }
    taskRegistrar.addFixedDelayTask(
        this::sweepOnce, properties.getOperationRetentionScanInterval());
    log.info(
        "[agent-operation-retention] registered cleanup task, retention={}, scan-interval={}",
        properties.getOperationRetention(),
        properties.getOperationRetentionScanInterval());
  }

  void sweepOnce() {
    try {
      int deleted = agentOperationFacade.sweepRetention(Instant.now());
      if (deleted > 0) {
        log.info(
            "[agent-operation-retention] deleted {} expired terminal operations (retention={})",
            deleted,
            properties.getOperationRetention());
      }
    } catch (Exception e) {
      log.error("[agent-operation-retention] sweep round failed unexpectedly", e);
    }
  }

  void alertStuckOnce() {
    try {
      int alerted = agentOperationFacade.sweepStuckAlerts(Instant.now());
      if (alerted > 0) {
        log.info(
            "[agent-operation-retention] alerted {} stuck unresolved operations (threshold=1h,"
                + " no auto-finalize)",
            alerted);
      }
    } catch (Exception e) {
      log.error("[agent-operation-retention] stuck-alert round failed unexpectedly", e);
    }
  }
}
