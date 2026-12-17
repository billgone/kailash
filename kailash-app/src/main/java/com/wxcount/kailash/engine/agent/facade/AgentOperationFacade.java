/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.agent.facade;

import com.wxcount.kailash.engine.agent.AgentOperationProperties;
import com.wxcount.kailash.engine.agent.repository.OperationEntity;
import com.wxcount.kailash.engine.agent.service.AgentOperationService;
import java.time.Instant;
import java.util.List;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

@Component
@Slf4j
public class AgentOperationFacade {

  public static final int RETENTION_BATCH_LIMIT = 1000;

  private static final List<OperationEntity.OperationStatus> TERMINAL_STATUSES =
      List.of(
          OperationEntity.OperationStatus.SUCCEEDED,
          OperationEntity.OperationStatus.FAILED,
          OperationEntity.OperationStatus.CANCELLED);

  private final AgentOperationService agentOperationService;
  private final AgentOperationProperties properties;

  public AgentOperationFacade(
      AgentOperationService agentOperationService, AgentOperationProperties properties) {
    this.agentOperationService = agentOperationService;
    this.properties = properties;
  }

  @Transactional
  public int sweepRetention(Instant now) {
    agentOperationService.flagStaleCompensations(now);
    Instant cutoff = now.minus(properties.getOperationRetention());
    List<OperationEntity> batch =
        agentOperationService.findExpiredTerminalBatch(
            TERMINAL_STATUSES, cutoff, RETENTION_BATCH_LIMIT);
    return agentOperationService.deleteExpiredTerminalRows(
        batch.stream().map(OperationEntity::getId).toList());
  }

  public int sweepStuckAlerts(Instant now) {
    return agentOperationService.alertStuckUnresolvedOperations(now);
  }
}
