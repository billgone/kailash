/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.agent;

import com.wxcount.kailash.agent.execute.AgentConnectionRunner;
import com.wxcount.kailash.agent.execute.AgentConnectionRunner.ChannelHealth;
import org.junit.jupiter.api.Test;
import org.springframework.boot.health.contributor.Health;
import org.springframework.boot.health.contributor.Status;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class AgentChannelHealthIndicatorTest {

  private final AgentConnectionRunner runner = mock(AgentConnectionRunner.class);
  private final AgentChannelHealthIndicator indicator = new AgentChannelHealthIndicator(runner);

  @Test
  void downWhenNeverConnected() {
    when(runner.channelHealth())
        .thenReturn(new ChannelHealth(false, false, false, 0, 0, null, "0.11.5", null));

    Health health = indicator.health();

    assertThat(health.getStatus()).isEqualTo(Status.DOWN);
    assertThat(health.getDetails())
        .containsOnlyKeys("connected", "registered", "connectionsEstablished", "agentVersion")
        .containsEntry("connected", false)
        .containsEntry("registered", false)
        .containsEntry("connectionsEstablished", 0)
        .containsEntry("agentVersion", "0.11.5");
  }

  @Test
  void downWhenConnectedButRegisterNotAccepted() {
    when(runner.channelHealth())
        .thenReturn(new ChannelHealth(true, false, false, 1, 0, null, "0.11.5", null));

    Health health = indicator.health();

    assertThat(health.getStatus()).isEqualTo(Status.DOWN);
    assertThat(health.getDetails())
        .containsEntry("connected", true)
        .containsEntry("registered", false);
  }

  @Test
  void downWhenRegisterStopped() {
    when(runner.channelHealth())
        .thenReturn(
            new ChannelHealth(
                true, false, true, 1, 409, "kailash.slot.instance_agent_mismatch", "0.11.5", null));

    Health health = indicator.health();

    assertThat(health.getStatus()).isEqualTo(Status.DOWN);
    assertThat(health.getDetails())
        .containsOnlyKeys(
            "connected",
            "registered",
            "connectionsEstablished",
            "agentVersion",
            "stopped",
            "httpStatus",
            "messageKey")
        .containsEntry("stopped", true)
        .containsEntry("httpStatus", 409)
        .containsEntry("messageKey", "kailash.slot.instance_agent_mismatch");
  }

  @Test
  void upWhenConnectedAndRegistered() {
    when(runner.channelHealth())
        .thenReturn(new ChannelHealth(true, true, false, 3, 0, null, "0.11.5", "0.11.7"));

    Health health = indicator.health();

    assertThat(health.getStatus()).isEqualTo(Status.UP);
    assertThat(health.getDetails())
        .containsEntry("connectionsEstablished", 3)
        .containsEntry("agentVersion", "0.11.5")
        .containsEntry("engineVersion", "0.11.7");
  }
}
