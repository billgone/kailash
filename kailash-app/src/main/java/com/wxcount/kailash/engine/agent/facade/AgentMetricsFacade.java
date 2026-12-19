/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.agent.facade;

import com.wxcount.common.error.SystemErrorCode;
import com.wxcount.common.exception.BadRequestException;
import com.wxcount.common.exception.InternalErrorException;
import com.wxcount.kailash.engine.agent.AgentMetricsProperties;
import com.wxcount.kailash.engine.agent.dispatch.EmbeddedAgentProperties;
import com.wxcount.kailash.engine.agent.service.AgentMetricsForwardingService;
import com.wxcount.kailash.engine.agent.service.AgentMetricsForwardingService.PullOutcome;
import com.wxcount.kailash.engine.agent.service.AgentMetricsPullReason;
import com.wxcount.kailash.engine.agent.service.AgentMetricsPullTrigger;
import com.wxcount.kailash.engine.agent.service.AgentMetricsStore;
import com.wxcount.kailash.engine.auth.service.Authz;
import com.wxcount.kailash.sdk.api.AgentMetricsApi;
import com.wxcount.kailash.sdk.auth.AuthContext;
import com.wxcount.kailash.sdk.dto.AgentMetricsRefreshResponse;
import com.wxcount.kailash.sdk.dto.AgentMetricsRefreshResult;
import com.wxcount.kailash.sdk.error.KailashErrorCode;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Executor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Component;

@Slf4j
@Component
public class AgentMetricsFacade implements AgentMetricsApi {

  private static final String OUTCOME_SUCCESS = "success";

  private static final String OUTCOME_FAILED = "failed";

  private static final String OUTCOME_SKIPPED = "skipped";

  private static final Duration AWAIT_MARGIN = Duration.ofSeconds(1);

  private static final Duration FORGET_LOCK_MARGIN = Duration.ofSeconds(1);

  private final AgentMetricsForwardingService forwardingService;
  private final AgentMetricsStore store;
  private final EmbeddedAgentProperties embeddedProperties;
  private final AgentMetricsProperties properties;
  private final Executor executor;

  public AgentMetricsFacade(
      AgentMetricsForwardingService forwardingService,
      AgentMetricsStore store,
      EmbeddedAgentProperties embeddedProperties,
      AgentMetricsProperties properties,
      @Qualifier("agentMetricsPullExecutor") Executor executor) {
    this.forwardingService = forwardingService;
    this.store = store;
    this.embeddedProperties = embeddedProperties;
    this.properties = properties;
    this.executor = executor;
  }

  @Override
  public AgentMetricsRefreshResponse refresh(String agentId) {
    Authz.requireRoot(AuthContext.get(), "agent metrics refresh requires ROOT");
    if (agentId != null && agentId.isBlank()) {
      throw new BadRequestException(KailashErrorCode.INVALID_ARGUMENT, "agentId must not be blank");
    }
    List<AgentMetricsRefreshResult> results =
        agentId == null ? refreshAllConnected() : List.of(refreshOne(agentId));
    List<AgentMetricsRefreshResult> sorted =
        results.stream().sorted(Comparator.comparing(AgentMetricsRefreshResult::agentId)).toList();
    int succeeded = 0;
    int failed = 0;
    int skipped = 0;
    for (AgentMetricsRefreshResult result : sorted) {
      if (OUTCOME_SUCCESS.equals(result.outcome())) {
        succeeded++;
      } else if (OUTCOME_FAILED.equals(result.outcome())) {
        failed++;
      } else {
        skipped++;
      }
    }
    return new AgentMetricsRefreshResponse(succeeded, failed, skipped, sorted);
  }

  private record PendingPull(String agentId, CompletableFuture<PullOutcome> future) {}

