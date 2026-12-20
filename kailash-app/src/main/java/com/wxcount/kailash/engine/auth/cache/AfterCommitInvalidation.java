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
    requireActiveTransaction();
    TransactionSynchronizationManager.registerSynchronization(
        new TransactionSynchronization() {
          @Override
          public void afterCommit() {
            if (log.isDebugEnabled()) {
              log.debug("[bearer-cache] invalidate token after commit: reason={}", reason);
            }
            try {
              cache.invalidate(key, reason);
            } catch (RuntimeException | Error e) {
              log.error(
                  "[bearer-cache] 事务已提交但缓存条目清除失败（reason={}，key={}）：token 吊销在数据库已生效、"
                      + "缓存条目仍在，需重启引擎或手动清缓存；已尝试清空整个缓存",
                  reason,
                  key,
                  e);
              invalidateAllQuietly();
              throw e;
            }
          }
        });
  }

  public void registerUserInvalidation(String userId, InvalidationReason reason) {
    requireActiveTransaction();
    TransactionSynchronizationManager.registerSynchronization(
        new TransactionSynchronization() {
          @Override
          public void afterCommit() {
            if (log.isDebugEnabled()) {
              log.debug("[bearer-cache] invalidate user after commit: reason={}", reason);
            }
            try {
              cache.invalidateIf((key, value) -> value.userId().equals(userId), reason);
            } catch (RuntimeException | Error e) {
              log.error(
                  "[bearer-cache] 事务已提交但缓存条目清除失败（reason={}，userId={}）：该用户全部 token 的吊销在数据库已生效、"
                      + "缓存条目仍在，需重启引擎或手动清缓存；已尝试清空整个缓存",
                  reason,
                  userId,
                  e);
              invalidateAllQuietly();
              throw e;
            }
          }
        });
  }

  private void invalidateAllQuietly() {
    try {
      cache.invalidateAll();
    } catch (RuntimeException | Error e) {
      log.error("[bearer-cache] 清空整个缓存也失败：缓存条目未被清除，需重启引擎", e);
    }
  }

  private static void requireActiveTransaction() {
    if (!TransactionSynchronizationManager.isActualTransactionActive()) {
      throw new InternalErrorException(
          SystemErrorCode.ILLEGAL_STATE, "Bearer 身份缓存失效必须在事务内登记（提交后才执行）；当前没有活动事务，调用约定被破坏");
    }
  }
}
