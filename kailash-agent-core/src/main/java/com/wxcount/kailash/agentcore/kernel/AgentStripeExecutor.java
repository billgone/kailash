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
import lombok.extern.slf4j.Slf4j;

@Slf4j
public class AgentStripeExecutor {

  static final long LOCK_WAIT_SECONDS = 10;

  static final int STRIPE_COUNT = 256;

  private final ReentrantLock[] stripes;

  private final AtomicInteger held = new AtomicInteger();

  @SuppressWarnings("PMD.AvoidUsingVolatile")
  private volatile Runnable idleListener;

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

  public <T> T execute(String slotId, SlotTask<T> task) {
    ReentrantLock lock = lockFor(slotId);
    boolean acquired;
    try {
      acquired = lock.tryLock(LOCK_WAIT_SECONDS, TimeUnit.SECONDS);
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      throw new InternalErrorException(
          SystemErrorCode.ILLEGAL_STATE,
          "interrupted while waiting for the slot lock, slotId=" + slotId,
          e);
    }
    if (!acquired) {
      throw new BadRequestException(
          KailashErrorCode.INVALID_ARGUMENT,
          "slot busy on agent: another operation on slot "
              + slotId
              + " is still executing (waited "
              + LOCK_WAIT_SECONDS
              + "s for the slot lock)");
    }
    held.incrementAndGet();
    try {
      return task.run();
    } finally {

      held.decrementAndGet();
      lock.unlock();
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
