/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.agent.facade;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.wxcount.common.exception.BadRequestException;
import com.wxcount.common.exception.ForbiddenException;
import com.wxcount.common.exception.InternalErrorException;
import com.wxcount.kailash.engine.agent.AgentMetricsProperties;
import com.wxcount.kailash.engine.agent.dispatch.EmbeddedAgentProperties;
import com.wxcount.kailash.engine.agent.service.AgentMetricsForwardingService;
import com.wxcount.kailash.engine.agent.service.AgentMetricsForwardingService.PullOutcome;
import com.wxcount.kailash.engine.agent.service.AgentMetricsPullTrigger;
import com.wxcount.kailash.engine.agent.service.AgentMetricsStore;
import com.wxcount.kailash.sdk.auth.AuthContext;
import com.wxcount.kailash.sdk.auth.UserRole;
import com.wxcount.kailash.sdk.dto.AgentMetricsRefreshResponse;
import com.wxcount.kailash.sdk.dto.AgentMetricsRefreshResult;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class AgentMetricsFacadeTest {

  private static final String EMBEDDED_ID = "agent-embedded";
  private static final String AGENT_A = "agent-a";
  private static final String AGENT_B = "agent-b";

  private final AgentMetricsForwardingService forwardingService =
      mock(AgentMetricsForwardingService.class);
  private final AgentMetricsStore store = mock(AgentMetricsStore.class);

  private final AgentMetricsProperties properties = new AgentMetricsProperties();

  private AgentMetricsFacade facade;

  @BeforeEach
  void setUp() {
    AuthContext.set("1", "test-root", UserRole.ROOT);
    properties.setPullTimeout(Duration.ofSeconds(5));
    facade =
        new AgentMetricsFacade(
            forwardingService, store, embeddedProperties(), properties, Runnable::run);
  }

  @AfterEach
  void tearDown() {
    AuthContext.clear();
  }

  private static EmbeddedAgentProperties embeddedProperties() {
    EmbeddedAgentProperties properties = new EmbeddedAgentProperties();
    properties.setEmbeddedId(EMBEDDED_ID);
    return properties;
  }

  @Test
  void nonRootGets403() {
    AuthContext.set("2", "alice", UserRole.USER);

    assertThatThrownBy(() -> facade.refresh(null)).isInstanceOf(ForbiddenException.class);

    verifyNoInteractions(forwardingService, store);
  }

  @Test
  void blankAgentIdIsRejected() {
    assertThatThrownBy(() -> facade.refresh("  "))
        .isInstanceOf(BadRequestException.class)
        .hasMessageContaining("agentId must not be blank");

    verifyNoInteractions(forwardingService, store);
  }

  @Test
  void embeddedIdIsSkippedWithoutPull() {
    AgentMetricsRefreshResponse response = facade.refresh(EMBEDDED_ID);

    verify(forwardingService, never()).pullWaiting(anyString(), any());
    assertThat(response.succeeded()).isZero();
    assertThat(response.failed()).isZero();
    assertThat(response.skipped()).isEqualTo(1);
    assertThat(response.results()).hasSize(1);
    AgentMetricsRefreshResult result = response.results().get(0);
    assertThat(result.agentId()).isEqualTo(EMBEDDED_ID);
    assertThat(result.outcome()).isEqualTo("skipped");
    assertThat(result.reason()).isEqualTo("embedded_agent");
    assertThat(result.elapsedMs()).isZero();
    assertThat(result.familyCount()).isNull();
  }

  @Test
  void disconnectedAgentIsReportedNotConnected() {
    when(store.isConnected(AGENT_A)).thenReturn(false);

    AgentMetricsRefreshResponse response = facade.refresh(AGENT_A);

    verify(forwardingService, never()).pullWaiting(anyString(), any());
    assertThat(response.failed()).isEqualTo(1);
    assertThat(response.succeeded()).isZero();
    AgentMetricsRefreshResult result = response.results().get(0);
    assertThat(result.agentId()).isEqualTo(AGENT_A);
    assertThat(result.outcome()).isEqualTo("failed");
    assertThat(result.reason()).isEqualTo("not_connected");
    assertThat(result.elapsedMs()).isZero();
  }

  @Test
  void singleAgentPullsManually() {
    when(store.isConnected(AGENT_A)).thenReturn(true);
    when(forwardingService.pullWaiting(AGENT_A, AgentMetricsPullTrigger.MANUAL))
        .thenReturn(new PullOutcome(AGENT_A, true, null, 12L, 67));

    AgentMetricsRefreshResponse response = facade.refresh(AGENT_A);

    verify(forwardingService).pullWaiting(AGENT_A, AgentMetricsPullTrigger.MANUAL);
    assertThat(response.succeeded()).isEqualTo(1);
    assertThat(response.failed()).isZero();
    assertThat(response.skipped()).isZero();
    AgentMetricsRefreshResult result = response.results().get(0);
    assertThat(result.agentId()).isEqualTo(AGENT_A);
    assertThat(result.outcome()).isEqualTo("success");
    assertThat(result.elapsedMs()).isEqualTo(12L);
    assertThat(result.familyCount()).isEqualTo(67);
    assertThat(result.reason()).isNull();
  }

  @Test
  void allModeCoversConnectedRemoteAgentsSorted() {
    when(store.connectedAgentIds()).thenReturn(List.of(AGENT_B, AGENT_A, EMBEDDED_ID));
    when(forwardingService.pullWaiting(eq(AGENT_A), any()))
        .thenReturn(new PullOutcome(AGENT_A, true, null, 10L, 3));
    when(forwardingService.pullWaiting(eq(AGENT_B), any()))
        .thenReturn(new PullOutcome(AGENT_B, false, "timeout", 5000L, 0));

    AgentMetricsRefreshResponse response = facade.refresh(null);

    verify(forwardingService).pullWaiting(AGENT_A, AgentMetricsPullTrigger.MANUAL);
    verify(forwardingService).pullWaiting(AGENT_B, AgentMetricsPullTrigger.MANUAL);
    verify(forwardingService, never()).pullWaiting(eq(EMBEDDED_ID), any());
    assertThat(response.results())
        .as("结果按 agentId 排序")
        .extracting(AgentMetricsRefreshResult::agentId)
        .containsExactly(AGENT_A, AGENT_B);
    assertThat(response.succeeded()).isEqualTo(1);
    assertThat(response.failed()).isEqualTo(1);
    assertThat(response.skipped()).isZero();
  }

  @Test
  void allModeWaitsForEveryResult() throws Exception {
    properties.setPullTimeout(Duration.ofMillis(200));
    ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor();
    try {
      AgentMetricsFacade virtualExecutorFacade =
          new AgentMetricsFacade(
              forwardingService, store, embeddedProperties(), properties, executor);
      when(store.connectedAgentIds()).thenReturn(List.of("agent-fast", "agent-slow"));
      when(forwardingService.pullWaiting(eq("agent-slow"), any()))
          .thenAnswer(
              invocation -> {
                TimeUnit.MILLISECONDS.sleep(2500);
                return new PullOutcome("agent-slow", true, null, 2500L, 5);
              });
      when(forwardingService.pullWaiting(eq("agent-fast"), any()))
          .thenReturn(new PullOutcome("agent-fast", true, null, 1L, 2));

      AgentMetricsRefreshResponse response = virtualExecutorFacade.refresh(null);

      AgentMetricsRefreshResult slow = response.results().get(1);
      assertThat(slow.agentId()).isEqualTo("agent-slow");
      assertThat(slow.outcome()).isEqualTo("failed");
      assertThat(slow.reason()).isEqualTo("timeout");
      assertThat(slow.elapsedMs()).isEqualTo(1400L);
      assertThat(slow.familyCount()).isNull();
      AgentMetricsRefreshResult fast = response.results().get(0);
      assertThat(fast.agentId()).isEqualTo("agent-fast");
      assertThat(fast.outcome()).isEqualTo("success");
      assertThat(fast.familyCount()).isEqualTo(2);
      assertThat(response.succeeded()).isEqualTo(1);
      assertThat(response.failed()).isEqualTo(1);
    } finally {
      executor.shutdownNow();
    }
  }

  @Test
  void forget_waitsForInFlightPull_executesInsideLock_andReleasesIt() throws Exception {
    AgentMetricsStore realStore = new AgentMetricsStore();
    realStore.register(AGENT_A);
    AtomicBoolean lockBusyDuringForget = new AtomicBoolean();
    doAnswer(
            invocation -> {

              lockBusyDuringForget.set(realStore.tryLock(AGENT_A) == null);
              return null;
            })
        .when(forwardingService)
        .forget(AGENT_A);
    AgentMetricsProperties patientProperties = new AgentMetricsProperties();
    patientProperties.setPullTimeout(Duration.ofSeconds(5));
    AgentMetricsFacade lockingFacade =
        new AgentMetricsFacade(
            forwardingService, realStore, embeddedProperties(), patientProperties, Runnable::run);

    AgentMetricsStore.PullLock held = realStore.tryLock(AGENT_A);
    assertThat(held).isNotNull();
    long holdMillis = 200;
    Thread releaser =
        new Thread(
            () -> {
              try {
                TimeUnit.MILLISECONDS.sleep(holdMillis);
              } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
              }
              held.close();
            });
    long startNanos = System.nanoTime();
    releaser.start();
    lockingFacade.forget(AGENT_A);
    long elapsedMillis = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startNanos);
    releaser.join();

    assertThat(elapsedMillis)
        .as("forget 应等在飞拉取（占锁 %dms）结束后才删", holdMillis)
        .isGreaterThanOrEqualTo(holdMillis - 50);
    verify(forwardingService).forget(AGENT_A);
    assertThat(lockBusyDuringForget).as("forget 应在拉取锁内执行").isTrue();
    assertThat(realStore.tryLock(AGENT_A))
        .as("forget 返回时拉取锁已释放（service 是 mock、记录仍在——锁可再取即已释放）")
        .isNotNull();
  }

  @Test
  void onAgentRegistered_delegatesToService() {
    facade.onAgentRegistered(AGENT_A);
    verify(forwardingService).onRegistered(AGENT_A);
  }

  @Test
  void onAgentDisconnected_delegatesToService() {
    facade.onAgentDisconnected(AGENT_A);
    verify(forwardingService).onDisconnected(AGENT_A);
  }

  @Test
  void forget_withoutContention_delegatesToService() {
    AgentMetricsStore realStore = new AgentMetricsStore();
    realStore.register(AGENT_A);
    AgentMetricsFacade lockingFacade =
        new AgentMetricsFacade(
            forwardingService, realStore, embeddedProperties(), properties, Runnable::run);

    lockingFacade.forget(AGENT_A);

    verify(forwardingService).forget(AGENT_A);
  }

  @Test
  void forget_withoutRecord_shortCircuits() {
    AgentMetricsStore realStore = new AgentMetricsStore();
    AgentMetricsFacade lockingFacade =
        new AgentMetricsFacade(
            forwardingService, realStore, embeddedProperties(), properties, Runnable::run);

    lockingFacade.forget(AGENT_A);

    verify(forwardingService, never()).forget(anyString());
  }

  @Test
  void allModeReportsAgentErrorWhenTheExecutorTaskBubblesARuntimeException() {
    when(store.connectedAgentIds()).thenReturn(List.of(AGENT_A));
    when(forwardingService.pullWaiting(eq(AGENT_A), any()))
        .thenThrow(new IllegalStateException("systemic contract violation"));

    AgentMetricsRefreshResponse response = facade.refresh(null);

    assertThat(response.results()).hasSize(1);
    AgentMetricsRefreshResult row = response.results().get(0);
    assertThat(row.agentId()).isEqualTo(AGENT_A);
    assertThat(row.outcome()).isEqualTo("failed");
    assertThat(row.reason()).isEqualTo("agent_error");
    assertThat(row.elapsedMs()).as("异常完成腿未真正等满窗，elapsedMs 记 0").isZero();
    assertThat(response.succeeded()).isZero();
    assertThat(response.failed()).isEqualTo(1);
  }

  @Test
  void allModeReportsTimeoutWhenTheWaitIsInterrupted() throws Exception {
    ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor();
    try {
      when(store.connectedAgentIds()).thenReturn(List.of(AGENT_A));
      when(forwardingService.pullWaiting(eq(AGENT_A), any()))
          .thenAnswer(
              invocation -> {
                TimeUnit.SECONDS.sleep(5);
                return new PullOutcome(AGENT_A, true, null, 5_000L, 1);
              });
      AgentMetricsFacade virtualExecutorFacade =
          new AgentMetricsFacade(
              forwardingService, store, embeddedProperties(), properties, executor);
      AtomicReference<Thread> caller = new AtomicReference<>(Thread.currentThread());
      Thread interrupter =
          new Thread(
              () -> {
                try {
                  TimeUnit.MILLISECONDS.sleep(200);
                } catch (InterruptedException e) {
                  Thread.currentThread().interrupt();
                }
                caller.get().interrupt();
              });
      interrupter.start();

      AgentMetricsRefreshResponse response = virtualExecutorFacade.refresh(null);
      boolean interrupted = Thread.interrupted();
      interrupter.join();

      assertThat(response.results().get(0).reason()).isEqualTo("timeout");
      assertThat(response.results().get(0).outcome()).isEqualTo("failed");
      assertThat(response.results().get(0).elapsedMs()).as("打断腿未等满窗，elapsedMs 记 0").isZero();
      assertThat(interrupted).as("中断标志应被 await 恢复给调用方").isTrue();
    } finally {
      executor.shutdownNow();
      Thread.interrupted();
    }
  }

  @Test
  void forgetThrowsWithoutDeletingWhenWaitingForThePullLockIsInterrupted() throws Exception {
    AgentMetricsStore mockStore = mock(AgentMetricsStore.class);
    when(mockStore.exists(AGENT_A)).thenReturn(true);
    when(mockStore.lock(eq(AGENT_A), any(Duration.class))).thenThrow(new InterruptedException());
    AgentMetricsFacade interruptFacade =
        new AgentMetricsFacade(
            forwardingService, mockStore, embeddedProperties(), properties, Runnable::run);

    assertThatThrownBy(() -> interruptFacade.forget(AGENT_A))
        .isInstanceOf(InternalErrorException.class)
        .hasMessageContaining(AGENT_A)
        .hasMessageContaining("interrupted while waiting for the pull lock");

    verify(forwardingService, never()).forget(anyString());
    assertThat(Thread.interrupted()).as("中断标志应被恢复").isTrue();
  }

  @Test
  void forgetThrowsWithoutDeletingWhenThePullLockNeverArrives() throws Exception {
    AgentMetricsStore mockStore = mock(AgentMetricsStore.class);
    when(mockStore.exists(AGENT_A)).thenReturn(true);
    when(mockStore.lock(eq(AGENT_A), any(Duration.class))).thenReturn(null);
    AgentMetricsFacade noLockFacade =
        new AgentMetricsFacade(
            forwardingService, mockStore, embeddedProperties(), properties, Runnable::run);
    ListAppender<ILoggingEvent> appender = attachAppender();
    try {
      assertThatThrownBy(() -> noLockFacade.forget(AGENT_A))
          .isInstanceOf(InternalErrorException.class)
          .hasMessageContaining(AGENT_A)
          .hasMessageContaining(
              "pull lock could not be acquired within the wait window; agent metrics state was"
                  + " NOT removed; retry the deletion later");
    } finally {
      detachAppender(appender);
    }

    verify(forwardingService, never()).forget(anyString());
    verify(mockStore)
        .lock(
            eq(AGENT_A),
            eq(properties.getPullTimeout().multipliedBy(2).plus(Duration.ofSeconds(1))));
    List<ILoggingEvent> errors = events(appender, Level.ERROR, "[agent-metrics] forget");
    assertThat(errors).as("等锁超窗不删，应打一条 ERROR 便于服务端侧可见").hasSize(1);
    assertThat(errors.get(0).getFormattedMessage()).contains("agentId=" + AGENT_A);
  }

  private static ListAppender<ILoggingEvent> attachAppender() {
    Logger logger = (Logger) LoggerFactory.getLogger(AgentMetricsFacade.class);
    ListAppender<ILoggingEvent> appender = new ListAppender<>();
    appender.start();
    logger.addAppender(appender);
    return appender;
  }

  private static void detachAppender(ListAppender<ILoggingEvent> appender) {
    ((Logger) LoggerFactory.getLogger(AgentMetricsFacade.class)).detachAppender(appender);
    appender.stop();
  }

  private static List<ILoggingEvent> events(
      ListAppender<ILoggingEvent> appender, Level level, String needle) {
    return appender.list.stream()
        .filter(event -> event.getLevel() == level)
        .filter(event -> event.getFormattedMessage().contains(needle))
        .toList();
  }
}
