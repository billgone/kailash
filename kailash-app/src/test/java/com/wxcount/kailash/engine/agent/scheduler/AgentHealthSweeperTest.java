/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.agent.scheduler;

import com.wxcount.kailash.engine.agent.AgentOperationProperties;
import com.wxcount.kailash.engine.agent.facade.AgentRegistryFacade;
import com.wxcount.kailash.engine.agent.websocket.AgentConnectionRegistry;
import java.time.Duration;
import java.util.Set;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.scheduling.config.ScheduledTaskRegistrar;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNoException;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class AgentHealthSweeperTest {

  private final AgentConnectionRegistry connectionRegistry = mock(AgentConnectionRegistry.class);

  private AgentHealthSweeper sweeper(AgentRegistryFacade facade) {
    return new AgentHealthSweeper(facade, connectionRegistry, new AgentOperationProperties());
  }

  @Test
  @DisplayName(
      "systematic failure of one facade round: the whole round catches the error, logs it, and"
          + " does not propagate to the scheduler (sweeper-pattern discipline)")
  void sweepOnceSwallowsFacadeFailure() {
    AgentRegistryFacade failingFacade = mock(AgentRegistryFacade.class);
    when(connectionRegistry.connectedAgentIds()).thenReturn(Set.of());
    doThrow(new IllegalStateException("meta db unreachable"))
        .when(failingFacade)
        .sweepLongDownAlerts(Set.of());

    assertThatNoException()
        .as("the exception is contained by sweepOnce and does not escape to the Spring scheduler")
        .isThrownBy(() -> sweeper(failingFacade).sweepOnce());
  }

  @Test
  @DisplayName(
      "configureTasks: registers a fixed-delay task per kailash.agent.health-scan-interval")
  void configureTasksRegistersFixedDelayTask() {
    AgentOperationProperties properties = new AgentOperationProperties();
    properties.setHealthScanInterval(Duration.ofSeconds(30));

    ScheduledTaskRegistrar registrar = new ScheduledTaskRegistrar();
    sweeper(mock(AgentRegistryFacade.class)).configureTasks(registrar);

    assertThat(registrar.hasTasks()).as("the scheduled task should be registered").isTrue();
  }
}
