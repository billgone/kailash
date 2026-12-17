/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.agent.facade;

import com.wxcount.common.exception.BaseException;
import com.wxcount.ijsonrpc.JsonRpcResponse;
import com.wxcount.kailash.agentcore.contract.AgentMessages;
import com.wxcount.kailash.engine.agent.service.AgentOperationService;
import java.time.Duration;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.DisposableBean;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

@Slf4j
@Component
public class AgentReconcileFacade implements DisposableBean {

  static final Duration SNAPSHOT_PUSH_RETRY_INTERVAL = Duration.ofSeconds(30);

  private final AgentOperationService operationService;
  private final ExecutorService reconcileExecutor;
  private final ScheduledExecutorService snapshotPushRetryScheduler;

  private final Set<String> pendingSnapshotPush = ConcurrentHashMap.newKeySet();

  @Autowired
  public AgentReconcileFacade(AgentOperationService operationService) {
    this(operationService, defaultExecutor(), defaultRetryScheduler());
  }

  AgentReconcileFacade(AgentOperationService operationService, ExecutorService executor) {
    this(operationService, executor, defaultRetryScheduler());
  }

  AgentReconcileFacade(
      AgentOperationService operationService,
      ExecutorService executor,
      ScheduledExecutorService retryScheduler) {
    this.operationService = operationService;
    this.reconcileExecutor = executor;
    this.snapshotPushRetryScheduler = retryScheduler;
    snapshotPushRetryScheduler.scheduleWithFixedDelay(
        this::retryPendingSnapshotPushesOnce,
        SNAPSHOT_PUSH_RETRY_INTERVAL.toMillis(),
        SNAPSHOT_PUSH_RETRY_INTERVAL.toMillis(),
        TimeUnit.MILLISECONDS);
  }

  private static ExecutorService defaultExecutor() {
    AtomicInteger seq = new AtomicInteger();
    return Executors.newCachedThreadPool(
        runnable -> {
          Thread thread = new Thread(runnable, "agent-reconcile-" + seq.incrementAndGet());
          thread.setDaemon(true);
          return thread;
        });
  }

  private static ScheduledExecutorService defaultRetryScheduler() {
    return Executors.newSingleThreadScheduledExecutor(
        runnable -> {
          Thread thread = new Thread(runnable, "agent-snapshot-retry");
          thread.setDaemon(true);
          return thread;
        });
  }

  public void reconcileOnReconnect(String agentId) {
    reconcileExecutor.execute(
        () -> {
          log.info("[agent-reconcile] reconnect reconcile triggered, agentId={}", agentId);
          try {
            operationService.reconcileWithAgent(agentId);
          } catch (Exception e) {
            log.warn("[agent-reconcile] reconnect ops reconcile failed, agentId={}", agentId, e);
          }
          try {
            CompletableFuture<Boolean> pushed = operationService.pushSnapshotRefs(agentId);
            pushed.whenComplete(
                (accepted, error) -> markSnapshotPushOutcome(agentId, accepted, error));
          } catch (Exception e) {
            log.warn(
                "[agent-reconcile] reconnect snapshot refs push failed, agentId={}", agentId, e);
          }
        });
  }

  private void markSnapshotPushOutcome(String agentId, Boolean accepted, Throwable error) {
    if (error != null) {
      if (log.isDebugEnabled()) {
        log.debug(
            "[agent-reconcile] snapshot refs push not delivered, agentId={}, kept/next trigger",
            agentId,
            error);
      }
      return;
    }
    if (accepted) {
      pendingSnapshotPush.remove(agentId);
      return;
    }
    pendingSnapshotPush.add(agentId);
    log.info(
        "[agent-reconcile] snapshot refs push skipped by busy gate, queued for retry, agentId={},"
            + " retryInterval={}",
        agentId,
        SNAPSHOT_PUSH_RETRY_INTERVAL);
  }

  final void retryPendingSnapshotPushesOnce() {
    if (pendingSnapshotPush.isEmpty()) {
      return;
    }
    for (String agentId : Set.copyOf(pendingSnapshotPush)) {
      try {
        operationService
            .pushSnapshotRefs(agentId)
            .whenComplete((accepted, error) -> markSnapshotPushOutcome(agentId, accepted, error));
      } catch (Exception e) {
        log.warn(
            "[agent-reconcile] snapshot refs retry push failed, agentId={}, kept for next round",
            agentId,
            e);
      }
    }
  }

  public void onLateResult(String agentId, String correlation, JsonRpcResponse response) {
    if (correlation == null) {
      log.warn(
          "[agent-reconcile] late result without correlation dropped (duplicate or superseded"
              + " session), agentId={}, rpcId={}",
          agentId,
          response.id());
      return;
    }
    try {
      operationService.recordLateResult(agentId, correlation, response);
    } catch (BaseException | UnsupportedOperationException e) {

      log.warn(
          "[agent-reconcile] late result recording failed, agentId={}, operationId={}",
          agentId,
          correlation,
          e);
    }
  }

  public void applyAgentResults(String agentId, List<AgentMessages.OpReport> reports) {
    operationService.applyAgentResults(agentId, reports);
  }

  @Override
  public void destroy() {
    reconcileExecutor.shutdownNow();
    snapshotPushRetryScheduler.shutdownNow();
  }
}
