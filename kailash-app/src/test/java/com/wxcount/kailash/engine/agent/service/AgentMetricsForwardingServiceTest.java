/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.agent.service;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.wxcount.common.exception.BadRequestException;
import com.wxcount.ijsonrpc.IjsonrpcErrorCode;
import com.wxcount.ijsonrpc.JsonRpcError;
import com.wxcount.ijsonrpc.JsonRpcException;
import com.wxcount.ijsonrpc.JsonRpcResponse;
import com.wxcount.kailash.engine.agent.AgentMetricsProperties;
import com.wxcount.kailash.engine.agent.dispatch.EmbeddedAgentProperties;
import com.wxcount.kailash.engine.observability.KailashMetrics;
import com.wxcount.kailash.sdk.error.KailashErrorCode;
import io.prometheus.metrics.model.snapshots.CounterSnapshot;
import io.prometheus.metrics.model.snapshots.GaugeSnapshot;
import io.prometheus.metrics.model.snapshots.Labels;
import io.prometheus.metrics.model.snapshots.MetricMetadata;
import io.prometheus.metrics.model.snapshots.MetricSnapshot;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Queue;
import java.util.concurrent.AbstractExecutorService;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.LongSupplier;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

class AgentMetricsForwardingServiceTest {

  private static final String AGENT_A = "agent-a";
  private static final String EMBEDDED_ID = new EmbeddedAgentProperties().getEmbeddedId();

  private final long[] now = {0};

  private final AgentOperationService operationService = mock(AgentOperationService.class);
  private final AgentMetricsSnapshotDecoder decoder = mock(AgentMetricsSnapshotDecoder.class);
  private final KailashMetrics metrics = mock(KailashMetrics.class);
  private final AgentMetricsProperties properties = new AgentMetricsProperties();
  private final AgentMetricsStore store = new AgentMetricsStore(nanoClock());

  private final ExecutorService directExecutor =
      new AbstractExecutorService() {
        @Override
        public void execute(Runnable command) {
          command.run();
        }

        @Override
        public void shutdown() {}

        @Override
        public List<Runnable> shutdownNow() {
          return List.of();
        }

        @Override
        public boolean isShutdown() {
          return true;
        }

        @Override
        public boolean isTerminated() {
          return true;
        }

        @Override
        public boolean awaitTermination(long timeout, TimeUnit unit) {
          return true;
        }
      };

  private LongSupplier nanoClock() {
    return () -> now[0];
  }

  private AgentMetricsForwardingService newService() {
    return new AgentMetricsForwardingService(
        operationService,
        decoder,
        store,
        metrics,
        properties,
        new EmbeddedAgentProperties(),
        directExecutor,
        nanoClock());
  }

  private AgentMetricsForwardingService newService(ExecutorService executor) {
    return new AgentMetricsForwardingService(
        operationService,
        decoder,
        store,
        metrics,
        properties,
        new EmbeddedAgentProperties(),
        executor,
        nanoClock());
  }

  private static Map<String, Object> gaugeResult() {
    return Map.of(
        "schemaVersion",
        1,
        "families",
        List.of(
            Map.of(
                "name",
                "it_service_gauge",
                "type",
                "gauge",
                "help",
                "it gauge",
                "points",
                List.of(Map.of("labels", Map.of("env", "ut"), "value", 42.0)))));
  }

  private static List<MetricSnapshot> oneGaugeFamily() {
    GaugeSnapshot snapshot =
        new GaugeSnapshot(
            new MetricMetadata("it_service_gauge", "it gauge", null),
            List.of(
                new GaugeSnapshot.GaugeDataPointSnapshot(
                    42.0, Labels.of("kailash_source", AGENT_A), null)));
    return List.of(snapshot);
  }

  private void decoderReturnsOneFamily() {
    when(decoder.decode(any(), eq(AGENT_A)))
        .thenReturn(new AgentMetricsSnapshotDecoder.DecodedSnapshot(oneGaugeFamily(), 1));
  }

  private static CompletableFuture<JsonRpcResponse> successFuture() {
    return CompletableFuture.completedFuture(JsonRpcResponse.success(1L, gaugeResult()));
  }

  private static CompletableFuture<JsonRpcResponse> agentErrorFuture() {
    return CompletableFuture.completedFuture(
        JsonRpcResponse.failure(1L, new JsonRpcError(-32_000, "agent exploded", null)));
  }

  private static CompletableFuture<JsonRpcResponse> failedFuture(IjsonrpcErrorCode code) {
    CompletableFuture<JsonRpcResponse> future = new CompletableFuture<>();
    future.completeExceptionally(new JsonRpcException(code, code.messageKey()));
    return future;
  }

