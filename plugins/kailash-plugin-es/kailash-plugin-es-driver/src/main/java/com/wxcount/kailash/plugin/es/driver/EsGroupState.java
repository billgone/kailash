/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.es.driver;

import com.wxcount.kailash.sdk.dto.InstanceHandle;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.Supplier;

final class EsGroupState {

  private static final int LOCK_STRIPE_COUNT = 256;

  private static final ReentrantLock[] GROUP_LOCKS = new ReentrantLock[LOCK_STRIPE_COUNT];

  static {
    for (int i = 0; i < GROUP_LOCKS.length; i++) {
      GROUP_LOCKS[i] = new ReentrantLock();
    }
  }

  static ReentrantLock groupLockFor(InstanceHandle instance) {
    return GROUP_LOCKS[Math.floorMod(instance.name().hashCode(), LOCK_STRIPE_COUNT)];
  }

  <T> T withLock(InstanceHandle instance, Supplier<T> action) {
    ReentrantLock lock = groupLockFor(instance);
    lock.lock();
    try {
      return action.get();
    } finally {
      lock.unlock();
    }
  }
}
