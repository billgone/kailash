/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.agent.service;

import com.wxcount.common.exception.BadRequestException;
import com.wxcount.ijsonrpc.IjsonrpcErrorCode;
import com.wxcount.ijsonrpc.JsonRpcError;
import com.wxcount.ijsonrpc.JsonRpcException;
import com.wxcount.ijsonrpc.JsonRpcResponse;
import com.wxcount.kailash.engine.agent.AgentMetricsProperties;
import com.wxcount.kailash.engine.agent.dispatch.EmbeddedAgentProperties;
import com.wxcount.kailash.engine.observability.KailashMetrics;
import java.time.Duration;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.LongSupplier;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Service;

@Slf4j
@Service
public class AgentMetricsForwardingService {

  private static final long GET_MARGIN_MILLIS = 1_000;

  private static final int RPC_ERROR_MESSAGE_MAX_LENGTH = 200;

  private static final String NO_RPC_ERROR_PLACEHOLDER = "-";

  private final AgentOperationService operationService;
  private final AgentMetricsSnapshotDecoder decoder;
  private final AgentMetricsStore store;
  private final KailashMetrics metrics;
  private final AgentMetricsProperties properties;
  private final EmbeddedAgentProperties embeddedProperties;
  private final ExecutorService executor;
  private final LongSupplier nanoClock;

  @Autowired
  public AgentMetricsForwardingService(
      AgentOperationService operationService,
      AgentMetricsSnapshotDecoder decoder,
      AgentMetricsStore store,
      KailashMetrics metrics,
      AgentMetricsProperties properties,
      EmbeddedAgentProperties embeddedProperties,
      @Qualifier("agentMetricsPullExecutor") ExecutorService executor) {
    this(
        operationService,
        decoder,
        store,
        metrics,
        properties,
        embeddedProperties,
        executor,
        System::nanoTime);
  }

  AgentMetricsForwardingService(
      AgentOperationService operationService,
      AgentMetricsSnapshotDecoder decoder,
      AgentMetricsStore store,
      KailashMetrics metrics,
      AgentMetricsProperties properties,
      EmbeddedAgentProperties embeddedProperties,
      ExecutorService executor,
      LongSupplier nanoClock) {
    this.operationService = operationService;
    this.decoder = decoder;
    this.store = store;
    this.metrics = metrics;
    this.properties = properties;
    this.embeddedProperties = embeddedProperties;
    this.executor = executor;
    this.nanoClock = nanoClock;
  }

  public void onRegistered(String agentId) {
    if (embeddedProperties.getEmbeddedId().equals(agentId)) {
      return;
    }
    if (store.register(agentId)) {
      metrics.registerAgentMetrics(agentId);
    }
    metrics.setAgentMetricsUp(agentId, false);
    submitPull(agentId, AgentMetricsPullTrigger.REGISTER);
  }

  public void onDisconnected(String agentId) {
    if (!store.exists(agentId)) {
      return;
    }
    store.markDisconnected(agentId);
    metrics.setAgentMetricsUp(agentId, false);
    metrics.setAgentMetricsWithheldFamilies(agentId, 0);
  }

  public void forget(String agentId) {
    if (store.forget(agentId)) {
      metrics.unregisterAgentMetrics(agentId);
    }
  }

  public void pullAllConnected() {
    String embeddedId = embeddedProperties.getEmbeddedId();
    for (String agentId : store.connectedAgentIds()) {
      if (embeddedId.equals(agentId)) {
        continue;
      }
      executor.execute(
          () -> {
            try {
              pullIfIdle(agentId, AgentMetricsPullTrigger.SCHEDULED);
            } catch (RuntimeException exception) {
              log.error(
                  "[agent-metrics] scheduled pull failed unexpectedly, agentId={}",
                  agentId,
                  exception);
            }
          });
    }
  }

  public PullOutcome pullIfIdle(String agentId, AgentMetricsPullTrigger trigger) {

    try (AgentMetricsStore.PullLock lock = store.tryLock(agentId)) {
      if (lock == null) {
        return null;
      }
      return doPull(agentId, trigger);
    }
  }

  public PullOutcome pullWaiting(String agentId, AgentMetricsPullTrigger trigger) {
    try (AgentMetricsStore.PullLock lock = store.lock(agentId, properties.getPullTimeout())) {
      if (lock == null) {
        return waitingOutcome(agentId);
      }
      return doPull(agentId, trigger);
    } catch (InterruptedException exception) {
      Thread.currentThread().interrupt();
      return waitingOutcome(agentId);
    }
  }

  private static PullOutcome waitingOutcome(String agentId) {
    return new PullOutcome(agentId, false, AgentMetricsPullReason.TIMEOUT.wireName(), 0, 0);
  }