  private void invokeReturns(CompletableFuture<JsonRpcResponse>... futures) {
    Queue<CompletableFuture<JsonRpcResponse>> queue = new ConcurrentLinkedQueue<>(List.of(futures));
    when(operationService.invokeAgentMetricsSnapshot(eq(AGENT_A), any(Duration.class)))
        .thenAnswer(
            invocation -> {
              CompletableFuture<JsonRpcResponse> next = queue.poll();
              return next != null ? next : futures[futures.length - 1];
            });
  }

  private static ListAppender<ILoggingEvent> attachAppender() {
    Logger logger = (Logger) LoggerFactory.getLogger(AgentMetricsForwardingService.class);
    ListAppender<ILoggingEvent> appender = new ListAppender<>();
    appender.start();
    logger.addAppender(appender);
    return appender;
  }

  private static void detachAppender(ListAppender<ILoggingEvent> appender) {
    Logger logger = (Logger) LoggerFactory.getLogger(AgentMetricsForwardingService.class);
    logger.detachAppender(appender);
  }

  private static List<ILoggingEvent> events(
      ListAppender<ILoggingEvent> appender, Level level, String needle) {
    return appender.list.stream()
        .filter(event -> event.getLevel() == level)
        .filter(event -> event.getFormattedMessage().contains(needle))
        .toList();
  }

  @Test
  void onRegisteredPullsOnceWithRegisterTrigger() {
    invokeReturns(successFuture());
    decoderReturnsOneFamily();
    AgentMetricsForwardingService service = newService();

    service.onRegistered(AGENT_A);

    verify(operationService).invokeAgentMetricsSnapshot(AGENT_A, properties.getPullTimeout());
    verify(metrics).registerAgentMetrics(AGENT_A);
    verify(metrics).setAgentMetricsUp(AGENT_A, true);
    verify(metrics).recordAgentMetricsPull(eq(AGENT_A), eq("register"), anyLong());
  }

  @Test
  void successfulPullStoresDecodedFamilies() {
    invokeReturns(successFuture());
    List<MetricSnapshot> families = oneGaugeFamily();
    when(decoder.decode(any(), eq(AGENT_A)))
        .thenReturn(new AgentMetricsSnapshotDecoder.DecodedSnapshot(families, 1));
    AgentMetricsForwardingService service = newService();
    store.register(AGENT_A);

    AgentMetricsForwardingService.PullOutcome outcome =
        service.pullIfIdle(AGENT_A, AgentMetricsPullTrigger.MANUAL);

    assertThat(store.forwarded(AGENT_A)).isSameAs(families);
    assertThat(outcome).isNotNull();
    assertThat(outcome.agentId()).isEqualTo(AGENT_A);
    assertThat(outcome.succeeded()).isTrue();
    assertThat(outcome.familyCount()).isEqualTo(1);
  }

  @Test
  void failedPullKeepsPreviousSnapshotUntilStale() {
    invokeReturns(successFuture(), agentErrorFuture());
    decoderReturnsOneFamily();
    AgentMetricsForwardingService service = newService();
    store.register(AGENT_A);
    service.pullIfIdle(AGENT_A, AgentMetricsPullTrigger.MANUAL);
    List<MetricSnapshot> stored = store.forwarded(AGENT_A);
    assertThat(stored).isNotEmpty();

    AgentMetricsForwardingService.PullOutcome outcome =
        service.pullIfIdle(AGENT_A, AgentMetricsPullTrigger.MANUAL);

    assertThat(outcome.succeeded()).isFalse();
    assertThat(outcome.reason()).isEqualTo("agent_error");
    verify(metrics).setAgentMetricsUp(AGENT_A, false);
    verify(metrics).incrementAgentMetricsPullFailures(AGENT_A, "agent_error");
    assertThat(store.forwarded(AGENT_A)).as("stale 窗内旧快照应保留").isSameAs(stored);

    now[0] += properties.getStaleAfter().toNanos() + 1;
    assertThat(store.exposedAgents(properties.getStaleAfter()))
        .as("超过 stale-after 后不再暴露")
        .isEmpty();
  }

