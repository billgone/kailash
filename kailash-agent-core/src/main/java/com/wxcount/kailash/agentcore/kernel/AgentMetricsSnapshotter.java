/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.agentcore.kernel;

import com.wxcount.common.error.SystemErrorCode;
import com.wxcount.common.exception.InternalErrorException;
import com.wxcount.ijsonrpc.JsonRpcDispatcher;
import com.wxcount.kailash.agentcore.contract.MetricsSnapshotJson;
import com.wxcount.kailash.agentcore.contract.MetricsSnapshotPrometheus;
import io.prometheus.metrics.model.registry.PrometheusRegistry;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ObjectNode;

public final class AgentMetricsSnapshotter implements AutoCloseable {

  public static final String METHOD = "agent.metricsSnapshot";

  public static final String THREAD_NAME = "agent-metrics-snapshot";

  private static final long STOP_TIMEOUT_SECONDS = 5;

  private final PrometheusRegistry registry;
  private final ObjectMapper mapper;
  private final Executor executor;
  private final boolean ownsExecutor;

  public AgentMetricsSnapshotter(PrometheusRegistry registry, ObjectMapper mapper) {
    this(registry, mapper, newSingleDaemonThreadExecutor(), true);
  }

  AgentMetricsSnapshotter(PrometheusRegistry registry, ObjectMapper mapper, Executor executor) {
    this(registry, mapper, executor, false);
  }

  private AgentMetricsSnapshotter(
      PrometheusRegistry registry, ObjectMapper mapper, Executor executor, boolean ownsExecutor) {
    this.registry = Objects.requireNonNull(registry, "registry");
    this.mapper = Objects.requireNonNull(mapper, "mapper");
    this.executor = Objects.requireNonNull(executor, "executor");
    this.ownsExecutor = ownsExecutor;
  }

  private static Executor newSingleDaemonThreadExecutor() {
    return Executors.newSingleThreadExecutor(
        runnable -> {
          Thread thread = new Thread(runnable, THREAD_NAME);
          thread.setDaemon(true);
          return thread;
        });
  }

  public void registerHandler(JsonRpcDispatcher dispatcher) {
    dispatcher.register(
        METHOD, request -> CompletableFuture.supplyAsync(this::snapshotJson, executor));
  }

  public ObjectNode snapshotJson() {
    return MetricsSnapshotJson.toJson(MetricsSnapshotPrometheus.fromRegistry(registry), mapper);
  }

  @Override

  @SuppressWarnings("PMD.CloseResource")
  public void close() {
    if (!ownsExecutor) {
      return;
    }
    ExecutorService executorService = (ExecutorService) executor;
    executorService.shutdownNow();
    boolean terminated = false;
    try {
      terminated = executorService.awaitTermination(STOP_TIMEOUT_SECONDS, TimeUnit.SECONDS);
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
    }
    if (!terminated) {

      throw new InternalErrorException(
          SystemErrorCode.ILLEGAL_STATE,
          THREAD_NAME + " thread did not terminate within " + STOP_TIMEOUT_SECONDS + "s");
    }
  }
}
