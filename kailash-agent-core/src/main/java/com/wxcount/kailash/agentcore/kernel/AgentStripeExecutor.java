/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.agentcore.kernel;

import com.wxcount.common.error.SystemErrorCode;
import com.wxcount.common.exception.BadRequestException;
import com.wxcount.common.exception.InternalErrorException;
import com.wxcount.kailash.sdk.error.KailashErrorCode;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.Consumer;
import lombok.extern.slf4j.Slf4j;

@Slf4j
public class AgentStripeExecutor {

  static final long LOCK_WAIT_SECONDS = 10;

  static final int STRIPE_COUNT = 256;

  private final ReentrantLock[] stripes;

  private final AtomicInteger held = new AtomicInteger();

  private final PoolSequenceTracker poolSequences = new PoolSequenceTracker();

  PoolSequenceTracker poolSequences() {
    return poolSequences;
  }

  @SuppressWarnings("PMD.AvoidUsingVolatile")
  private volatile Runnable idleListener;

  @SuppressWarnings("PMD.AvoidUsingVolatile")
  private volatile Consumer<String> lockFailureListener;

  void onLockFailure(Consumer<String> listener) {
    this.lockFailureListener = listener;
  }

  @FunctionalInterface
  public interface SlotTask<T> {
    T run();
  }

  public AgentStripeExecutor() {
    ReentrantLock[] locks = new ReentrantLock[STRIPE_COUNT];
    for (int i = 0; i < STRIPE_COUNT; i++) {
      locks[i] = new ReentrantLock();
    }
    this.stripes = locks;
  }

  public <T> T execute(String lockKey, SlotTask<T> task) {
    return execute(lockKey, null, null, null, task);
  }

  public <T> T execute(
      String lockKey, String requestId, String operationId, String agentId, SlotTask<T> task) {
    long waitStarted = System.nanoTime();
    log.info(
        "[agent-stripe] waiting for lock, key={}, requestId={}, operationId={}, agentId={}",
        lockKey,
        requestId,
        operationId,
        agentId);
    ReentrantLock lock = lockFor(lockKey);
    boolean acquired;
    try {
      acquired = lock.tryLock(LOCK_WAIT_SECONDS, TimeUnit.SECONDS);
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      throw new InternalErrorException(
          SystemErrorCode.ILLEGAL_STATE,
          "interrupted while waiting for the slot lock, lockKey=" + lockKey,
          e);
    }
    if (!acquired) {
      long waitedMillis = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - waitStarted);
      log.warn(
          "[agent-stripe] lock acquisition failed, key={}, requestId={}, operationId={}, agentId={},"
              + " waitedMs={}",
          lockKey,
          requestId,
          operationId,
          agentId,
          waitedMillis);
      Consumer<String> listener = lockFailureListener;
      if (listener != null) {
        try {
          listener.accept(lockKey);
        } catch (RuntimeException listenerFailure) {
          log.warn(
              "[agent-stripe] lock failure listener failed, key={}, requestId={}, operationId={},"
                  + " agentId={}",
              lockKey,
              requestId,
              operationId,
              agentId,
              listenerFailure);
        }
      }
      throw new BadRequestException(
          KailashErrorCode.INVALID_ARGUMENT,
          "slot busy on agent: another operation on slot "
              + lockKey
              + " is still executing (waited "
              + LOCK_WAIT_SECONDS
              + "s for the slot lock)");
    }
    long waitedNanos = System.nanoTime() - waitStarted;
    held.incrementAndGet();
    log.info(
        "[agent-stripe] acquired lock, key={}, requestId={}, operationId={}, agentId={},"
            + " waitedMs={}, acquiredAtNanos={}",
        lockKey,
        requestId,
        operationId,
        agentId,
        TimeUnit.NANOSECONDS.toMillis(waitedNanos),
        System.nanoTime());
    try {
      return task.run();
    } finally {

      held.decrementAndGet();
      long releaseStarted = System.nanoTime();
      log.info(
          "[agent-stripe] releasing lock, key={}, requestId={}, operationId={}, agentId={},"
              + " releaseStartedNanos={}",
          lockKey,
          requestId,
          operationId,
          agentId,
          releaseStarted);
      lock.unlock();
      log.info(
          "[agent-stripe] released lock, key={}, requestId={}, operationId={}, agentId={},"
              + " releaseCompletedNanos={}",
          lockKey,
          requestId,
          operationId,
          agentId,
          System.nanoTime());
      if (held.get() == 0) {
        runIdleListener();
      }
    }
  }

  public int inflight() {
    return held.get();
  }

  public void onIdle(Runnable listener) {
    this.idleListener = listener;
  }

  ReentrantLock lockFor(String slotId) {
    return stripes[stripeIndexOf(slotId)];
  }

  static int stripeIndexOf(String slotId) {
    return Math.floorMod(slotId.hashCode(), STRIPE_COUNT);
  }

  private void runIdleListener() {
    Runnable listener = idleListener;
    if (listener == null) {
      return;
    }
    try {
      listener.run();
    } catch (RuntimeException e) {
      log.warn("[agent-stripe] idle listener failed", e);
    }
  }
}
