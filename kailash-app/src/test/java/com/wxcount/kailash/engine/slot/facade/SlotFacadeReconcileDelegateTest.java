/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.slot.facade;

import com.wxcount.kailash.engine.observability.KailashMetrics;
import com.wxcount.kailash.engine.placement.service.ProviderSnapshotGuard;
import com.wxcount.kailash.engine.slot.SlotTimeoutProperties;
import com.wxcount.kailash.engine.slot.SlotWaitProperties;
import com.wxcount.kailash.engine.slot.pool.InstanceService;
import com.wxcount.kailash.engine.slot.repository.SlotEntity;
import com.wxcount.kailash.engine.slot.service.SlotService;
import com.wxcount.kailash.sdk.driver.SlotDriver;
import com.wxcount.kailash.sdk.dto.InstanceDescriptor;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class SlotFacadeReconcileDelegateTest {

  private final SlotService slotService = mock(SlotService.class);
  private final InstanceService instanceService = mock(InstanceService.class);

  private final SlotFacade facade =
      new SlotFacade(
          slotService,
          instanceService,
          new SlotWaitProperties(),
          d -> {},
          () -> null,
          mock(KailashMetrics.class),
          new SlotTimeoutProperties(),
          mock(ProviderSnapshotGuard.class));

  @Test
  @DisplayName("listInstancesOf passes through to InstanceService.list(category), same instance")
  void listInstancesOf_delegatesToInstanceService() {
    List<InstanceDescriptor> expected = List.of();
    when(instanceService.list("redis-pinned")).thenReturn(expected);

    assertThat(facade.listInstancesOf("redis-pinned")).isSameAs(expected);
    verify(instanceService).list("redis-pinned");
  }

  @Test
  @DisplayName("resolveInstanceDriver passes through to SlotService.resolveInstanceDriver")
  void resolveInstanceDriver_delegatesToSlotService() {
    SlotDriver expected = mock(SlotDriver.class);
    when(slotService.resolveInstanceDriver("redis-ns", "ns-1")).thenReturn(expected);

    assertThat(facade.resolveInstanceDriver("redis-ns", "ns-1")).isSameAs(expected);
    verify(slotService).resolveInstanceDriver("redis-ns", "ns-1");
  }

  @Test
  @DisplayName("listSlotsForReconcile passes through to SlotService, same list instance")
  void listSlotsForReconcile_delegatesToSlotService() {
    List<SlotEntity> expected = List.of();
    when(slotService.listSlotsForReconcile("redis-pinned", "rp-1")).thenReturn(expected);

    assertThat(facade.listSlotsForReconcile("redis-pinned", "rp-1")).isSameAs(expected);
    verify(slotService).listSlotsForReconcile("redis-pinned", "rp-1");
  }

  @Test
  @DisplayName("markMissingResourceFailed passes through to SlotService, boolean verbatim")
  void markMissingResourceFailed_delegatesToSlotService() {
    when(slotService.markMissingResourceFailed("slot-p1")).thenReturn(true);
    when(slotService.markMissingResourceFailed("slot-gone")).thenReturn(false);

    assertThat(facade.markMissingResourceFailed("slot-p1")).isTrue();
    assertThat(facade.markMissingResourceFailed("slot-gone")).isFalse();
  }

  @Test
  @DisplayName("instance locks: null instanceName runs action without touching the lock registry")
  void instanceLocks_nullInstanceName_runsDirectly() {
    assertThat(facade.withInstanceReadLock("redis-pinned", null, () -> "r")).isEqualTo("r");
    assertThat(facade.withInstanceWriteLock("redis-pinned", null, () -> "w")).isEqualTo("w");

    List<String> ran = new java.util.ArrayList<>();
    facade.withInstanceReadLock("redis-pinned", null, () -> ran.add("read-null"));
    facade.withInstanceWriteLock("redis-pinned", null, () -> ran.add("write-null"));
    assertThat(ran).containsExactly("read-null", "write-null");
  }

  @Test
  @DisplayName(
      "instance locks: named instance acquires and releases read/write locks around action")
  void instanceLocks_namedInstance_acquiresAndReleases() {
    assertThat(facade.withInstanceReadLock("redis-pinned", "rp-1", () -> "r")).isEqualTo("r");
    assertThat(facade.withInstanceWriteLock("redis-pinned", "rp-1", () -> "w")).isEqualTo("w");
    assertThat(facade.withInstanceWriteLock("redis-ns", "ns-1", () -> "ns")).isEqualTo("ns");

    List<String> ran = new java.util.ArrayList<>();
    facade.withInstanceReadLock("redis-pinned", "rp-1", () -> ran.add("read"));
    facade.withInstanceWriteLock("redis-pinned", "rp-1", () -> ran.add("write"));
    assertThat(ran).containsExactly("read", "write");
  }

  @Test
  @DisplayName(
      "instance locks: concurrent write holder blocks both writer and reader on the same instance")
  void instanceLocks_concurrentWriteBlocksWriterAndReader() throws Exception {
    CountDownLatch holderEntered = new CountDownLatch(1);
    CountDownLatch releaseHolder = new CountDownLatch(1);
    Thread holder =
        new Thread(
            () ->
                facade.withInstanceWriteLock(
                    "redis-pinned",
                    "rp-1",
                    () -> {
                      holderEntered.countDown();
                      try {
                        releaseHolder.await(5, TimeUnit.SECONDS);
                      } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                      }
                      return null;
                    }));
    holder.start();
    assertThat(holderEntered.await(2, TimeUnit.SECONDS)).isTrue();

    AtomicBoolean writerRanWhileHeld = new AtomicBoolean(false);
    AtomicBoolean readerRanWhileHeld = new AtomicBoolean(false);
    Thread writer =
        new Thread(
            () ->
                facade.withInstanceWriteLock(
                    "redis-pinned",
                    "rp-1",
                    () -> {
                      writerRanWhileHeld.set(true);
                      return null;
                    }));
    Thread reader =
        new Thread(
            () ->
                facade.withInstanceReadLock(
                    "redis-pinned",
                    "rp-1",
                    () -> {
                      readerRanWhileHeld.set(true);
                      return null;
                    }));
    writer.start();
    reader.start();

    TimeUnit.MILLISECONDS.sleep(200);
    assertThat(writerRanWhileHeld).isFalse();
    assertThat(readerRanWhileHeld).isFalse();

    releaseHolder.countDown();
    writer.join(TimeUnit.SECONDS.toMillis(5));
    reader.join(TimeUnit.SECONDS.toMillis(5));
    assertThat(writer.isAlive()).isFalse();
    assertThat(reader.isAlive()).isFalse();
    assertThat(writerRanWhileHeld).isTrue();
    assertThat(readerRanWhileHeld).isTrue();
    holder.join(TimeUnit.SECONDS.toMillis(5));
  }
}