  @Test
  void reasonsAreClassified() {
    invokeReturns(
        failedFuture(IjsonrpcErrorCode.NO_CONNECTION),
        failedFuture(IjsonrpcErrorCode.CONNECTION_FAILED),
        failedFuture(IjsonrpcErrorCode.INVOKE_TIMEOUT),
        agentErrorFuture(),
        successFuture(),
        new CompletableFuture<>());
    decoderReturnsOneFamily();
    when(decoder.decode(any(), eq(AGENT_A)))
        .thenThrow(
            new BadRequestException(KailashErrorCode.INVALID_ARGUMENT, "must match the rule"));
    AgentMetricsForwardingService service = newService();
    store.register(AGENT_A);

    assertThat(service.pullIfIdle(AGENT_A, AgentMetricsPullTrigger.MANUAL).reason())
        .isEqualTo("disconnected");
    assertThat(service.pullIfIdle(AGENT_A, AgentMetricsPullTrigger.MANUAL).reason())
        .isEqualTo("disconnected");
    assertThat(service.pullIfIdle(AGENT_A, AgentMetricsPullTrigger.MANUAL).reason())
        .isEqualTo("timeout");
    assertThat(service.pullIfIdle(AGENT_A, AgentMetricsPullTrigger.MANUAL).reason())
        .isEqualTo("agent_error");
    assertThat(service.pullIfIdle(AGENT_A, AgentMetricsPullTrigger.MANUAL).reason())
        .isEqualTo("invalid_snapshot");

    properties.setPullTimeout(Duration.ofMillis(10));
    assertThat(service.pullIfIdle(AGENT_A, AgentMetricsPullTrigger.MANUAL).reason())
        .isEqualTo("timeout");
  }

  @Test
  void unexpectedDecoderFailureIsContainedAndClassified() {
    invokeReturns(successFuture());
    when(decoder.decode(any(), eq(AGENT_A))).thenThrow(new IllegalStateException("decoder bug"));
    AgentMetricsForwardingService service = newService();
    store.register(AGENT_A);
    ListAppender<ILoggingEvent> appender = attachAppender();
    try {
      AgentMetricsForwardingService.PullOutcome outcome =
          service.pullIfIdle(AGENT_A, AgentMetricsPullTrigger.MANUAL);

      assertThat(outcome.succeeded()).isFalse();
      assertThat(outcome.reason()).isEqualTo("invalid_snapshot");
      assertThat(events(appender, Level.ERROR, "[agent-metrics] pull failed unexpectedly"))
          .hasSize(1);
    } finally {
      detachAppender(appender);
    }
  }

  @Test
  void failureLogIsRateLimited() {
    invokeReturns(
        agentErrorFuture(),
        agentErrorFuture(),
        agentErrorFuture(),
        failedFuture(IjsonrpcErrorCode.INVOKE_TIMEOUT));
    decoderReturnsOneFamily();
    AgentMetricsForwardingService service = newService();
    store.register(AGENT_A);
    ListAppender<ILoggingEvent> appender = attachAppender();
    try {
      service.pullIfIdle(AGENT_A, AgentMetricsPullTrigger.MANUAL);
      service.pullIfIdle(AGENT_A, AgentMetricsPullTrigger.MANUAL);
      service.pullIfIdle(AGENT_A, AgentMetricsPullTrigger.MANUAL);
      assertThat(events(appender, Level.WARN, "[agent-metrics] pull failed"))
          .as("同因三连败在限频间隔内只打一条 WARN")
          .hasSize(1);

      service.pullIfIdle(AGENT_A, AgentMetricsPullTrigger.MANUAL);
      assertThat(events(appender, Level.WARN, "[agent-metrics] pull failed"))
          .as("换一个原因（timeout）应再打一条")
          .hasSize(2);
    } finally {
      detachAppender(appender);
    }
  }

  @Test
  void successWriteBackAfterDisconnectDoesNotResurrectUpOrFamilies() {
    invokeReturns(successFuture(), successFuture());
    decoderReturnsOneFamily();
    AgentMetricsForwardingService service = newService();
    store.register(AGENT_A);
    service.pullIfIdle(AGENT_A, AgentMetricsPullTrigger.MANUAL);
    verify(metrics).setAgentMetricsUp(AGENT_A, true);

    service.onDisconnected(AGENT_A);
    verify(metrics).setAgentMetricsUp(AGENT_A, false);

    AgentMetricsForwardingService.PullOutcome stale =
        service.pullIfIdle(AGENT_A, AgentMetricsPullTrigger.MANUAL);

    assertThat(stale.succeeded()).as("RPC 本身成功，结论仍为成功").isTrue();
    verify(metrics, times(1))
        .setAgentMetricsUp(eq(AGENT_A), eq(true));
    assertThat(store.forwarded(AGENT_A)).as("断连后迟到的成功不入仓").isEmpty();
    assertThat(store.exposedAgents(properties.getStaleAfter()))
        .as("最近成功时刻不更新——断连 agent 不回到暴露清单")
        .isEmpty();
  }

