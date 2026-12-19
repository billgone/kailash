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
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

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

  @Test
  void registeredTokenInvalidation_runsOnlyAfterCommit() {
    TransactionSynchronizationManager.initSynchronization();

    afterCommit.registerTokenInvalidation(KEY, InvalidationReason.LOGOUT);

    verifyNoInteractions(target);

    TransactionSynchronizationUtils.invokeAfterCommit(
        TransactionSynchronizationManager.getSynchronizations());

    verify(target).invalidate(KEY, InvalidationReason.LOGOUT);
  }

  @Test
  void rolledBackTransaction_doesNotInvalidate() {
    TransactionSynchronizationManager.initSynchronization();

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
  void registeredUserInvalidation_predicateMatchesOnlyThatUser() {
    TransactionSynchronizationManager.initSynchronization();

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