  private PullOutcome doPull(String agentId, AgentMetricsPullTrigger trigger) {
    long startNanos = nanoClock.getAsLong();
    try {
      Duration timeout = properties.getPullTimeout();
      JsonRpcResponse response =
          operationService
              .invokeAgentMetricsSnapshot(agentId, timeout)
              .get(timeout.toMillis() + GET_MARGIN_MILLIS, TimeUnit.MILLISECONDS);
      if (response.error() != null) {

        return fail(
            agentId,
            trigger,
            AgentMetricsPullReason.AGENT_ERROR,
            startNanos,
            rpcErrorText(response.error().code(), response.error().message()));
      }
      return succeed(agentId, trigger, decoder.decode(response.result(), agentId), startNanos);
    } catch (ExecutionException exception) {
      return fail(
          agentId,
          trigger,
          classifyInvokeFailure(exception.getCause()),
          startNanos,
          rpcErrorText(exception.getCause()));
    } catch (TimeoutException exception) {

      return fail(agentId, trigger, AgentMetricsPullReason.TIMEOUT, startNanos, null);
    } catch (InterruptedException exception) {
      Thread.currentThread().interrupt();
      return fail(agentId, trigger, AgentMetricsPullReason.TIMEOUT, startNanos, null);
    } catch (BadRequestException exception) {

      if (log.isDebugEnabled()) {
        log.debug(
            "[agent-metrics] metrics snapshot rejected, agentId={}, trigger={}, reason={}",
            agentId,
            trigger.wireName(),
            AgentMetricsPullReason.INVALID_SNAPSHOT.wireName(),
            exception);
      }
      return fail(agentId, trigger, AgentMetricsPullReason.INVALID_SNAPSHOT, startNanos, null);
    } catch (RuntimeException exception) {

      log.error("[agent-metrics] pull failed unexpectedly, agentId={}", agentId, exception);
      return fail(agentId, trigger, AgentMetricsPullReason.INVALID_SNAPSHOT, startNanos, null);
    }
  }

  private PullOutcome succeed(
      String agentId,
      AgentMetricsPullTrigger trigger,
      AgentMetricsSnapshotDecoder.DecodedSnapshot decoded,
      long startNanos) {

    long failuresBefore = store.consecutiveFailures(agentId);
    boolean recorded = store.recordSuccess(agentId, decoded.families());
    metrics.setAgentMetricsUp(agentId, store.isConnected(agentId));
    long elapsedMs = elapsedMillis(startNanos);
    if (recorded) {
      if (failuresBefore > 0) {
        log.info(
            "[agent-metrics] pull recovered, agentId={}, afterFailures={}",
            agentId,
            failuresBefore);
      }
      metrics.recordAgentMetricsPull(agentId, trigger.wireName(), elapsedMs);
    }
    if (log.isDebugEnabled()) {
      log.debug(
          "[agent-metrics] pull succeeded, agentId={}, trigger={}, families={}, elapsedMs={}",
          agentId,
          trigger.wireName(),
          decoded.wireFamilyCount(),
          elapsedMs);
    }
    return new PullOutcome(agentId, true, null, elapsedMs, decoded.wireFamilyCount());
  }

  private PullOutcome fail(
      String agentId,
      AgentMetricsPullTrigger trigger,
      AgentMetricsPullReason reason,
      long startNanos,
      String rpcError) {
    long elapsedMs = elapsedMillis(startNanos);
    store.recordFailure(agentId, reason.wireName());
    metrics.setAgentMetricsUp(agentId, false);
    metrics.incrementAgentMetricsPullFailures(agentId, reason.wireName());
    if (store.shouldLogFailure(agentId, reason.wireName(), properties.getFailureLogInterval())) {
      log.warn(
          "[agent-metrics] pull failed, agentId={}, trigger={}, reason={}, rpcError={},"
              + " elapsedMs={}, consecutiveFailures={}",
          agentId,
          trigger.wireName(),
          reason.wireName(),
          rpcError == null ? NO_RPC_ERROR_PLACEHOLDER : rpcError,
          elapsedMs,
          store.consecutiveFailures(agentId));
      store.markFailureLogged(agentId, reason.wireName());
    }
    metrics.recordAgentMetricsPull(agentId, trigger.wireName(), elapsedMs);
    return new PullOutcome(agentId, false, reason.wireName(), elapsedMs, 0);
  }

  private static AgentMetricsPullReason classifyInvokeFailure(Throwable cause) {
    IjsonrpcErrorCode code = AgentOperationService.rpcErrorCode(cause);
    if (code == IjsonrpcErrorCode.NO_CONNECTION || code == IjsonrpcErrorCode.CONNECTION_FAILED) {
      return AgentMetricsPullReason.DISCONNECTED;
    }
    if (code == IjsonrpcErrorCode.INVOKE_TIMEOUT) {
      return AgentMetricsPullReason.TIMEOUT;
    }
    return AgentMetricsPullReason.AGENT_ERROR;
  }

  private void submitPull(String agentId, AgentMetricsPullTrigger trigger) {
    executor.execute(
        () -> {
          try {
            pullIfIdle(agentId, trigger);
          } catch (RuntimeException exception) {
            log.error(
                "[agent-metrics] pull task failed unexpectedly, agentId={}, trigger={}",
                agentId,
                trigger.wireName(),
                exception);
          }
        });
  }

  private static String rpcErrorText(int code, String message) {
    return code + " " + truncate(message);
  }

  private static String rpcErrorText(Throwable cause) {
    if (cause instanceof JsonRpcException jsonRpcException && jsonRpcException.rpcError() != null) {
      JsonRpcError rpcError = jsonRpcException.rpcError();
      return rpcError.code() + " " + truncate(rpcError.message());
    }
    IjsonrpcErrorCode code = AgentOperationService.rpcErrorCode(cause);
    if (code != null) {
      return code.sequence() + " " + truncate(cause.getMessage());
    }
    return null;
  }

  private static String truncate(String message) {
    if (message == null) {
      return "";
    }
    String singleLine = message.replace("\r", "\\n").replace("\n", "\\n");
    return singleLine.length() <= RPC_ERROR_MESSAGE_MAX_LENGTH
        ? singleLine
        : singleLine.substring(0, RPC_ERROR_MESSAGE_MAX_LENGTH);
  }

  private long elapsedMillis(long startNanos) {
    return TimeUnit.NANOSECONDS.toMillis(nanoClock.getAsLong() - startNanos);
  }

  public record PullOutcome(
      String agentId, boolean succeeded, String reason, long elapsedMs, int familyCount) {}
}