  @Test
  void rejectedSuccessAfterDisconnectLogsNoRecoveryAndRecordsNoTimer() {
    invokeReturns(agentErrorFuture(), successFuture());
    decoderReturnsOneFamily();
    AgentMetricsForwardingService service = newService();
    store.register(AGENT_A);
    service.pullIfIdle(AGENT_A, AgentMetricsPullTrigger.MANUAL);
    assertThat(store.consecutiveFailures(AGENT_A)).isEqualTo(1);
    service.onDisconnected(AGENT_A);

    ListAppender<ILoggingEvent> appender = attachAppender();
    AgentMetricsForwardingService.PullOutcome outcome;
    try {
      outcome = service.pullIfIdle(AGENT_A, AgentMetricsPullTrigger.MANUAL);
    } finally {
      detachAppender(appender);
    }

    assertThat(outcome.succeeded()).as("RPC 本身成功，结论仍为成功").isTrue();
    assertThat(events(appender, Level.INFO, "[agent-metrics] pull recovered"))
        .as("拒收腿不入账，不得打恢复日志——此刻连败仍是 1，打了就是误导")
        .isEmpty();
    verify(metrics, times(1))
        .recordAgentMetricsPull(eq(AGENT_A), eq("manual"), anyLong());
  }

  @Test
  void recoveryIsLoggedOnce() {
    invokeReturns(agentErrorFuture(), successFuture());
    decoderReturnsOneFamily();
    AgentMetricsForwardingService service = newService();
    store.register(AGENT_A);
    ListAppender<ILoggingEvent> appender = attachAppender();
    try {
      service.pullIfIdle(AGENT_A, AgentMetricsPullTrigger.MANUAL);
      service.pullIfIdle(AGENT_A, AgentMetricsPullTrigger.MANUAL);

      List<ILoggingEvent> recovered =
          events(appender, Level.INFO, "[agent-metrics] pull recovered");
      assertThat(recovered).hasSize(1);
      assertThat(recovered.get(0).getFormattedMessage()).contains("afterFailures=1");
    } finally {
      detachAppender(appender);
    }
  }

  @Test
  void recoveryResetsTheFailureLogRateLimitWindow() {
    invokeReturns(agentErrorFuture(), successFuture(), agentErrorFuture());
    decoderReturnsOneFamily();
    AgentMetricsForwardingService service = newService();
    store.register(AGENT_A);
    ListAppender<ILoggingEvent> appender = attachAppender();
    try {
      service.pullIfIdle(AGENT_A, AgentMetricsPullTrigger.MANUAL);
      service.pullIfIdle(AGENT_A, AgentMetricsPullTrigger.MANUAL);
      service.pullIfIdle(AGENT_A, AgentMetricsPullTrigger.MANUAL);

      assertThat(events(appender, Level.WARN, "[agent-metrics] pull failed"))
          .as("恢复后新一轮失败应立刻再打 WARN（限频时刻已随成功清零）")
          .hasSize(2);
      assertThat(events(appender, Level.INFO, "[agent-metrics] pull recovered")).hasSize(1);
    } finally {
      detachAppender(appender);
    }
  }

  @Test
  void failureLogCarriesRpcErrorButNeverThePayload() {
    Map<String, Object> markerResult =
        Map.of(
            "schemaVersion",
            1,
            "families",
            List.of(
                Map.of(
                    "name",
                    "it_secret_marker",
                    "type",
                    "gauge",
                    "points",
                    List.of(Map.of("labels", Map.of(), "value", 1.0)))));
    invokeReturns(
        agentErrorFuture(),
        CompletableFuture.completedFuture(JsonRpcResponse.success(1L, markerResult)));
    decoderReturnsOneFamily();
    when(decoder.decode(any(), eq(AGENT_A)))
        .thenThrow(
            new BadRequestException(
                KailashErrorCode.INVALID_ARGUMENT,
                "metric family name must match the rule: it_secret_marker"));
    AgentMetricsForwardingService service = newService();
    store.register(AGENT_A);
    ListAppender<ILoggingEvent> appender = attachAppender();
    try {
      service.pullIfIdle(AGENT_A, AgentMetricsPullTrigger.MANUAL);
      List<ILoggingEvent> failed = events(appender, Level.WARN, "[agent-metrics] pull failed");
      assertThat(failed).hasSize(1);
      assertThat(failed.get(0).getFormattedMessage()).contains("-32000").contains("agent exploded");

      service.pullIfIdle(AGENT_A, AgentMetricsPullTrigger.MANUAL);
      assertThat(events(appender, Level.WARN, "[agent-metrics] pull failed"))
          .as("invalid_snapshot 路径也应打一条 WARN（证明路径走到）")
          .hasSize(2);
      assertThat(
              appender.list.stream()
                  .filter(event -> event.getFormattedMessage().contains("it_secret_marker"))
                  .findAny())
          .as("任何日志事件都不得出现快照内容里的可识别字符串")
          .isEmpty();
    } finally {
      detachAppender(appender);
    }
  }

