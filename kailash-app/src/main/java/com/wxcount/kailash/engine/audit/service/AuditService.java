/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.audit.service;

import com.wxcount.kailash.engine.audit.repository.AuditEventEntity;
import com.wxcount.kailash.engine.audit.repository.AuditEventRepository;
import com.wxcount.kailash.engine.config.KailashMetaJson;
import jakarta.persistence.EntityManager;
import java.time.Instant;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionSynchronizationManager;

@Service
public class AuditService {

  public static final int OPERATOR_MAX = 255;

  public static final int DETAIL_JSON_MAX = 65_536;

  private final AuditEventRepository repository;

  private final EntityManager entityManager;

  public AuditService(AuditEventRepository repository, EntityManager entityManager) {
    this.repository = repository;
    this.entityManager = entityManager;
  }

  public void record(AuditEventRecord record) {
    AuditEventEntity entity = toEntity(record);
    if (TransactionSynchronizationManager.isSynchronizationActive()) {

      entityManager.persist(entity);
    } else {
      repository.save(entity);
    }
  }

  private AuditEventEntity toEntity(AuditEventRecord record) {
    AuditEventEntity entity = new AuditEventEntity();
    entity.setEventType(record.eventType().name());
    entity.setOccurredAt(Instant.now());
    entity.setOutcome(record.outcome());
    entity.setSlotId(record.slotId());
    entity.setCategory(record.category());
    entity.setCallerApp(record.callerApp());
    entity.setCallerRun(record.callerRun());
    entity.setOperator(abbreviate(record.operator(), OPERATOR_MAX));

    entity.setOwnerUserId(record.ownerUserId());
    entity.setTenantId(record.tenantId());
    entity.setAgentId(record.agentId());
    entity.setExecutionPool(record.executionPool());
    entity.setTriggerSource(record.triggerSource().name());
    entity.setFailureReason(record.failureReason());
    entity.setDurationMs(record.durationMs());
    entity.setResourceName(record.resourceName());
    entity.setSnapshotId(record.snapshotId());
    entity.setSlotLifetimeMs(record.slotLifetimeMs());
    entity.setDetailJson(abbreviateDetailJson(record.detailJson()));

    entity.setClientIp(record.clientIp() != null ? record.clientIp() : ClientIpContext.get());
    return entity;
  }

  private static String abbreviate(String value, int maxLen) {
    if (value == null || value.length() <= maxLen) {
      return value;
    }
    return value.substring(0, maxLen);
  }

  private static String abbreviateDetailJson(String value) {
    if (value == null || value.length() <= DETAIL_JSON_MAX) {
      return value;
    }
    tools.jackson.databind.node.ObjectNode summary = KailashMetaJson.mapper().createObjectNode();
    summary.put("_truncated", true);
    summary.put("originalLength", value.length());
    summary.put("preview", value.substring(0, DETAIL_JSON_MAX / 4));
    return KailashMetaJson.mapper().writeValueAsString(summary);
  }
}
