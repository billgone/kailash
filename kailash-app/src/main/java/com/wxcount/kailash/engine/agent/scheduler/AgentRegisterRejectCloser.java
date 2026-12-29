/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.agent.scheduler;

import com.wxcount.kailash.engine.agent.websocket.AgentConnectionRegistry;
import java.time.Duration;
import java.time.Instant;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.SchedulingConfigurer;
import org.springframework.scheduling.config.ScheduledTaskRegistrar;
import org.springframework.stereotype.Component;

@Slf4j
@Component
public class AgentRegisterRejectCloser implements SchedulingConfigurer {

  private final AgentConnectionRegistry connectionRegistry;

  public AgentRegisterRejectCloser(AgentConnectionRegistry connectionRegistry) {
    this.connectionRegistry = connectionRegistry;
  }

  @Override
  public void configureTasks(ScheduledTaskRegistrar taskRegistrar) {
    taskRegistrar.addFixedDelayTask(this::closeOnce, Duration.ofSeconds(1));
  }

  void closeOnce() {
    try {
      connectionRegistry.closeRejectedConnections(Instant.now());
    } catch (Exception e) {
      log.error("[agent-register-reject] delayed close sweep failed unexpectedly", e);
    }
  }
}
