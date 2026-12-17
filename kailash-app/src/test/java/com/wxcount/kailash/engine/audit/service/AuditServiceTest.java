/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.audit.service;

import com.wxcount.common.error.SystemErrorCode;
import com.wxcount.common.exception.InternalErrorException;
import com.wxcount.kailash.engine.audit.repository.AuditEventEntity;
import com.wxcount.kailash.engine.audit.repository.AuditEventRepository;
import com.wxcount.kailash.sdk.audit.AuditEventType;
import com.wxcount.kailash.sdk.audit.TriggerSource;
import jakarta.persistence.EntityManager;
import jakarta.persistence.EntityManagerFactory;
import jakarta.persistence.EntityTransaction;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.orm.jpa.EntityManagerHolder;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class AuditServiceTest {

  @Mock AuditEventRepository repository;

  @Mock EntityManagerFactory entityManagerFactory;

  @Test
  void record_successEvent_persistsAllFields() {
    AuditService service = new AuditService(repository, entityManagerFactory);

    service.record(
        AuditEventRecord.builder()
            .eventType(AuditEventType.ACQUIRE)
            .outcome(AuditEventRecord.OUTCOME_SUCCESS)
            .slotId("slot-1")
            .category("redis")
            .callerApp("qc-e2e")
            .callerRun("run-1")
            .operator("it-runner")
            .triggerSource(TriggerSource.API)
            .durationMs(150L)
            .resourceName("redis-db-1")
            .detailJson("{\"timeoutSeconds\":14400}")
            .build());

    ArgumentCaptor<AuditEventEntity> captor = ArgumentCaptor.forClass(AuditEventEntity.class);
    verify(repository).save(captor.capture());
    AuditEventEntity saved = captor.getValue();
    assertThat(saved.getEventType()).isEqualTo("ACQUIRE");
    assertThat(saved.getOutcome()).isEqualTo("SUCCESS");
    assertThat(saved.getSlotId()).isEqualTo("slot-1");
    assertThat(saved.getCategory()).isEqualTo("redis");
    assertThat(saved.getCallerApp()).isEqualTo("qc-e2e");
    assertThat(saved.getCallerRun()).isEqualTo("run-1");
    assertThat(saved.getOperator()).isEqualTo("it-runner");
    assertThat(saved.getTriggerSource()).isEqualTo("API");
    assertThat(saved.getDurationMs()).isEqualTo(150L);
    assertThat(saved.getResourceName()).isEqualTo("redis-db-1");
    assertThat(saved.getDetailJson()).isEqualTo("{\"timeoutSeconds\":14400}");
    assertThat(saved.getOccurredAt()).isNotNull();
  }

  @Test
  void record_failureEvent_persistsReason() {
    AuditService service = new AuditService(repository, entityManagerFactory);

    service.record(
        AuditEventRecord.builder()
            .eventType(AuditEventType.RELEASE)
            .outcome(AuditEventRecord.OUTCOME_FAILURE)
            .slotId("slot-1")
            .operator("root")
            .triggerSource(TriggerSource.SWEEPER)
            .failureReason("DEPROVISION_FAILED: connection refused")
            .slotLifetimeMs(3600000L)
            .build());

    ArgumentCaptor<AuditEventEntity> captor = ArgumentCaptor.forClass(AuditEventEntity.class);
    verify(repository).save(captor.capture());
    AuditEventEntity saved = captor.getValue();
    assertThat(saved.getEventType()).isEqualTo("RELEASE");
    assertThat(saved.getOutcome()).isEqualTo("FAILURE");
    assertThat(saved.getFailureReason()).contains("DEPROVISION_FAILED");
    assertThat(saved.getSlotLifetimeMs()).isEqualTo(3600000L);
    assertThat(saved.getTriggerSource()).isEqualTo("SWEEPER");
    assertThat(saved.getCategory()).isNull();
    assertThat(saved.getDurationMs()).isNull();
    assertThat(saved.getSnapshotId()).isNull();
    assertThat(saved.getOccurredAt()).isNotNull();
  }

  @Test
  void record_attributionColumns_persisted() {
    AuditService service = new AuditService(repository, entityManagerFactory);

    service.record(
        AuditEventRecord.builder()
            .eventType(AuditEventType.ACQUIRE)
            .outcome(AuditEventRecord.OUTCOME_SUCCESS)
            .slotId("slot-1")
            .operator("it-runner")
            .ownerUserId("u7")
            .tenantId("tenant-a")
            .agentId("agent-bob")
            .executionPool("TENANT")
            .triggerSource(TriggerSource.API)
            .build());

    ArgumentCaptor<AuditEventEntity> captor = ArgumentCaptor.forClass(AuditEventEntity.class);
    verify(repository).save(captor.capture());
    AuditEventEntity saved = captor.getValue();
    assertThat(saved.getOwnerUserId()).isEqualTo("u7");
    assertThat(saved.getTenantId()).isEqualTo("tenant-a");
    assertThat(saved.getAgentId()).isEqualTo("agent-bob");
    assertThat(saved.getExecutionPool()).isEqualTo("TENANT");
  }

  @Mock EntityManager entityManager;

  @Mock EntityTransaction transaction;

  @AfterEach
  void tearDownTransactionContext() {
    if (TransactionSynchronizationManager.isSynchronizationActive()) {
      TransactionSynchronizationManager.clearSynchronization();
    }
    TransactionSynchronizationManager.unbindResourceIfPossible(entityManagerFactory);
    ClientIpContext.clear();
  }

  private AuditEventRecord minimalRecord() {
    return AuditEventRecord.builder()
        .eventType(AuditEventType.ACQUIRE)
        .outcome(AuditEventRecord.OUTCOME_SUCCESS)
        .slotId("slot-1")
        .operator("it-runner")
        .triggerSource(TriggerSource.API)
        .build();
  }

  private void bindTransactionContext() {
    TransactionSynchronizationManager.initSynchronization();
    when(entityManager.getTransaction()).thenReturn(transaction);
    TransactionSynchronizationManager.bindResource(
        entityManagerFactory, new EntityManagerHolder(entityManager));
  }

  private void fireAfterCompletion() {
    fireAfterCompletion(TransactionSynchronization.STATUS_COMMITTED);
  }

  private void fireAfterCompletion(int status) {
    for (TransactionSynchronization sync :
        TransactionSynchronizationManager.getSynchronizations()) {
      sync.afterCompletion(status);
    }
  }

  @Test
  void record_inTransaction_persistsViaAfterCompletionLocalTransaction() {
    AuditService service = new AuditService(repository, entityManagerFactory);
    bindTransactionContext();

    service.record(minimalRecord());

    verify(repository, never()).save(any());

    fireAfterCompletion();
    ArgumentCaptor<AuditEventEntity> persisted = ArgumentCaptor.forClass(AuditEventEntity.class);
    verify(entityManager).persist(persisted.capture());

    assertThat(persisted.getValue().getEventType()).isEqualTo(AuditEventType.ACQUIRE.name());
    assertThat(persisted.getValue().getOperator()).isEqualTo("it-runner");
    assertThat(persisted.getValue().getSlotId()).isEqualTo("slot-1");
    verify(transaction).commit();
  }

  @Test
  void record_inTransaction_rolledBack_dropsEventWithoutPersisting() {
    AuditService service = new AuditService(repository, entityManagerFactory);
    TransactionSynchronizationManager.initSynchronization();
    TransactionSynchronizationManager.bindResource(
        entityManagerFactory, new EntityManagerHolder(entityManager));

    service.record(minimalRecord());

    fireAfterCompletion(TransactionSynchronization.STATUS_ROLLED_BACK);

    verify(repository, never()).save( any());
    verify(entityManager, never()).persist( any());

    verifyNoInteractions(entityManager, transaction);
  }

  @Test
  void afterCompletion_persistFails_rollsBackAndRethrows() {
    AuditService service = new AuditService(repository, entityManagerFactory);
    bindTransactionContext();
    doThrow(new IllegalStateException("db gone")).when(entityManager).persist(any());
    when(transaction.isActive()).thenReturn(true);

    service.record(minimalRecord());

    assertThatThrownBy(this::fireAfterCompletion).isInstanceOf(IllegalStateException.class);
    verify(transaction).rollback();
  }

  @Test
  void afterCompletion_commitFailsWithInactiveTx_skipsRollback() {
    AuditService service = new AuditService(repository, entityManagerFactory);
    bindTransactionContext();
    doThrow(new IllegalStateException("commit failed")).when(transaction).commit();
    when(transaction.isActive()).thenReturn(false);

    service.record(minimalRecord());

    assertThatThrownBy(this::fireAfterCompletion).isInstanceOf(IllegalStateException.class);
    verify(transaction, never()).rollback();
  }

  @Test
  void afterCompletion_withoutBoundEntityManager_failFast() {
    AuditService service = new AuditService(repository, entityManagerFactory);
    TransactionSynchronizationManager.initSynchronization();

    service.record(minimalRecord());

    assertThatThrownBy(this::fireAfterCompletion)
        .isInstanceOfSatisfying(
            InternalErrorException.class,
            e -> {
              assertThat(e.getErrorCode()).isEqualTo(SystemErrorCode.CONFIGURATION_ERROR);
              assertThat(e.getMessage()).contains("no EntityManager bound");
            });

    verify(repository, never()).save(any());

  }

  @Test
  void record_clientIp_explicitWinsOverContext() {
    AuditService service = new AuditService(repository, entityManagerFactory);
    ClientIpContext.set("9.9.9.9");

    service.record(
        AuditEventRecord.builder()
            .eventType(AuditEventType.ACQUIRE)
            .outcome(AuditEventRecord.OUTCOME_SUCCESS)
            .operator("it-runner")
            .triggerSource(TriggerSource.API)
            .clientIp("1.2.3.4")
            .build());

    ArgumentCaptor<AuditEventEntity> captor = ArgumentCaptor.forClass(AuditEventEntity.class);
    verify(repository).save(captor.capture());
    assertThat(captor.getValue().getClientIp()).isEqualTo("1.2.3.4");
  }

  @Test
  void record_clientIp_fallsBackToThreadLocalThenNull() {
    AuditService service = new AuditService(repository, entityManagerFactory);

    ClientIpContext.set("9.9.9.9");
    service.record(minimalRecord());
    ClientIpContext.clear();
    service.record(minimalRecord());

    ArgumentCaptor<AuditEventEntity> captor = ArgumentCaptor.forClass(AuditEventEntity.class);
    verify(repository, times(2)).save(captor.capture());
    List<AuditEventEntity> all = captor.getAllValues();
    assertThat(all).hasSize(2);
    assertThat(all.get(0).getClientIp()).isEqualTo("9.9.9.9");
    assertThat(all.get(1).getClientIp()).isNull();
  }
}