  @Test
  void scheduledRoundSwallowsUnexpectedFailuresFromTheTaskBody() {
    AgentMetricsStore failingStore = mock(AgentMetricsStore.class);
    when(failingStore.connectedAgentIds()).thenReturn(List.of(AGENT_A));
    when(failingStore.tryLock(AGENT_A)).thenThrow(new IllegalStateException("store blew up"));
    AgentMetricsForwardingService service =
        new AgentMetricsForwardingService(
            operationService,
            decoder,
            failingStore,
            metrics,
            properties,
            new EmbeddedAgentProperties(),
            directExecutor,
            nanoClock());
    ListAppender<ILoggingEvent> appender = attachAppender();
    try {
      org.assertj.core.api.Assertions.assertThatCode(() -> service.pullAllConnected())
          .as("任务体必须自吞异常")
          .doesNotThrowAnyException();
      assertThat(events(appender, Level.ERROR, "scheduled pull failed unexpectedly")).hasSize(1);
    } finally {
      detachAppender(appender);
    }
  }

  @Test
  void registeredPullSwallowsUnexpectedFailuresFromTheTaskBody() {
    AgentMetricsStore failingStore = mock(AgentMetricsStore.class);
    when(failingStore.tryLock(AGENT_A)).thenThrow(new IllegalStateException("store blew up"));
    AgentMetricsForwardingService service =
        new AgentMetricsForwardingService(
            operationService,
            decoder,
            failingStore,
            metrics,
            properties,
            new EmbeddedAgentProperties(),
            directExecutor,
            nanoClock());
    ListAppender<ILoggingEvent> appender = attachAppender();
    try {
      org.assertj.core.api.Assertions.assertThatCode(() -> service.onRegistered(AGENT_A))
          .doesNotThrowAnyException();
      assertThat(events(appender, Level.ERROR, "pull task failed unexpectedly")).hasSize(1);
    } finally {
      detachAppender(appender);
    }
  }

  @Test
  void pullWaitingReportsTimeoutWhenTheLockNeverArrives() {
    properties.setPullTimeout(Duration.ofMillis(10));
    AgentMetricsForwardingService service = newService();
    store.register(AGENT_A);
    AgentMetricsStore.PullLock held = store.tryLock(AGENT_A);
    assertThat(held).isNotNull();

    AgentMetricsForwardingService.PullOutcome outcome =
        service.pullWaiting(AGENT_A, AgentMetricsPullTrigger.MANUAL);

    assertThat(outcome.succeeded()).isFalse();
    assertThat(outcome.reason()).isEqualTo("timeout");
    assertThat(outcome.elapsedMs()).as("等锁失败不发调用，elapsed 为 0").isZero();
    verify(operationService, never()).invokeAgentMetricsSnapshot(eq(AGENT_A), any(Duration.class));
    held.close();
  }

  @Test
  void doPullConvergesAnInterruptedResponseWaitToTimeout() {
    CompletableFuture<JsonRpcResponse> never = new CompletableFuture<>();
    invokeReturns(never);
    decoderReturnsOneFamily();
    AgentMetricsForwardingService service = newService();
    store.register(AGENT_A);
    Thread.currentThread().interrupt();

    AgentMetricsForwardingService.PullOutcome outcome =
        service.pullIfIdle(AGENT_A, AgentMetricsPullTrigger.MANUAL);

    assertThat(Thread.interrupted()).as("中断标志应被 doPull 恢复").isTrue();
    assertThat(outcome.succeeded()).isFalse();
    assertThat(outcome.reason()).isEqualTo("timeout");
  }

  @Test
  void nonLibraryCauseIsClassifiedAgentErrorWithDashPlaceholder() {
    CompletableFuture<JsonRpcResponse> future = new CompletableFuture<>();
    future.completeExceptionally(new IllegalStateException("dispatcher exploded"));
    invokeReturns(future);
    decoderReturnsOneFamily();
    AgentMetricsForwardingService service = newService();
    store.register(AGENT_A);
    ListAppender<ILoggingEvent> appender = attachAppender();
    try {
      AgentMetricsForwardingService.PullOutcome outcome =
          service.pullIfIdle(AGENT_A, AgentMetricsPullTrigger.MANUAL);

      assertThat(outcome.reason()).isEqualTo("agent_error");
      List<ILoggingEvent> failed = events(appender, Level.WARN, "[agent-metrics] pull failed");
      assertThat(failed).hasSize(1);
      assertThat(failed.get(0).getFormattedMessage()).contains("rpcError=-");
    } finally {
      detachAppender(appender);
    }
  }

