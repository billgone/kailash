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
    if (!state.connected()) {
      return Health.down()
          .withDetail("connected", false)
          .withDetail(
              "reason",
              "waiting for WS connection to the control plane (control plane unreachable or"
                  + " credentials rejected; the client keeps retrying in the background)")
          .build();
    }
    if (!state.registered()) {
      return Health.down()
          .withDetail("connected", true)
          .withDetail(
              "reason",
              "WS connected but the register declaration has not been sent yet (transient)")
          .build();
    }
    return Health.up()
        .withDetail("connected", true)
        .withDetail("connectionsEstablished", state.connectionsEstablished())
        .withDetail(
            "note",
            "register is a fire-and-forget notify; a rejected register closes the connection and"
                + " shows up as a growing connectionsEstablished count")
        .build();
  }
}
