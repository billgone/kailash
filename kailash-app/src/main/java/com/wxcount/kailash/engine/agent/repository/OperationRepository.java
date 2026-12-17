/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.agent.repository;

import com.wxcount.kailash.engine.agent.repository.OperationEntity.OperationStatus;
import com.wxcount.kailash.engine.agent.repository.OperationEntity.OperationType;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import org.springframework.data.domain.Limit;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface OperationRepository
    extends JpaRepository<OperationEntity, String>, OperationRepositoryCustom {

  long countByAgentIdAndStatusIn(String agentId, Collection<OperationStatus> statuses);

  List<OperationEntity> findByAgentIdAndStatusIn(
      String agentId, Collection<OperationStatus> statuses);

  List<OperationEntity> findBySlotIdAndOpAndStatusIn(
      String slotId, OperationType op, Collection<OperationStatus> statuses);

  List<OperationEntity> findByOpAndStatusAndCreatedAtBefore(
      OperationType op, OperationStatus status, Instant cutoff);

  List<OperationEntity> findByStatusInAndCreatedAtBefore(
      Collection<OperationStatus> statuses, Instant cutoff);

  List<OperationEntity> findByStatusInAndFinishedAtBefore(
      Collection<OperationStatus> statuses, Instant cutoff, Limit limit);

  @Modifying(clearAutomatically = true, flushAutomatically = true)
  @Query("delete from OperationEntity o where o.id in :ids")
  int deleteByIdIn(@Param("ids") Collection<String> ids);
}