  @Test
  void rpcErrorFormattingTruncatesAndHandlesNullMessages() {
    properties.setPullTimeout(Duration.ofMillis(10));
    String longMessage = "x".repeat(250);
    invokeReturns(
        CompletableFuture.completedFuture(
            JsonRpcResponse.failure(
                1L, new JsonRpcError(-32_000, longMessage, null))),
        new CompletableFuture<>());
    decoderReturnsOneFamily();
    AgentMetricsForwardingService service = newService();
    store.register(AGENT_A);
    ListAppender<ILoggingEvent> appender = attachAppender();
    try {
      service.pullIfIdle(AGENT_A, AgentMetricsPullTrigger.MANUAL);
      List<ILoggingEvent> failed = events(appender, Level.WARN, "[agent-metrics] pull failed");
      assertThat(failed).hasSize(1);
      String formatted = failed.get(0).getFormattedMessage();
      assertThat(formatted).contains("-32000");
      long markerCount = formatted.chars().filter(c -> c == 'x').count();
      assertThat((int) markerCount).as("消息应截断到 200 字符").isEqualTo(200);

      now[0] += Duration.ofMinutes(6).toNanos();
      CompletableFuture<JsonRpcResponse> rpcErrorFuture = new CompletableFuture<>();
      rpcErrorFuture.completeExceptionally(
          new JsonRpcException(new JsonRpcError(-32_100, null, null)));
      when(operationService.invokeAgentMetricsSnapshot(eq(AGENT_A), any(Duration.class)))
          .thenReturn(rpcErrorFuture);
      properties.setPullTimeout(Duration.ofSeconds(1));
      service.pullIfIdle(AGENT_A, AgentMetricsPullTrigger.MANUAL);
      List<ILoggingEvent> second =
          events(appender, Level.WARN, "[agent-metrics] pull failed").stream().skip(1).toList();
      assertThat(second).hasSize(1);
      assertThat(second.get(0).getFormattedMessage())
          .as("null 消息应格式化为空串：rpcError 字段 = 码 + 空格，无消息文本")
          .contains("rpcError=-32100 , elapsedMs=");
    } finally {
      detachAppender(appender);
    }
  }

  @Test
  void rpcErrorMessageNewlinesAreFlattenedBeforeTruncation() {
    invokeReturns(
        CompletableFuture.completedFuture(
            JsonRpcResponse.failure(1L, new JsonRpcError(-32_000, "line1\nline2\rline3", null))));
    decoderReturnsOneFamily();
    AgentMetricsForwardingService service = newService();
    store.register(AGENT_A);
    ListAppender<ILoggingEvent> appender = attachAppender();
    try {
      service.pullIfIdle(AGENT_A, AgentMetricsPullTrigger.MANUAL);
    } finally {
      detachAppender(appender);
    }

    List<ILoggingEvent> failed = events(appender, Level.WARN, "[agent-metrics] pull failed");
    assertThat(failed).hasSize(1);
    String formatted = failed.get(0).getFormattedMessage();
    assertThat(formatted)
        .as("换行应替换为字面 \\n（反斜杠 + n），日志保持单行")
        .contains("rpcError=-32000 line1\\nline2\\nline3");
  }

  @Test
  void rejectedSnapshotLogsAGuardedDebugLineWithoutThePayload() {
    invokeReturns(successFuture());
    when(decoder.decode(any(), eq(AGENT_A)))
        .thenThrow(
            new BadRequestException(
                KailashErrorCode.INVALID_ARGUMENT,
                "metric family name must match the rule: it_secret_marker"));
    AgentMetricsForwardingService service = newService();
    store.register(AGENT_A);
    Logger logger = (Logger) LoggerFactory.getLogger(AgentMetricsForwardingService.class);
    Level originalLevel = logger.getLevel();
    logger.setLevel(Level.DEBUG);
    ListAppender<ILoggingEvent> appender = attachAppender();
    try {
      service.pullIfIdle(AGENT_A, AgentMetricsPullTrigger.MANUAL);
    } finally {
      detachAppender(appender);
      logger.setLevel(originalLevel);
    }

    List<ILoggingEvent> debugs = events(appender, Level.DEBUG, "metrics snapshot rejected");
    assertThat(debugs).as("快照被拒应打一条 debug").hasSize(1);
    String formatted = debugs.get(0).getFormattedMessage();
    assertThat(formatted)
        .contains("agentId=" + AGENT_A)
        .contains("trigger=manual")
        .contains("reason=invalid_snapshot")
        .as("消息不携带快照内容（拒绝规则名只在异常栈里）")
        .doesNotContain("it_secret_marker");
    assertThat(debugs.get(0).getThrowableProxy()).as("拒绝异常应随 debug 带栈").isNotNull();
  }

  @Test
  void successPullLogsAGuardedDebugLine() {
    invokeReturns(successFuture());
    decoderReturnsOneFamily();
    AgentMetricsForwardingService service = newService();
    store.register(AGENT_A);
    Logger logger = (Logger) LoggerFactory.getLogger(AgentMetricsForwardingService.class);
    Level originalLevel = logger.getLevel();
    logger.setLevel(Level.DEBUG);
    ListAppender<ILoggingEvent> appender = attachAppender();
    try {
      service.pullIfIdle(AGENT_A, AgentMetricsPullTrigger.MANUAL);
    } finally {
      detachAppender(appender);
      logger.setLevel(originalLevel);
    }

    List<ILoggingEvent> debugs = events(appender, Level.DEBUG, "[agent-metrics] pull succeeded");
    assertThat(debugs).hasSize(1);
    assertThat(debugs.get(0).getFormattedMessage())
        .contains("agentId=" + AGENT_A)
        .contains("trigger=manual")
        .contains("families=1")
        .contains("elapsedMs=");
  }

