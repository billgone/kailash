/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.audit.service;

import com.wxcount.common.error.SystemErrorCode;
import com.wxcount.common.exception.InternalErrorException;
import com.wxcount.kailash.engine.audit.repository.AuditEventEntity;
import com.wxcount.kailash.engine.audit.repository.AuditEventRepository;
import com.wxcount.kailash.engine.config.KailashMetaJson;
import jakarta.persistence.EntityManager;
import jakarta.persistence.EntityManagerFactory;
import jakarta.persistence.EntityTransaction;
import java.time.Instant;
import lombok.extern.slf4j.Slf4j;
import org.springframework.orm.jpa.EntityManagerHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

@Service
@Slf4j
public class AuditService {

  public static final int OPERATOR_MAX = 255;

  public static final int DETAIL_JSON_MAX = 65_536;

  private final AuditEventRepository repository;
  private final EntityManagerFactory entityManagerFactory;

  public AuditService(AuditEventRepository repository, EntityManagerFactory entityManagerFactory) {
    this.repository = repository;
    this.entityManagerFactory = entityManagerFactory;
  }

  public void record(AuditEventRecord record) {
    AuditEventEntity entity = toEntity(record);
    if (TransactionSynchronizationManager.isSynchronizationActive()) {
      TransactionSynchronizationManager.registerSynchronization(
          new TransactionSynchronization() {
            @Override
            public void afterCompletion(int status) {
              if (status != STATUS_COMMITTED) {

                if (log.isDebugEnabled()) {
                  log.debug(
                      "[audit] business transaction rolled back, dropping audit event, type={}",
                      entity.getEventType());
                }
                return;
              }
              persistInLocalTransaction(entity);
            }
          });
    } else {
      repository.save(entity);
    }
  }

  @SuppressWarnings("PMD.CloseResource")
  private void persistInLocalTransaction(AuditEventEntity entity) {
    EntityManagerHolder holder =
        (EntityManagerHolder) TransactionSynchronizationManager.getResource(entityManagerFactory);
    if (holder == null) {

      throw new InternalErrorException(
          SystemErrorCode.CONFIGURATION_ERROR,
          "no EntityManager bound to current thread while transaction synchronization is active");
    }
    EntityManager em = holder.getEntityManager();
    EntityTransaction tx = em.getTransaction();
    tx.begin();
    try {
      em.persist(entity);
      tx.commit();
    } catch (RuntimeException e) {
      if (tx.isActive()) {
        tx.rollback();
      }
      throw e;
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
