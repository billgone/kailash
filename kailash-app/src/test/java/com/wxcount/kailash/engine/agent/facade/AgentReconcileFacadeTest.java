/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.agent.facade;

import com.wxcount.common.exception.InternalErrorException;
import com.wxcount.ijsonrpc.JsonRpcResponse;
import com.wxcount.ijsonrpc.JsonRpcServer;
import com.wxcount.kailash.agentcore.contract.AgentMessages;
import com.wxcount.kailash.engine.agent.AgentOperationProperties;
import com.wxcount.kailash.engine.agent.dispatch.EmbeddedAgentProperties;
import com.wxcount.kailash.engine.agent.repository.OperationEntity;
import com.wxcount.kailash.engine.agent.repository.OperationEntity.OperationStatus;
import com.wxcount.kailash.engine.agent.repository.OperationEntity.OperationType;
import com.wxcount.kailash.engine.agent.repository.OperationRepository;
import com.wxcount.kailash.engine.agent.service.AgentOperationService;
import com.wxcount.kailash.engine.audit.repository.AuditEventRepository;
import com.wxcount.kailash.engine.audit.service.AuditService;
import com.wxcount.kailash.engine.observability.KailashMetrics;
import com.wxcount.kailash.engine.pool.PoolProperties;
import com.wxcount.kailash.engine.slot.repository.SlotRepository;
import com.wxcount.kailash.engine.slot.repository.SnapshotRepository;
import com.wxcount.kailash.sdk.error.KailashErrorCode;
import java.time.Instant;
import java.util.List;
import java.util.NoSuchElementException;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;
import org.springframework.beans.factory.ObjectProvider;
import tools.jackson.databind.json.JsonMapper;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.same;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class AgentReconcileFacadeTest {

  private static final String AGENT_A = "agent-a";
  private static final JsonMapper JSON = JsonMapper.builder().build();

  private AgentOperationService operationService;
  private ExecutorService directExecutor;
  private AgentReconcileFacade facade;

  @BeforeEach
  void setUp() {
    operationService = mock(AgentOperationService.class);
    directExecutor = Executors.newSingleThreadExecutor();
    facade = new AgentReconcileFacade(operationService, directExecutor);
  }

  @AfterEach
  void stopExecutor() throws InterruptedException {
    facade.destroy();
    directExecutor.shutdownNow();
    directExecutor.awaitTermination(5, TimeUnit.SECONDS);
  }

  @Test
  void lateResultRoutesToRecordLateResult() {
    JsonRpcResponse response = JsonRpcResponse.success(7, JSON.readTree("{\"k\":\"v\"}"));

    facade.onLateResult(AGENT_A, "op-late-1", response);

    verify(operationService).recordLateResult(eq(AGENT_A), eq("op-late-1"), same(response));
  }

  @Test
  void lateResultWithoutCorrelationIsDropped() {
    JsonRpcResponse response = JsonRpcResponse.success(7, null);

    facade.onLateResult(AGENT_A, null, response);

    verifyNoInteractions(operationService);
  }

  @Test
  void lateResultSwallowsBusinessFailureFromRecording() {
    doThrow(
            new InternalErrorException(
                KailashErrorCode.INTERNAL_ERROR, "FAILED rpc error.data must be an object"))
        .when(operationService)
        .recordLateResult(anyString(), anyString(), any(JsonRpcResponse.class));

    assertThatCode(
            () -> facade.onLateResult(AGENT_A, "op-late-2", JsonRpcResponse.success(7, null)))
        .doesNotThrowAnyException();
  }

  @Test
  void onReconnectTriggersReconcileOpsThenSnapshotPush() {
    facade.reconcileOnReconnect(AGENT_A);
    awaitDirectExecutor();

    InOrder sequenced = inOrder(operationService);
    sequenced.verify(operationService).reconcileWithAgent(AGENT_A);
    sequenced.verify(operationService).pushSnapshotRefs(AGENT_A);
  }

  @Test
  void onReconnectKeepsSnapshotPushWhenReconcileFails() {
    doThrow(new InternalErrorException(KailashErrorCode.INTERNAL_ERROR, "test boom"))
        .when(operationService)
        .reconcileWithAgent(AGENT_A);

    assertThatCode(() -> facade.reconcileOnReconnect(AGENT_A)).doesNotThrowAnyException();
    awaitDirectExecutor();

    verify(operationService).pushSnapshotRefs(AGENT_A);
  }

  @Test
  void resultAckSentAfterJournalCommitThroughLateResultRoute() {
    JsonRpcServer jsonRpcServer = mock(JsonRpcServer.class);
    OperationEntity cancelled = cancelledOperation();
    OperationRepository repository = inMemoryRepository(cancelled);
    AgentOperationService realService =
        new AgentOperationService(
            repository,
            mock(SlotRepository.class),
            mock(SnapshotRepository.class),
            new AgentOperationProperties(),
            new PoolProperties(),
            new EmbeddedAgentProperties(),
            JSON,
            mock(AuditService.class),
            mock(AuditEventRepository.class),
            jsonRpcServer,
            mock(KailashMetrics.class),
            emptyProvider(),
            emptyProvider(),
            emptyProvider());
    AgentReconcileFacade lateResultFacade = new AgentReconcileFacade(realService, directExecutor);

    lateResultFacade.onLateResult(
        AGENT_A,
        cancelled.getId(),
        JsonRpcResponse.success(9, JSON.readTree("{\"resourceName\":\"kg-late\"}")));

    verify(jsonRpcServer).sendResultAck(AGENT_A, cancelled.getId());
  }

  @Test
  void agentResultsRouteToApplyAgentResults() {
    List<AgentMessages.OpReport> reports =
        List.of(new AgentMessages.OpReport("op-r1", "completed", "SUCCEEDED", "{\"done\":true}"));

    facade.applyAgentResults(AGENT_A, reports);

    verify(operationService).applyAgentResults(eq(AGENT_A), same(reports));
  }

  @Test
  void snapshotPushSkippedByBusyGateIsRetriedUntilAccepted() throws Exception {
    when(operationService.pushSnapshotRefs(AGENT_A))
        .thenReturn(CompletableFuture.completedFuture(false))
        .thenReturn(CompletableFuture.completedFuture(false))
        .thenReturn(CompletableFuture.completedFuture(true));

    facade.reconcileOnReconnect(AGENT_A);
    awaitDirectExecutor();
    verify(operationService, times(1)).pushSnapshotRefs(AGENT_A);

    facade.retryPendingSnapshotPushesOnce();
    facade.retryPendingSnapshotPushesOnce();
    verify(operationService, times(3)).pushSnapshotRefs(AGENT_A);

    facade.retryPendingSnapshotPushesOnce();
    verify(operationService, times(3)).pushSnapshotRefs(AGENT_A);
  }

  @Test
  void snapshotPushAcceptedDoesNotEnterRetrySet() throws Exception {
    when(operationService.pushSnapshotRefs(AGENT_A))
        .thenReturn(CompletableFuture.completedFuture(true));

    facade.reconcileOnReconnect(AGENT_A);
    awaitDirectExecutor();

    facade.retryPendingSnapshotPushesOnce();
    verify(operationService, times(1)).pushSnapshotRefs(AGENT_A);
  }

  @Test
  void snapshotPushInvokeFailureDoesNotEnterRetrySet() throws Exception {
    when(operationService.pushSnapshotRefs(AGENT_A))
        .thenReturn(CompletableFuture.failedFuture(new IllegalStateException("offline")));

    facade.reconcileOnReconnect(AGENT_A);
    awaitDirectExecutor();

    facade.retryPendingSnapshotPushesOnce();
    verify(operationService, times(1)).pushSnapshotRefs(AGENT_A);
  }

  @Test
  void snapshotPushRetryRoundSurvivesPerAgentFailure() throws Exception {
    when(operationService.pushSnapshotRefs("agent-x"))
        .thenReturn(CompletableFuture.completedFuture(false));
    when(operationService.pushSnapshotRefs("agent-y"))
        .thenReturn(CompletableFuture.completedFuture(false))
        .thenThrow(new IllegalStateException("db down"))
        .thenReturn(CompletableFuture.completedFuture(true));

    facade.reconcileOnReconnect("agent-x");
    facade.reconcileOnReconnect("agent-y");
    awaitDirectExecutor();

    assertThatCode(() -> facade.retryPendingSnapshotPushesOnce()).doesNotThrowAnyException();
    facade.retryPendingSnapshotPushesOnce();

    verify(operationService, times(3)).pushSnapshotRefs("agent-y");
  }

  private void awaitDirectExecutor() {

    try {
      directExecutor.submit(() -> {}).get();
    } catch (Exception e) {
      throw new IllegalStateException("sentinel await failed", e);
    }
  }

  private static OperationEntity cancelledOperation() {
    OperationEntity operation = new OperationEntity();
    operation.setId("op-late-cancelled");
    operation.setSlotId("slot-1");
    operation.setOp(OperationType.ACQUIRE);
    operation.setAgentId(AGENT_A);
    operation.setInstanceName("pg-a");
    operation.setPayload("{\"category\":\"postgresql\"}");
    operation.setStatus(OperationStatus.CANCELLED);
    operation.setCreatedAt(Instant.now());
    return operation;
  }

  private static <T> ObjectProvider<T> emptyProvider() {
    return new ObjectProvider<>() {
      @Override
      public T getObject() {
        throw new NoSuchElementException("no embedded host in unit tests");
      }

      @Override
      public T getIfAvailable() {
        return null;
      }
    };
  }

  private static OperationRepository inMemoryRepository(OperationEntity operation) {
    OperationRepository repository = mock(OperationRepository.class);
    when(repository.findById(operation.getId())).thenReturn(Optional.of(operation));
    when(repository.recordCancelledResult(eq(operation.getId()), anyString())).thenReturn(1);
    return repository;
  }
}
