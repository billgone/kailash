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
    when(runner.channelHealth()).thenReturn(new ChannelHealth(false, false, 0));

    Health health = indicator.health();

    assertThat(health.getStatus()).as("从未建立连接（启动失败/控制面不可达）必须 DOWN——不再假 UP").isEqualTo(Status.DOWN);
    assertThat(health.getDetails()).containsKey("reason");
  }

  @Test
  void downWhenConnectedButRegisterNotSent() {
    when(runner.channelHealth()).thenReturn(new ChannelHealth(true, false, 1));

    Health health = indicator.health();

    assertThat(health.getStatus()).as("连接建立但 register 未发出（瞬态中间态）DOWN").isEqualTo(Status.DOWN);
  }

  @Test
  void upWhenConnectedAndRegistered() {
    when(runner.channelHealth()).thenReturn(new ChannelHealth(true, true, 3));

    Health health = indicator.health();

    assertThat(health.getStatus()).isEqualTo(Status.UP);
    assertThat(health.getDetails())
        .as("UP detail 带连接重建计数（持续增长 = 注册被反复拒的运维信号）")
        .containsEntry("connectionsEstablished", 3);
  }
}
