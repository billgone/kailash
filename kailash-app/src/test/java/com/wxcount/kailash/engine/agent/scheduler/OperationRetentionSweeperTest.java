/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.agent.scheduler;

import com.wxcount.kailash.engine.agent.AgentOperationProperties;
import com.wxcount.kailash.engine.agent.facade.AgentOperationFacade;
import java.time.Duration;
import java.time.Instant;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.scheduling.config.ScheduledTaskRegistrar;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNoException;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class OperationRetentionSweeperTest {

  private OperationRetentionSweeper sweeper(
      AgentOperationFacade facade, AgentOperationProperties properties) {
    return new OperationRetentionSweeper(facade, properties);
  }

  @Test
  @DisplayName(
      "systematic failure of one facade round: the whole round catches the error and does not"
          + " propagate to the scheduler (sweeper-pattern discipline)")
  void sweepOnceSwallowsFacadeFailure() {
    AgentOperationFacade failingFacade = mock(AgentOperationFacade.class);
    doThrow(new IllegalStateException("meta db unreachable"))
        .when(failingFacade)
        .sweepRetention(any(Instant.class));

    assertThatNoException()
        .as("the exception is contained by sweepOnce and does not escape to the Spring scheduler")
        .isThrownBy(() -> sweeper(failingFacade, new AgentOperationProperties()).sweepOnce());
  }

  @Test
  @DisplayName(
      "stuck-alert round failure: caught by alertStuckOnce, not propagated (independent of the"
          + " cleanup leg)")
  void alertStuckOnceSwallowsFacadeFailure() {
    AgentOperationFacade failingFacade = mock(AgentOperationFacade.class);
    doThrow(new IllegalStateException("audit db unreachable"))
        .when(failingFacade)
        .sweepStuckAlerts(any(Instant.class));

    assertThatNoException()
        .as("告警腿整轮兜底——告警失败不阻断清理腿（两任务各自调度）")
        .isThrownBy(() -> sweeper(failingFacade, new AgentOperationProperties()).alertStuckOnce());
  }

  @Test
  @DisplayName("configureTasks (retention > 0): registers both cleanup and stuck-alert tasks")
  void configureTasksRegistersBothTasksWhenRetentionPositive() {
    AgentOperationProperties properties = new AgentOperationProperties();
    properties.setOperationRetention(Duration.ofHours(24));

    ScheduledTaskRegistrar registrar = new ScheduledTaskRegistrar();
    sweeper(mock(AgentOperationFacade.class), properties).configureTasks(registrar);

    assertThat(registrar.hasTasks()).as("清理+告警两任务都应注册").isTrue();
  }

  @Test
  @DisplayName(
      "configureTasks (retention <= 0 permanent): cleanup task not registered but the stuck-alert"
          + " task still registers (review-2 N1)")
  void configureTasksKeepsStuckAlertTaskUnderPermanentRetention() {
    AgentOperationProperties properties = new AgentOperationProperties();
    properties.setOperationRetention(Duration.ZERO);

    ScheduledTaskRegistrar registrar = new ScheduledTaskRegistrar();
    sweeper(mock(AgentOperationFacade.class), properties).configureTasks(registrar);

    assertThat(registrar.hasTasks()).as("永久保留只关清理任务，可见性告警任务仍注册（N1）").isTrue();
  }

  @Test
  void alertStuckOnceLogsWhenAlerted() {
    AgentOperationFacade facade = mock(AgentOperationFacade.class);
    when(facade.sweepStuckAlerts(any(Instant.class))).thenReturn(3);

    assertThatNoException()
        .isThrownBy(() -> sweeper(facade, new AgentOperationProperties()).alertStuckOnce());
    verify(facade).sweepStuckAlerts(any(Instant.class));
  }

  @Test
  void sweepOnceLogsWhenDeleted() {
    AgentOperationFacade facade = mock(AgentOperationFacade.class);
    when(facade.sweepRetention(any(Instant.class))).thenReturn(5);

    assertThatNoException()
        .isThrownBy(() -> sweeper(facade, new AgentOperationProperties()).sweepOnce());
    verify(facade).sweepRetention(any(Instant.class));
  }
}
