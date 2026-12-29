/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.agent;

import com.wxcount.kailash.agent.execute.AgentConnectionRunner;
import com.wxcount.kailash.agent.execute.AgentConnectionRunner.ChannelHealth;
import org.springframework.boot.health.contributor.Health;
import org.springframework.boot.health.contributor.HealthIndicator;
import org.springframework.stereotype.Component;

@Component
public class AgentChannelHealthIndicator implements HealthIndicator {

  private final AgentConnectionRunner runner;

  public AgentChannelHealthIndicator(AgentConnectionRunner runner) {
    this.runner = runner;
  }

  @Override
  public Health health() {
    ChannelHealth state = runner.channelHealth();
    Health.Builder builder = state.connected() && state.registered() ? Health.up() : Health.down();
    builder.withDetail("connected", state.connected());
    builder.withDetail("registered", state.registered());
    builder.withDetail("connectionsEstablished", state.connectionsEstablished());
    builder.withDetail("agentVersion", state.agentVersion());
    if (state.stopped()) {
      builder.withDetail("stopped", true);
    }
    if (state.rejectHttpStatus() != 0) {
      builder.withDetail("httpStatus", state.rejectHttpStatus());
    }
    if (state.rejectMessageKey() != null) {
      builder.withDetail("messageKey", state.rejectMessageKey());
    }
    if (state.engineVersion() != null) {
      builder.withDetail("engineVersion", state.engineVersion());
    }
    return builder.build();
  }
}
