/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.agentcore.kernel;

import com.wxcount.common.exception.InternalErrorException;
import com.wxcount.ijsonrpc.JsonRpcDispatcher;
import com.wxcount.ijsonrpc.JsonRpcRequest;
import com.wxcount.ijsonrpc.JsonRpcResponse;
import io.prometheus.metrics.model.registry.Collector;
import io.prometheus.metrics.model.registry.PrometheusRegistry;
import io.prometheus.metrics.model.snapshots.CounterSnapshot;
import io.prometheus.metrics.model.snapshots.GaugeSnapshot;
import io.prometheus.metrics.model.snapshots.Labels;
import io.prometheus.metrics.model.snapshots.MetricMetadata;
import io.prometheus.metrics.model.snapshots.MetricSnapshot;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ObjectNode;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AgentMetricsSnapshotterTest {

  private static final ObjectMapper MAPPER = new ObjectMapper();

  private AgentMetricsSnapshotter snapshotter;

  @AfterEach
  void tearDown() {
    if (snapshotter != null) {
      snapshotter.close();
      snapshotter = null;
    }
  }

  private static final class RecordingCollector implements Collector {
    private final AtomicReference<String> collectedOnThread = new AtomicReference<>();
    private final AtomicInteger inFlight = new AtomicInteger();
    private final AtomicInteger maxInFlight = new AtomicInteger();
    private final AtomicReference<RuntimeException> failure = new AtomicReference<>();

    @Override
    public MetricSnapshot collect() {
      collectedOnThread.set(Thread.currentThread().getName());
      int now = inFlight.incrementAndGet();
      maxInFlight.accumulateAndGet(now, Math::max);
      try {

        Thread.sleep(100);
      } catch (InterruptedException e) {
        Thread.currentThread().interrupt();
      } finally {
        inFlight.decrementAndGet();
      }
      RuntimeException failureToThrow = failure.get();
      if (failureToThrow != null) {
        throw failureToThrow;
      }
      return new GaugeSnapshot(
          new MetricMetadata("probe"),
          List.of(new GaugeSnapshot.GaugeDataPointSnapshot(1.0, Labels.EMPTY, null)));
    }
  }

  @Test
  void handlerBuildsSnapshotOnDedicatedThread() throws Exception {
    RecordingCollector collector = new RecordingCollector();
    PrometheusRegistry registry = new PrometheusRegistry();
    registry.register(collector);

    snapshotter = new AgentMetricsSnapshotter(registry, MAPPER);
    JsonRpcDispatcher dispatcher = new JsonRpcDispatcher();
    snapshotter.registerHandler(dispatcher);

    AtomicReference<CompletableFuture<JsonRpcResponse>> futureRef = new AtomicReference<>();
    Thread dispatchThread =
        new Thread(
            () ->
                futureRef.set(
                    dispatcher.dispatchAsync(
                        JsonRpcRequest.call(AgentMetricsSnapshotter.METHOD, null, 1L))),
            "agent-rpc-dispatch-7");
    dispatchThread.start();
    dispatchThread.join(TimeUnit.SECONDS.toMillis(10));

    CompletableFuture<JsonRpcResponse> future = futureRef.get();
    assertThat(future).isInstanceOf(CompletableFuture.class);
    JsonRpcResponse response = future.get(10, TimeUnit.SECONDS);
    assertThat(collector.collectedOnThread.get())
        .as("collection must run on the dedicated snapshot thread")
        .isEqualTo(AgentMetricsSnapshotter.THREAD_NAME);

    assertThat(response.error()).isNull();
    ObjectNode result = (ObjectNode) response.result();
    assertThat(result.get("schemaVersion").asInt()).isEqualTo(1);
    assertThat(result.has("families")).isTrue();
    assertThat(result.get("families").isArray()).isTrue();
  }

  @Test
  void concurrentRequestsAreSerialized() throws Exception {
    RecordingCollector collector = new RecordingCollector();
    PrometheusRegistry registry = new PrometheusRegistry();
    registry.register(collector);

    snapshotter = new AgentMetricsSnapshotter(registry, MAPPER);
    JsonRpcDispatcher dispatcher = new JsonRpcDispatcher();
    snapshotter.registerHandler(dispatcher);

    int concurrency = 2;
    CountDownLatch startLatch = new CountDownLatch(1);
    CountDownLatch doneLatch = new CountDownLatch(concurrency);
    for (int i = 0; i < concurrency; i++) {
      final long requestId = i + 1L;
      final String dispatchThreadName = "agent-rpc-dispatch-" + i;
      Thread dispatchThread =
          new Thread(
              () -> {
                try {
                  startLatch.await();
                } catch (InterruptedException e) {
                  Thread.currentThread().interrupt();
                }
                try {
                  dispatcher
                      .dispatchAsync(
                          JsonRpcRequest.call(AgentMetricsSnapshotter.METHOD, null, requestId))
                      .get(10, TimeUnit.SECONDS);
                } catch (InterruptedException e) {
                  Thread.currentThread().interrupt();
                } catch (ExecutionException | TimeoutException e) {
                  throw new IllegalStateException("snapshot dispatch failed", e);
                }
                doneLatch.countDown();
              },
              dispatchThreadName);
      dispatchThread.start();
    }
    startLatch.countDown();
    assertThat(doneLatch.await(30, TimeUnit.SECONDS)).isTrue();

    assertThat(collector.maxInFlight.get())
        .as("collect() must never overlap with itself")
        .isEqualTo(1);
  }

  @Test
  void collectorFailureBecomesRpcError() {
    RecordingCollector collector = new RecordingCollector();
    collector.failure.set(new IllegalStateException("collector exploded"));
    PrometheusRegistry registry = new PrometheusRegistry();
    registry.register(collector);

    snapshotter = new AgentMetricsSnapshotter(registry, MAPPER, Runnable::run);
    JsonRpcDispatcher dispatcher = new JsonRpcDispatcher();
    snapshotter.registerHandler(dispatcher);

    JsonRpcResponse response =
        dispatcher
            .dispatchAsync(JsonRpcRequest.call(AgentMetricsSnapshotter.METHOD, null, 1L))
            .join();

    assertThat(response.error()).as("collector failure must surface as an RPC error").isNotNull();
    assertThat(response.result()).isNull();
    assertThat(response.id()).isEqualTo(1L);
  }

  @Test
  void closeStopsTheSnapshotThread() throws Exception {
    RecordingCollector collector = new RecordingCollector();
    PrometheusRegistry registry = new PrometheusRegistry();
    registry.register(collector);

    snapshotter = new AgentMetricsSnapshotter(registry, MAPPER);
    JsonRpcDispatcher dispatcher = new JsonRpcDispatcher();
    snapshotter.registerHandler(dispatcher);

    dispatcher
        .dispatchAsync(JsonRpcRequest.call(AgentMetricsSnapshotter.METHOD, null, 1L))
        .get(10, TimeUnit.SECONDS);
    assertThat(collector.collectedOnThread.get()).isEqualTo(AgentMetricsSnapshotter.THREAD_NAME);

    snapshotter.close();
    snapshotter = null;

    boolean stillAlive =
        Thread.getAllStackTraces().keySet().stream()
            .anyMatch(
                thread ->
                    thread.isAlive()
                        && thread.getName().equals(AgentMetricsSnapshotter.THREAD_NAME));
    assertThat(stillAlive).as("the snapshot thread must be stopped by close()").isFalse();
  }

  @org.junit.jupiter.api.Test
  void closeInterruptedWhileWaitingThrowsAndRestoresTheFlag() throws Exception {
    Object gate = new Object();
    AtomicReference<Thread> snapshotThread = new AtomicReference<>();
    Collector blockingCollector =
        () -> {
          snapshotThread.set(Thread.currentThread());
          synchronized (gate) {
            gate.notifyAll();
          }
          return emptySnapshot();
        };
    PrometheusRegistry registry = new PrometheusRegistry();
    registry.register(blockingCollector);

    AgentMetricsSnapshotter owned = new AgentMetricsSnapshotter(registry, MAPPER);
    JsonRpcDispatcher dispatcher = new JsonRpcDispatcher();
    owned.registerHandler(dispatcher);
    synchronized (gate) {

      var future =
          dispatcher.dispatchAsync(JsonRpcRequest.call(AgentMetricsSnapshotter.METHOD, null, 1L));
      long deadline = System.currentTimeMillis() + 10_000;
      while (snapshotThread.get() == null && System.currentTimeMillis() < deadline) {
        Thread.sleep(10);
      }
      deadline = System.currentTimeMillis() + 10_000;
      while ((snapshotThread.get() == null
              || snapshotThread.get().getState() != Thread.State.BLOCKED)
          && System.currentTimeMillis() < deadline) {
        Thread.sleep(10);
      }
      assertThat(snapshotThread.get()).as("collector 线程应已在 gate 监视器上阻塞").isNotNull();
      assertThat(snapshotThread.get().getState()).isEqualTo(Thread.State.BLOCKED);

      Thread.currentThread().interrupt();
      assertThatThrownBy(owned::close)
          .isInstanceOf(InternalErrorException.class)
          .hasMessageContaining("did not terminate within");
      assertThat(Thread.interrupted()).as("中断标志应被 close 恢复给调用方").isTrue();
      future.cancel(true);
    }

    long deadline = System.currentTimeMillis() + 10_000;
    while (snapshotThread.get().isAlive() && System.currentTimeMillis() < deadline) {
      Thread.sleep(20);
    }
    assertThat(snapshotThread.get().isAlive()).as("快照线程最终应结束").isFalse();
  }

  private static MetricSnapshot emptySnapshot() {
    return new CounterSnapshot(
        new MetricMetadata("block_gauge", null),
        List.of(new CounterSnapshot.CounterDataPointSnapshot(1.0, Labels.EMPTY, null, 0L)));
  }
}
