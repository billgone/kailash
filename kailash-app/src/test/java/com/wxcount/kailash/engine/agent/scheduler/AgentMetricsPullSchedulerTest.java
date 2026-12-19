/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.agent.scheduler;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.wxcount.kailash.engine.agent.AgentMetricsProperties;
import com.wxcount.kailash.engine.agent.facade.AgentMetricsFacade;
import java.time.Duration;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.config.IntervalTask;
import org.springframework.scheduling.config.ScheduledTaskRegistrar;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

class AgentMetricsPullSchedulerTest {

  @Test
  void configureTasksRegistersFixedDelayAtPullIntervalAndTriggersPullAllConnected() {
    AgentMetricsProperties properties = new AgentMetricsProperties();
    properties.setPullInterval(Duration.ofSeconds(7));
    AgentMetricsFacade agentMetricsFacade = mock(AgentMetricsFacade.class);
    AgentMetricsPullScheduler scheduler =
        new AgentMetricsPullScheduler(agentMetricsFacade, properties);

    ScheduledTaskRegistrar registrar = new ScheduledTaskRegistrar();
    scheduler.configureTasks(registrar);

    List<IntervalTask> tasks = registrar.getFixedDelayTaskList();
    assertThat(tasks).hasSize(1);
    assertThat(tasks.get(0).getIntervalDuration())
        .as("fixed-delay 间隔应等于 kailash.agent-metrics.pull-interval")
        .isEqualTo(Duration.ofSeconds(7));

    tasks.get(0).getRunnable().run();
    verify(agentMetricsFacade).pullAllConnected();
  }

  @Test
  void aRoundThatThrowsIsSwallowedAndLoggedWithoutKillingTheSchedule() {
    AgentMetricsProperties properties = new AgentMetricsProperties();
    properties.setPullInterval(Duration.ofSeconds(7));
    AgentMetricsFacade agentMetricsFacade = mock(AgentMetricsFacade.class);
    doThrow(new IllegalStateException("systemic contract violation"))
        .when(agentMetricsFacade)
        .pullAllConnected();
    AgentMetricsPullScheduler scheduler =
        new AgentMetricsPullScheduler(agentMetricsFacade, properties);

    ScheduledTaskRegistrar registrar = new ScheduledTaskRegistrar();
    scheduler.configureTasks(registrar);
    Runnable taskBody = registrar.getFixedDelayTaskList().get(0).getRunnable();

    Logger logger = (Logger) LoggerFactory.getLogger(AgentMetricsPullScheduler.class);
    ListAppender<ILoggingEvent> appender = new ListAppender<>();
    appender.start();
    logger.addAppender(appender);
    try {
      org.assertj.core.api.Assertions.assertThatCode(taskBody::run)
          .as("任务体必须自吞异常——调度任务抛异常会终止后续调度")
          .doesNotThrowAnyException();
      List<ILoggingEvent> errors =
          appender.list.stream()
              .filter(event -> event.getLevel() == Level.ERROR)
              .filter(
                  event ->
                      event
                          .getFormattedMessage()
                          .contains("scheduled pull round failed unexpectedly"))
              .toList();
      assertThat(errors).as("自吞必须留痕：恰 1 条 ERROR 带精确文案（含栈）").hasSize(1);
      assertThat(errors.get(0).getThrowableProxy())
          .as("ERROR 事件应带原始异常栈（IllegalStateException 经 log.error 的 ex 参传入）")
          .isNotNull();
    } finally {
      logger.detachAppender(appender);
    }
    verify(agentMetricsFacade).pullAllConnected();
  }
}
