/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.slot.facade;

import com.wxcount.common.exception.ConflictException;
import com.wxcount.common.exception.InternalErrorException;
import com.wxcount.kailash.engine.observability.KailashMetrics;
import com.wxcount.kailash.engine.slot.service.CredentialGroupService;
import com.wxcount.kailash.sdk.auth.AuthContext;
import com.wxcount.kailash.sdk.auth.UserRole;
import com.wxcount.kailash.sdk.error.KailashErrorCode;
import com.wxcount.kailash.sdk.error.SlotErrorCode;
import com.wxcount.kailash.sdk.slot.CredentialGroupJoinDecision;
import com.wxcount.kailash.sdk.slot.CredentialGroupJoinResult;
import com.wxcount.kailash.sdk.slot.CredentialGroupLeaveResult;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.aop.framework.ProxyFactory;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.TransactionSystemException;
import org.springframework.transaction.annotation.AnnotationTransactionAttributeSource;
import org.springframework.transaction.interceptor.TransactionInterceptor;
import org.springframework.transaction.support.AbstractPlatformTransactionManager;
import org.springframework.transaction.support.DefaultTransactionStatus;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

class CredentialGroupFacadeTest {

  private static final AuthContext.CurrentUser PRINCIPAL =
      new AuthContext.CurrentUser("agent", "agent", UserRole.AGENT, null);
  private CredentialGroupService service;
  private KailashMetrics metrics;
  private CredentialGroupFacade facade;

  @BeforeEach
  void setUp() {
    service = mock(CredentialGroupService.class);
    metrics = mock(KailashMetrics.class);
    facade = new CredentialGroupFacade(service, metrics);
  }

  @Test
  void embeddedAndRemoteOperationsEachRecordExactlyOnce() {
    when(service.join(any(), anyLong(), anyString(), anyString()))
        .thenReturn(
            new CredentialGroupJoinResult(
                CredentialGroupJoinDecision.CREATE, "user", "pw", null, List.of()));
    when(service.leave(any(), anyLong(), anyString(), anyBoolean()))
        .thenReturn(new CredentialGroupLeaveResult(false, List.of()));

    facade.join(1L, "slot-a", "pw");
    facade.join(PRINCIPAL, 1L, "slot-b", "pw");
    facade.confirm(1L, "slot-a", "pw", null);
    facade.confirm(PRINCIPAL, 1L, "slot-a", "pw", null);
    facade.leave(1L, "slot-a", true);
    facade.leave(PRINCIPAL, 1L, "slot-b", true);

    verify(metrics, times(2)).recordCredentialGroupOperation(eq("join"), eq("success"), anyLong());
    verify(metrics, times(2))
        .recordCredentialGroupOperation(eq("confirm"), eq("success"), anyLong());
    verify(metrics, times(2)).recordCredentialGroupOperation(eq("leave"), eq("success"), anyLong());
    verifyNoMoreInteractions(metrics);
  }

  @Test
  void joinInProgressHasDedicatedOutcome() {
    when(service.join(any(), anyLong(), anyString(), anyString()))
        .thenReturn(
            new CredentialGroupJoinResult(
                CredentialGroupJoinDecision.IN_PROGRESS, "user", null, null, List.of()));

    facade.join(1L, "slot-a", "pw");

    verify(metrics).recordCredentialGroupOperation(eq("join"), eq("in_progress"), anyLong());
  }

  @Test
  void businessAndInternalFailuresHaveDistinctOutcomes() {
    ConflictException conflict = new ConflictException(SlotErrorCode.SLOT_TRANSITIONAL, "busy");
    InternalErrorException internal =
        new InternalErrorException(KailashErrorCode.INTERNAL_ERROR, "x");
    when(service.join(any(), anyLong(), anyString(), anyString())).thenThrow(conflict);
    doThrow(internal).when(service).confirm(any(), anyLong(), anyString(), anyString(), any());

    assertThatThrownBy(() -> facade.join(1L, "slot-a", "pw")).isSameAs(conflict);
    assertThatThrownBy(() -> facade.confirm(1L, "slot-a", "pw", null)).isSameAs(internal);

    verify(metrics).recordCredentialGroupOperation(eq("join"), eq("business_rejection"), anyLong());
    verify(metrics).recordCredentialGroupOperation(eq("confirm"), eq("internal_error"), anyLong());
  }

  @Test
  void commitFailureRecordsInternalErrorInsteadOfSuccess() {
    when(service.join(any(), anyLong(), anyString(), anyString()))
        .thenReturn(
            new CredentialGroupJoinResult(
                CredentialGroupJoinDecision.CREATE, "user", "pw", null, List.of()));
    AbstractPlatformTransactionManager transactionManager =
        new AbstractPlatformTransactionManager() {
          @Override
          protected Object doGetTransaction() {
            return new Object();
          }

          @Override
          protected void doBegin(Object transaction, TransactionDefinition definition) {}

          @Override
          protected void doCommit(DefaultTransactionStatus status) {
            throw new TransactionSystemException("commit failed");
          }

          @Override
          protected void doRollback(DefaultTransactionStatus status) {}
        };
    TransactionInterceptor interceptor = new TransactionInterceptor();
    interceptor.setTransactionManager(transactionManager);
    interceptor.setTransactionAttributeSource(new AnnotationTransactionAttributeSource());
    ProxyFactory proxyFactory = new ProxyFactory(facade);
    proxyFactory.setProxyTargetClass(true);
    proxyFactory.addAdvice(interceptor);
    CredentialGroupFacade transactionalFacade = (CredentialGroupFacade) proxyFactory.getProxy();

    assertThatThrownBy(() -> transactionalFacade.join(1L, "slot-a", "pw"))
        .isInstanceOf(TransactionSystemException.class);

    verify(metrics).recordCredentialGroupOperation(eq("join"), eq("internal_error"), anyLong());
    verify(metrics, never()).recordCredentialGroupOperation(eq("join"), eq("success"), anyLong());
  }

  private static void verifyNoMoreInteractions(KailashMetrics metrics) {
    org.mockito.Mockito.verifyNoMoreInteractions(metrics);
  }
}
