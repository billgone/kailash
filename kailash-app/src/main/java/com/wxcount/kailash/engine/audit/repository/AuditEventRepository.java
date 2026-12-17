/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.audit.repository;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Modifying;

public interface AuditEventRepository
    extends JpaRepository<AuditEventEntity, Long>, JpaSpecificationExecutor<AuditEventEntity> {

  List<AuditEventEntity> findBySlotIdOrderByOccurredAtAscIdAsc(String slotId);

  boolean existsBySlotIdAndEventTypeAndOwnerUserIdAndOutcome(
      String slotId, String eventType, String ownerUserId, String outcome);

  boolean existsBySlotIdAndEventTypeAndOperatorAndOutcomeAndOwnerUserIdIsNull(
      String slotId, String eventType, String operator, String outcome);

  Optional<AuditEventEntity>
      findFirstBySlotIdAndEventTypeAndTriggerSourceAndOutcomeOrderByOccurredAtDesc(
          String slotId, String eventType, String triggerSource, String outcome);

  boolean existsByEventTypeAndResourceNameAndOccurredAtAfter(
      String eventType, String resourceName, Instant after);

  @Modifying
  long deleteByOccurredAtLessThan(Instant cutoff);

  @Modifying
  long deleteByOccurredAtLessThanAndEventTypeNotIn(
      Instant cutoff, java.util.Collection<String> exemptTypes);
}
