/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.auth.cache;

import com.wxcount.common.cache.TypedCache;
import com.wxcount.common.exception.InternalErrorException;
import com.wxcount.kailash.sdk.auth.UserRole;
import java.time.Instant;
import java.util.function.BiPredicate;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionSynchronizationUtils;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class AfterCommitInvalidationTest {

  private static final BearerIdentityKey KEY = new BearerIdentityKey("a".repeat(64));

  private static final String USER_ID = "user-1";

  private TypedCache<BearerIdentityKey, BearerIdentity> target;

  private AfterCommitInvalidation afterCommit;

  @BeforeEach
  void setUp() {
    target = mock(TypedCache.class);
    afterCommit = new AfterCommitInvalidation(target);
  }

  @AfterEach
  void tearDown() {
    TransactionSynchronizationManager.clear();
  }

  private void beginTransactionWithSynchronization() {
    TransactionSynchronizationManager.setActualTransactionActive(true);
    TransactionSynchronizationManager.initSynchronization();
  }

  @Test
  void registeredTokenInvalidation_runsOnlyAfterCommit() {
    beginTransactionWithSynchronization();

    afterCommit.registerTokenInvalidation(KEY, InvalidationReason.LOGOUT);

    verifyNoInteractions(target);

    TransactionSynchronizationUtils.invokeAfterCommit(
        TransactionSynchronizationManager.getSynchronizations());

    verify(target).invalidate(KEY, InvalidationReason.LOGOUT);
  }

  @Test
  void rolledBackTransaction_doesNotInvalidate() {
    beginTransactionWithSynchronization();

    afterCommit.registerTokenInvalidation(KEY, InvalidationReason.LOGOUT);

    TransactionSynchronizationUtils.invokeAfterCompletion(
        TransactionSynchronizationManager.getSynchronizations(),
        TransactionSynchronization.STATUS_ROLLED_BACK);

    verify(target, never()).invalidate(any(), any());
  }

  @Test
  void noActiveSynchronization_throwsInternalError() {
    assertThrows(
        InternalErrorException.class,
        () -> afterCommit.registerTokenInvalidation(KEY, InvalidationReason.LOGOUT));
    assertThrows(
        InternalErrorException.class,
        () -> afterCommit.registerUserInvalidation(USER_ID, InvalidationReason.PASSWORD_CHANGED));

    verifyNoInteractions(target);
  }

  @Test
  void synchronizationActiveWithoutActualTransaction_throwsInternalError() {

    TransactionSynchronizationManager.initSynchronization();
    try {
      assertThrows(
          InternalErrorException.class,
          () -> afterCommit.registerTokenInvalidation(KEY, InvalidationReason.LOGOUT));
      assertThrows(
          InternalErrorException.class,
          () -> afterCommit.registerUserInvalidation(USER_ID, InvalidationReason.PASSWORD_CHANGED));

      verifyNoInteractions(target);
    } finally {
      TransactionSynchronizationManager.clearSynchronization();
    }
  }

  @Test
  void registeredUserInvalidation_predicateMatchesOnlyThatUser() {
    beginTransactionWithSynchronization();

    afterCommit.registerUserInvalidation(USER_ID, InvalidationReason.PASSWORD_CHANGED);

    TransactionSynchronizationUtils.invokeAfterCommit(
        TransactionSynchronizationManager.getSynchronizations());

    @SuppressWarnings("unchecked")
    ArgumentCaptor<BiPredicate<BearerIdentityKey, BearerIdentity>> predicate =
        ArgumentCaptor.forClass(BiPredicate.class);
    verify(target).invalidateIf(predicate.capture(), eq(InvalidationReason.PASSWORD_CHANGED));

    assertThat(predicate.getValue().test(KEY, identityOf(USER_ID))).isTrue();
    assertThat(predicate.getValue().test(KEY, identityOf("user-2"))).isFalse();
  }

  @Test
  void invalidateThrowsAfterCommit_rethrowsAndFallsBackToInvalidateAll() {
    RuntimeException failure = new IllegalStateException("invalidation failed");
    @SuppressWarnings("unchecked")
    TypedCache<BearerIdentityKey, BearerIdentity> failingTarget = mock(TypedCache.class);
    doThrow(failure).when(failingTarget).invalidate(KEY, InvalidationReason.LOGOUT);
    AfterCommitInvalidation failing = new AfterCommitInvalidation(failingTarget);

    beginTransactionWithSynchronization();
    failing.registerTokenInvalidation(KEY, InvalidationReason.LOGOUT);

    RuntimeException thrown =
        assertThrows(
            RuntimeException.class,
            () ->
                TransactionSynchronizationUtils.invokeAfterCommit(
                    TransactionSynchronizationManager.getSynchronizations()));

    assertSame(failure, thrown);
    verify(failingTarget).invalidateAll();
  }

  @Test
  void invalidateIfThrowsAfterCommit_rethrowsAndFallsBackToInvalidateAll() {
    RuntimeException failure = new IllegalStateException("invalidation failed");
    @SuppressWarnings("unchecked")
    TypedCache<BearerIdentityKey, BearerIdentity> failingTarget = mock(TypedCache.class);
    when(failingTarget.invalidateIf(any(), eq(InvalidationReason.PASSWORD_CHANGED)))
        .thenThrow(failure);
    AfterCommitInvalidation failing = new AfterCommitInvalidation(failingTarget);

    beginTransactionWithSynchronization();
    failing.registerUserInvalidation(USER_ID, InvalidationReason.PASSWORD_CHANGED);

    RuntimeException thrown =
        assertThrows(
            RuntimeException.class,
            () ->
                TransactionSynchronizationUtils.invokeAfterCommit(
                    TransactionSynchronizationManager.getSynchronizations()));

    assertSame(failure, thrown);
    verify(failingTarget).invalidateAll();
  }

  @Test
  void invalidateAllAlsoThrows_stillRethrowsOriginal() {
    RuntimeException failure = new IllegalStateException("invalidation failed");
    RuntimeException sweepFailure = new IllegalStateException("sweep failed");
    @SuppressWarnings("unchecked")
    TypedCache<BearerIdentityKey, BearerIdentity> failingTarget = mock(TypedCache.class);
    doThrow(failure).when(failingTarget).invalidate(KEY, InvalidationReason.LOGOUT);
    doThrow(sweepFailure).when(failingTarget).invalidateAll();
    AfterCommitInvalidation failing = new AfterCommitInvalidation(failingTarget);

    beginTransactionWithSynchronization();
    failing.registerTokenInvalidation(KEY, InvalidationReason.LOGOUT);

    RuntimeException thrown =
        assertThrows(
            RuntimeException.class,
            () ->
                TransactionSynchronizationUtils.invokeAfterCommit(
                    TransactionSynchronizationManager.getSynchronizations()));

    assertSame(failure, thrown);
    verify(failingTarget).invalidateAll();
  }

  private static BearerIdentity identityOf(String userId) {
    return new BearerIdentity(
        BearerIdentity.SCHEMA_VERSION,
        userId,
        "alice",
        UserRole.USER,
        "tenant-1",
        Instant.now().plusSeconds(3600));
  }
}
