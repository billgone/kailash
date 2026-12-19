/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.auth.cache;

import com.wxcount.common.cache.TypedCache;
import com.wxcount.common.error.SystemErrorCode;
import com.wxcount.common.exception.InternalErrorException;
import lombok.extern.slf4j.Slf4j;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

@Slf4j
public final class AfterCommitInvalidation {

  private final TypedCache<BearerIdentityKey, BearerIdentity> cache;

  public AfterCommitInvalidation(TypedCache<BearerIdentityKey, BearerIdentity> cache) {
    this.cache = cache;
  }

  public void registerTokenInvalidation(BearerIdentityKey key, InvalidationReason reason) {
    requireActiveSynchronization();
    TransactionSynchronizationManager.registerSynchronization(
        new TransactionSynchronization() {
          @Override
          public void afterCommit() {
            if (log.isDebugEnabled()) {
              log.debug("[bearer-cache] invalidate token after commit: reason={}", reason);
            }
            cache.invalidate(key, reason);
          }
        });
  }

  public void registerUserInvalidation(String userId, InvalidationReason reason) {
    requireActiveSynchronization();
    TransactionSynchronizationManager.registerSynchronization(
        new TransactionSynchronization() {
          @Override
          public void afterCommit() {
            if (log.isDebugEnabled()) {
              log.debug("[bearer-cache] invalidate user after commit: reason={}", reason);
            }
            cache.invalidateIf((key, value) -> value.userId().equals(userId), reason);
          }
        });
  }

  private static void requireActiveSynchronization() {
    if (!TransactionSynchronizationManager.isSynchronizationActive()) {
      throw new InternalErrorException(
          SystemErrorCode.ILLEGAL_STATE, "Bearer 身份缓存失效必须在事务内登记（提交后才执行）；当前没有活动事务，调用约定被破坏");
    }
  }
}
