/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.agent.scheduler;

import com.wxcount.kailash.engine.agent.websocket.AgentConnectionRegistry;
import java.time.Duration;
import java.time.Instant;
import org.junit.jupiter.api.Test;
import org.springframework.scheduling.config.ScheduledTaskRegistrar;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

class AgentRegisterRejectCloserTest {

  private final AgentConnectionRegistry connectionRegistry = mock(AgentConnectionRegistry.class);

  @Test
  void configureTasksRegistersOneSecondFixedDelay() {
    ScheduledTaskRegistrar registrar = mock(ScheduledTaskRegistrar.class);

    new AgentRegisterRejectCloser(connectionRegistry).configureTasks(registrar);

    verify(registrar).addFixedDelayTask(any(Runnable.class), eq(Duration.ofSeconds(1)));
  }

  @Test
  void closeOnceUsesCurrentTime() {
    new AgentRegisterRejectCloser(connectionRegistry).closeOnce();

    verify(connectionRegistry).closeRejectedConnections(any(Instant.class));
  }

  @Test
  void closeOnceContainsRegistryFailure() {
    doThrow(new IllegalStateException("scheduler failure"))
        .when(connectionRegistry)
        .closeRejectedConnections(any(Instant.class));

    org.assertj.core.api.Assertions.assertThatNoException()
        .isThrownBy(() -> new AgentRegisterRejectCloser(connectionRegistry).closeOnce());
  }
}