  private List<AgentMetricsRefreshResult> refreshAllConnected() {
    String embeddedId = embeddedProperties.getEmbeddedId();
    List<String> targets =
        store.connectedAgentIds().stream().filter(id -> !embeddedId.equals(id)).toList();
    long maxWaitMillis = properties.getPullTimeout().multipliedBy(2).plus(AWAIT_MARGIN).toMillis();
    List<PendingPull> pending = new ArrayList<>(targets.size());
    for (String target : targets) {
      CompletableFuture<PullOutcome> future = new CompletableFuture<>();
      executor.execute(
          () -> {
            try {
              future.complete(
                  forwardingService.pullWaiting(target, AgentMetricsPullTrigger.MANUAL));
            } catch (RuntimeException exception) {

              future.completeExceptionally(exception);
            }
          });
      pending.add(new PendingPull(target, future));
    }
    List<AgentMetricsRefreshResult> results = new ArrayList<>(pending.size());
    for (PendingPull row : pending) {
      results.add(toResult(await(row.agentId(), row.future(), maxWaitMillis)));
    }
    return results;
  }

  private static PullOutcome await(
      String agentId, CompletableFuture<PullOutcome> future, long maxWaitMillis) {
    try {
      return future.get(maxWaitMillis, TimeUnit.MILLISECONDS);
    } catch (TimeoutException exception) {
      return new PullOutcome(
          agentId, false, AgentMetricsPullReason.TIMEOUT.wireName(), maxWaitMillis, 0);
    } catch (InterruptedException exception) {
      Thread.currentThread().interrupt();
      return new PullOutcome(agentId, false, AgentMetricsPullReason.TIMEOUT.wireName(), 0, 0);
    } catch (ExecutionException exception) {
      return new PullOutcome(agentId, false, AgentMetricsPullReason.AGENT_ERROR.wireName(), 0, 0);
    }
  }

  private AgentMetricsRefreshResult refreshOne(String agentId) {
    if (embeddedProperties.getEmbeddedId().equals(agentId)) {
      return new AgentMetricsRefreshResult(
          agentId, OUTCOME_SKIPPED, 0L, null, AgentMetricsPullReason.EMBEDDED_AGENT.wireName());
    }
    if (!store.isConnected(agentId)) {
      return new AgentMetricsRefreshResult(
          agentId, OUTCOME_FAILED, 0L, null, AgentMetricsPullReason.NOT_CONNECTED.wireName());
    }
    return toResult(forwardingService.pullWaiting(agentId, AgentMetricsPullTrigger.MANUAL));
  }

  private static AgentMetricsRefreshResult toResult(PullOutcome outcome) {
    return new AgentMetricsRefreshResult(
        outcome.agentId(),
        outcome.succeeded() ? OUTCOME_SUCCESS : OUTCOME_FAILED,
        outcome.elapsedMs(),
        outcome.succeeded() ? outcome.familyCount() : null,
        outcome.reason());
  }

  public void onAgentRegistered(String agentId) {
    forwardingService.onRegistered(agentId);
  }

  public void onAgentDisconnected(String agentId) {
    forwardingService.onDisconnected(agentId);
  }

  public void pullAllConnected() {
    forwardingService.pullAllConnected();
  }

  public void forget(String agentId) {
    if (!store.exists(agentId)) {
      return;
    }
    Duration waitWindow = properties.getPullTimeout().multipliedBy(2).plus(FORGET_LOCK_MARGIN);
    try (AgentMetricsStore.PullLock ignored = store.lock(agentId, waitWindow)) {
      if (ignored == null) {
        log.error(
            "[agent-metrics] forget gave up waiting for the pull lock within {}ms, agentId={},"
                + " agent metrics state was NOT removed; retry the deletion later",
            waitWindow.toMillis(),
            agentId);
        throw new InternalErrorException(
            SystemErrorCode.ILLEGAL_STATE,
            "agent metrics forget for "
                + agentId
                + ": pull lock could not be acquired within the wait window; agent metrics state"
                + " was NOT removed; retry the deletion later");
      }
      forwardingService.forget(agentId);
    } catch (InterruptedException exception) {
      Thread.currentThread().interrupt();
      log.error(
          "[agent-metrics] forget interrupted while waiting for the pull lock, agentId={},"
              + " agent metrics state was NOT removed; retry the deletion later",
          agentId);
      throw new InternalErrorException(
          SystemErrorCode.ILLEGAL_STATE,
          "agent metrics forget for "
              + agentId
              + ": interrupted while waiting for the pull lock; agent metrics state was NOT"
              + " removed; retry the deletion later");
    }
  }
}