  @Test
  void pullIfIdleSkipsWhenAnotherPullIsInProgress() throws Exception {
    CountDownLatch invokeStarted = new CountDownLatch(1);
    CompletableFuture<JsonRpcResponse> pending = new CompletableFuture<>();
    when(operationService.invokeAgentMetricsSnapshot(eq(AGENT_A), any(Duration.class)))
        .thenAnswer(
            invocation -> {
              invokeStarted.countDown();
              return pending;
            });
    decoderReturnsOneFamily();
    AgentMetricsForwardingService service = newService();
    store.register(AGENT_A);

    AtomicReference<AgentMetricsForwardingService.PullOutcome> firstOutcome =
        new AtomicReference<>();
    Thread puller =
        new Thread(
            () -> firstOutcome.set(service.pullIfIdle(AGENT_A, AgentMetricsPullTrigger.SCHEDULED)));
    puller.start();
    assertThat(invokeStarted.await(5, TimeUnit.SECONDS)).isTrue();

    assertThat(service.pullIfIdle(AGENT_A, AgentMetricsPullTrigger.MANUAL))
        .as("已有拉取在进行时 pullIfIdle 应返回 null")
        .isNull();

    pending.complete(JsonRpcResponse.success(1L, gaugeResult()));
    puller.join(5_000);
    assertThat(firstOutcome.get()).as("挂起的拉取应在响应到达后完成").isNotNull();
  }

  @Test
  void pullWaitingWaitsForTheInProgressPull() throws Exception {
    properties.setPullTimeout(Duration.ofSeconds(5));
    invokeReturns(successFuture());
    decoderReturnsOneFamily();
    AgentMetricsForwardingService service = newService();
    store.register(AGENT_A);
    AgentMetricsStore.PullLock inProgress = store.tryLock(AGENT_A);
    assertThat(inProgress).isNotNull();

    AtomicReference<AgentMetricsForwardingService.PullOutcome> waitingOutcome =
        new AtomicReference<>();
    Thread waiter =
        new Thread(
            () -> waitingOutcome.set(service.pullWaiting(AGENT_A, AgentMetricsPullTrigger.MANUAL)));
    waiter.start();
    waiter.join(200);
    assertThat(waiter.isAlive()).as("锁被占期间 pullWaiting 应仍阻塞在等锁").isTrue();
    verify(operationService, never()).invokeAgentMetricsSnapshot(eq(AGENT_A), any(Duration.class));

    inProgress.close();
    waiter.join(5_000);

    assertThat(waitingOutcome.get()).as("等待结束后应自己再拉一次").isNotNull();
    assertThat(waitingOutcome.get().succeeded()).isTrue();
    verify(operationService, times(1)).invokeAgentMetricsSnapshot(eq(AGENT_A), any(Duration.class));
  }

  @Test
  void pullWaitingHandlesInterruptByRestoringTheFlag() throws Exception {
    AgentMetricsForwardingService service = newService();
    store.register(AGENT_A);
    AgentMetricsStore.PullLock held = store.tryLock(AGENT_A);
    assertThat(held).isNotNull();

    AtomicReference<AgentMetricsForwardingService.PullOutcome> outcome = new AtomicReference<>();
    AtomicBoolean interruptRestored = new AtomicBoolean(false);
    Thread waiter =
        new Thread(
            () -> {
              outcome.set(service.pullWaiting(AGENT_A, AgentMetricsPullTrigger.MANUAL));
              interruptRestored.set(Thread.currentThread().isInterrupted());
            });
    waiter.start();
    waiter.join(200);
    waiter.interrupt();
    waiter.join(5_000);
    held.close();

    assertThat(outcome.get()).isNotNull();
    assertThat(outcome.get().succeeded()).isFalse();
    assertThat(outcome.get().reason()).isEqualTo("timeout");
    assertThat(interruptRestored.get()).as("中断标志应被恢复").isTrue();
    verify(operationService, never()).invokeAgentMetricsSnapshot(eq(AGENT_A), any(Duration.class));
  }

  @Test
  void pullAllConnectedSubmitsOneTaskPerConnectedAgent() {
    ExecutorService executor = mock(ExecutorService.class);
    AgentMetricsForwardingService service = newService(executor);
    store.register(AGENT_A);
    store.register("agent-b");
    store.register("agent-offline");
    store.markDisconnected("agent-offline");
    store.register(EMBEDDED_ID);

    service.pullAllConnected();

    verify(executor, times(2)).execute(any(Runnable.class));
  }

