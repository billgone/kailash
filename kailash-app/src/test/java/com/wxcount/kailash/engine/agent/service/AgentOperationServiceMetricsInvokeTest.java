/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.agent.service;

import com.wxcount.ijsonrpc.JsonRpcResponse;
import com.wxcount.ijsonrpc.JsonRpcServer;
import com.wxcount.kailash.engine.agent.AgentOperationProperties;
import com.wxcount.kailash.engine.agent.dispatch.EmbeddedAgentProperties;
import com.wxcount.kailash.engine.agent.repository.OperationRepository;
import com.wxcount.kailash.engine.audit.repository.AuditEventRepository;
import com.wxcount.kailash.engine.audit.service.AuditService;
import com.wxcount.kailash.engine.observability.KailashMetrics;
import com.wxcount.kailash.engine.pool.PoolProperties;
import com.wxcount.kailash.engine.slot.repository.SlotRepository;
import com.wxcount.kailash.engine.slot.repository.SnapshotRepository;
import java.time.Duration;
import java.util.NoSuchElementException;
import java.util.concurrent.CompletableFuture;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;
import tools.jackson.databind.json.JsonMapper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class AgentOperationServiceMetricsInvokeTest {

  private static final String AGENT_A = "agent-a";
  private static final Duration TIMEOUT = Duration.ofSeconds(5);

  private final OperationRepository repository = mock(OperationRepository.class);
  private final SlotRepository slotRepository = mock(SlotRepository.class);
  private final SnapshotRepository snapshotRepository = mock(SnapshotRepository.class);
  private final AuditService auditService = mock(AuditService.class);
  private final AuditEventRepository auditEventRepository = mock(AuditEventRepository.class);
  private final JsonRpcServer jsonRpcServer = mock(JsonRpcServer.class);

  @Test
  void invokesWithoutJournalAndWithoutCorrelation() {
    CompletableFuture<JsonRpcResponse> future = new CompletableFuture<>();
    when(jsonRpcServer.invoke(AGENT_A, "agent.metricsSnapshot", null, TIMEOUT)).thenReturn(future);
    AgentOperationService service = newService();

    CompletableFuture<JsonRpcResponse> result =
        service.invokeAgentMetricsSnapshot(AGENT_A, TIMEOUT);

    assertThat(result).isSameAs(future);
    verify(jsonRpcServer).invoke(AGENT_A, "agent.metricsSnapshot", null, TIMEOUT);

    verify(jsonRpcServer, never())
        .invoke(anyString(), anyString(), any(), any(Duration.class), anyString());

    verifyNoInteractions(repository);
  }

  private AgentOperationService newService() {
    return new AgentOperationService(
        repository,
        slotRepository,
        snapshotRepository,
        new AgentOperationProperties(),
        new PoolProperties(),
        new EmbeddedAgentProperties(),
        JsonMapper.builder().build(),
        auditService,
        auditEventRepository,
        jsonRpcServer,
        mock(KailashMetrics.class),
        emptyProvider(),
        emptyProvider(),
        emptyProvider());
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
}
