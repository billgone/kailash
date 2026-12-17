/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.agent.facade;

import com.wxcount.kailash.engine.agent.AgentOperationProperties;
import com.wxcount.kailash.engine.agent.repository.OperationEntity;
import com.wxcount.kailash.engine.agent.service.AgentOperationService;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.same;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class AgentOperationFacadeTest {

  private static final Instant NOW = Instant.parse("2026-01-02T00:00:00Z");

  @Test
  void sweepRetentionConvergesThenDeletesWithinRetentionWindow() {
    AgentOperationService service = mock(AgentOperationService.class);
    AgentOperationProperties properties = new AgentOperationProperties();
    properties.setOperationRetention(Duration.ofHours(24));
    AgentOperationFacade facade = new AgentOperationFacade(service, properties);
    OperationEntity expired = new OperationEntity();
    expired.setId("op-expired");
    List<OperationEntity> batch = List.of(expired);
    when(service.findExpiredTerminalBatch(any(), any(Instant.class), anyInt())).thenReturn(batch);
    when(service.deleteExpiredTerminalRows(anyCollection())).thenReturn(1);

    int deleted = facade.sweepRetention(NOW);

    assertThat(deleted).isEqualTo(1);
    InOrder sequenced = inOrder(service);
    sequenced.verify(service).flagStaleCompensations(NOW);
    sequenced
        .verify(service)
        .findExpiredTerminalBatch(
            any(),
            eq(NOW.minus(Duration.ofHours(24))),
            eq(AgentOperationFacade.RETENTION_BATCH_LIMIT));
    sequenced.verify(service).deleteExpiredTerminalRows(List.of("op-expired"));
  }

  @Test
  void sweepStuckAlertsDelegatesWithSameInstant() {
    AgentOperationService service = mock(AgentOperationService.class);
    AgentOperationFacade facade = new AgentOperationFacade(service, new AgentOperationProperties());
    when(service.alertStuckUnresolvedOperations(NOW)).thenReturn(3);

    int alerted = facade.sweepStuckAlerts(NOW);

    assertThat(alerted).isEqualTo(3);
    verify(service).alertStuckUnresolvedOperations(same(NOW));
  }
}