  @Test
  void onDisconnectedDropsForwardedAndClearsUp() {
    invokeReturns(successFuture());
    decoderReturnsOneFamily();
    AgentMetricsForwardingService service = newService();

    store.register(AGENT_A);
    service.pullIfIdle(AGENT_A, AgentMetricsPullTrigger.MANUAL);
    assertThat(store.forwarded(AGENT_A)).isNotEmpty();
    verify(metrics).setAgentMetricsUp(AGENT_A, true);

    service.onDisconnected(AGENT_A);

    assertThat(store.forwarded(AGENT_A)).isEmpty();
    assertThat(store.isConnected(AGENT_A)).isFalse();
    verify(metrics).setAgentMetricsUp(AGENT_A, false);
    verify(metrics).setAgentMetricsWithheldFamilies(AGENT_A, 0);
  }

  @Test
  void onDisconnectedForUnknownAgentTouchesNothing() {
    newService().onDisconnected("ghost");

    verifyNoInteractions(metrics);
  }

  @Test
  void forgetRemovesStateAndMeters() {

    invokeReturns(successFuture());
    decoderReturnsOneFamily();
    AgentMetricsForwardingService service = newService();
    service.onRegistered(AGENT_A);

    service.forget(AGENT_A);

    assertThat(store.exists(AGENT_A)).isFalse();
    verify(metrics).unregisterAgentMetrics(AGENT_A);

    service.forget(AGENT_A);
    verify(metrics, times(1)).unregisterAgentMetrics(AGENT_A);
  }

  @Test
  void nothingIsWrittenToTheOperationJournal() {
    invokeReturns(successFuture(), agentErrorFuture(), successFuture());
    when(decoder.decode(any(), eq(AGENT_A)))
        .thenReturn(new AgentMetricsSnapshotDecoder.DecodedSnapshot(oneGaugeFamily(), 1))
        .thenThrow(new BadRequestException(KailashErrorCode.INVALID_ARGUMENT, "bad snapshot"));
    AgentMetricsForwardingService service = newService();
    store.register(AGENT_A);

    service.pullIfIdle(AGENT_A, AgentMetricsPullTrigger.MANUAL);
    service.pullIfIdle(AGENT_A, AgentMetricsPullTrigger.MANUAL);
    service.pullIfIdle(AGENT_A, AgentMetricsPullTrigger.MANUAL);

    verify(operationService, times(3)).invokeAgentMetricsSnapshot(eq(AGENT_A), any(Duration.class));
    verifyNoMoreInteractions(operationService);
  }

  @Test
  void lowerCounterValueAfterAgentRestartIsStoredAsIs() {
    when(operationService.invokeAgentMetricsSnapshot(eq(AGENT_A), any(Duration.class)))
        .thenReturn(successFuture(), successFuture());
    when(decoder.decode(any(), eq(AGENT_A)))
        .thenReturn(new AgentMetricsSnapshotDecoder.DecodedSnapshot(counterFamily(1_000.0), 1))
        .thenReturn(new AgentMetricsSnapshotDecoder.DecodedSnapshot(counterFamily(3.0), 1));
    AgentMetricsForwardingService service = newService();
    store.register(AGENT_A);

    service.pullIfIdle(AGENT_A, AgentMetricsPullTrigger.MANUAL);
    service.pullIfIdle(AGENT_A, AgentMetricsPullTrigger.MANUAL);

    List<MetricSnapshot> held = store.forwarded(AGENT_A);
    assertThat(held).hasSize(1);
    CounterSnapshot.CounterDataPointSnapshot point =
        ((CounterSnapshot) held.get(0)).getDataPoints().get(0);
    assertThat(point.getValue()).as("counter 重置应原样存储，不做加减补偿").isEqualTo(3.0);
    assertThat(point.getLabels().get("kailash_source")).isEqualTo(AGENT_A);
  }

  @Test
  void embeddedIdIsNeverPulled() {
    AgentMetricsForwardingService service = newService();

    service.onRegistered(EMBEDDED_ID);

    assertThat(store.exists(EMBEDDED_ID)).isFalse();
    verifyNoInteractions(operationService);
    verifyNoInteractions(metrics);
  }

  private static List<MetricSnapshot> counterFamily(double value) {
    CounterSnapshot snapshot =
        new CounterSnapshot(
            new MetricMetadata("it_counter", "it counter", null),
            List.of(
                new CounterSnapshot.CounterDataPointSnapshot(
                    value, Labels.of("kailash_source", AGENT_A), null, 0L)));
    return List.of(snapshot);
  }
}
