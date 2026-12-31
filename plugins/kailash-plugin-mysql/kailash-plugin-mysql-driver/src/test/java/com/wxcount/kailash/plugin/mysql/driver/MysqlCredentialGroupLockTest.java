/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.mysql.driver;

import com.wxcount.common.exception.InternalErrorException;
import com.wxcount.kailash.sdk.dto.InstanceDescriptor;
import com.wxcount.kailash.sdk.dto.InstanceHandle;
import com.wxcount.kailash.sdk.dto.ShellRequest;
import com.wxcount.kailash.sdk.dto.ShellSpec;
import com.wxcount.kailash.sdk.dto.Slot;
import com.wxcount.kailash.sdk.dto.SlotCredentials;
import com.wxcount.kailash.sdk.slot.CredentialGroupJoinDecision;
import com.wxcount.kailash.sdk.slot.CredentialGroupJoinResult;
import com.wxcount.kailash.sdk.slot.CredentialGroupLeaveResult;
import com.wxcount.kailash.sdk.slot.CredentialGroupMembership;
import com.wxcount.kailash.sdk.spi.InstanceCatalog;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.locks.LockSupport;
import java.util.concurrent.locks.ReentrantLock;
import org.junit.jupiter.api.Test;
import org.mockito.invocation.InvocationOnMock;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowCallbackHandler;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.startsWith;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class MysqlCredentialGroupLockTest {

  private static final String SLOT_ID = "slot-aaaabbbbccccddddeeeeffff00001111";
  private static final String INSTANCE_A = "lock-mysql-a";
  private static final String INSTANCE_B = "lock-mysql-e";

  @Test
  void lockMapping_sameNameAndNegativeHash_areStable() {
    assertThat(MysqlSlotLifecycle.groupLockFor(handle(INSTANCE_A)))
        .isSameAs(MysqlSlotLifecycle.groupLockFor(handle(INSTANCE_A, "jdbc:mysql://other:3306/")))
        .isSameAs(MysqlSlotLifecycle.groupLockFor(handle(INSTANCE_A)));
    assertThat(Math.floorMod(INSTANCE_A.hashCode(), 256))
        .isNotEqualTo(Math.floorMod(INSTANCE_B.hashCode(), 256));
    assertThat(MysqlSlotLifecycle.groupLockFor(handle(INSTANCE_A)))
        .isNotSameAs(MysqlSlotLifecycle.groupLockFor(handle(INSTANCE_B)));
    assertThat(MysqlSlotLifecycle.groupLockFor(handle("\u1100negative-hash"))).isNotNull();
  }

  @Test
  void acquire_differentInstances_doNotBlockEachOther_andRpcRunsInsideLock() throws Exception {
    JdbcTemplate jdbc = mock(JdbcTemplate.class);
    CredentialGroupMembership membership = mock(CredentialGroupMembership.class);
    CountDownLatch firstJoin = new CountDownLatch(1);
    CountDownLatch releaseFirst = new CountDownLatch(1);
    CountDownLatch secondJoin = new CountDownLatch(1);
    when(membership.join(anyLong(), anyString(), anyString()))
        .thenAnswer(
            invocation -> {
              assertThat(
                      MysqlSlotLifecycle.groupLockFor(handle(instanceName(invocation)))
                          .isHeldByCurrentThread())
                  .isTrue();
              if (SLOT_ID.equals(invocation.getArgument(1))) {
                firstJoin.countDown();
                assertThat(releaseFirst.await(5, TimeUnit.SECONDS)).isTrue();
              } else {
                secondJoin.countDown();
              }
              return createResult();
            });
    doAnswer(
            invocation -> {
              assertThat(
                      MysqlSlotLifecycle.groupLockFor(handle(instanceName(invocation)))
                          .isHeldByCurrentThread())
                  .isTrue();
              return null;
            })
        .when(membership)
        .confirm(anyLong(), anyString(), anyString(), any());
    MysqlSlotLifecycle lifecycle = lifecycle(jdbc, membership);
    ExecutorService executor = Executors.newFixedThreadPool(2);
    try {
      Future<?> first = executor.submit(() -> lifecycle.acquire(request(INSTANCE_A, SLOT_ID)));
      assertThat(firstJoin.await(5, TimeUnit.SECONDS)).isTrue();
      Future<?> second = executor.submit(() -> lifecycle.acquire(request(INSTANCE_B, "slot-bbbb")));
      assertThat(secondJoin.await(5, TimeUnit.SECONDS)).isTrue();
      second.get(5, TimeUnit.SECONDS);
      releaseFirst.countDown();
      first.get(5, TimeUnit.SECONDS);
      assertThat(MysqlSlotLifecycle.groupLockFor(handle(INSTANCE_A)).isLocked()).isFalse();
    } finally {
      releaseFirst.countDown();
      executor.shutdownNow();
    }
  }

  @Test
  void acquire_sameInstance_serializesJoin() throws Exception {
    JdbcTemplate jdbc = mock(JdbcTemplate.class);
    CredentialGroupMembership membership = mock(CredentialGroupMembership.class);
    CountDownLatch firstJoin = new CountDownLatch(1);
    CountDownLatch releaseFirst = new CountDownLatch(1);
    CountDownLatch secondJoin = new CountDownLatch(1);
    AtomicInteger joins = new AtomicInteger();
    when(membership.join(anyLong(), anyString(), anyString()))
        .thenAnswer(
            invocation -> {
              if (joins.incrementAndGet() == 1) {
                firstJoin.countDown();
                assertThat(releaseFirst.await(5, TimeUnit.SECONDS)).isTrue();
              } else {
                secondJoin.countDown();
              }
              return createResult();
            });
    MysqlSlotLifecycle lifecycle = lifecycle(jdbc, membership);
    ExecutorService executor = Executors.newFixedThreadPool(2);
    Thread secondThread = null;
    try {
      Future<?> first = executor.submit(() -> lifecycle.acquire(request(INSTANCE_A, SLOT_ID)));
      assertThat(firstJoin.await(5, TimeUnit.SECONDS)).isTrue();
      FutureTask<Void> second =
          new FutureTask<>(
              () -> {
                lifecycle.acquire(request(INSTANCE_A, "slot-bbbb"));
                return null;
              });
      secondThread = new Thread(second, "second-acquire");
      secondThread.start();
      awaitQueued(MysqlSlotLifecycle.groupLockFor(handle(INSTANCE_A)), secondThread);
      assertThat(secondJoin.getCount()).isEqualTo(1);
      releaseFirst.countDown();
      first.get(5, TimeUnit.SECONDS);
      second.get(5, TimeUnit.SECONDS);
      assertThat(secondJoin.getCount()).isZero();
    } finally {
      releaseFirst.countDown();
      if (secondThread != null) {
        secondThread.interrupt();
        secondThread.join(TimeUnit.SECONDS.toMillis(5));
      }
      executor.shutdownNow();
    }
  }

  @Test
  void acquire_joinFailure_releasesLock() {
    CredentialGroupMembership membership = mock(CredentialGroupMembership.class);
    when(membership.join(anyLong(), anyString(), anyString()))
        .thenThrow(new IllegalStateException("join failed"));
    MysqlSlotLifecycle lifecycle = lifecycle(mock(JdbcTemplate.class), membership);
    assertThatThrownBy(() -> lifecycle.acquire(request(INSTANCE_A, SLOT_ID)))
        .hasMessage("join failed");
    ReentrantLock lock = MysqlSlotLifecycle.groupLockFor(handle(INSTANCE_A));
    assertThat(lock.isLocked()).isFalse();
    assertThat(lock.tryLock()).isTrue();
    lock.unlock();
  }

  @Test
  void acquire_rollbackLeaveRunsInsideLock_andReleasesAfterFailure() {
    JdbcTemplate jdbc = mock(JdbcTemplate.class);
    CredentialGroupMembership membership = mock(CredentialGroupMembership.class);
    when(membership.join(anyLong(), anyString(), anyString())).thenReturn(createResult());
    when(membership.leave(anyLong(), anyString(), eq(true)))
        .thenAnswer(
            invocation -> {
              assertThat(
                      MysqlSlotLifecycle.groupLockFor(handle(INSTANCE_A)).isHeldByCurrentThread())
                  .isTrue();
              return new CredentialGroupLeaveResult(true, List.of());
            });
    doThrow(new IllegalStateException("ddl failed"))
        .when(jdbc)
        .execute(startsWith("CREATE DATABASE"));
    MysqlSlotLifecycle lifecycle = lifecycle(jdbc, membership);
    assertThatThrownBy(() -> lifecycle.acquire(request(INSTANCE_A, SLOT_ID)))
        .isInstanceOf(InternalErrorException.class);
    assertThat(MysqlSlotLifecycle.groupLockFor(handle(INSTANCE_A)).isLocked()).isFalse();
  }

  @Test
  void deprovision_leaveRunsInsideLock_andRemovesOnlyCurrentInstanceMapping() {
    JdbcTemplate jdbc = mock(JdbcTemplate.class);
    CredentialGroupMembership membership = mock(CredentialGroupMembership.class);
    when(membership.join(anyLong(), anyString(), anyString())).thenReturn(createResult());
    when(membership.leave(anyLong(), anyString(), eq(true)))
        .thenAnswer(
            invocation -> {
              assertThat(
                      MysqlSlotLifecycle.groupLockFor(handle(INSTANCE_A)).isHeldByCurrentThread())
                  .isTrue();
              return new CredentialGroupLeaveResult(true, List.of());
            });
    MysqlSlotLifecycle lifecycle = lifecycle(jdbc, membership);
    lifecycle.acquire(request(INSTANCE_A, SLOT_ID));
    lifecycle.acquire(request(INSTANCE_B, SLOT_ID));
    lifecycle.deprovision(request(INSTANCE_A, SLOT_ID));
    Slot slotB = slot(INSTANCE_B, SLOT_ID, "kg-bbbbcccc-main");
    assertThat(lifecycle.lookupDatabase(slotB)).isEqualTo("kg-aaaabbbb-main");
    assertThat(MysqlSlotLifecycle.groupLockFor(handle(INSTANCE_A)).isLocked()).isFalse();
  }

  @Test
  void lookup_sameSlotIdOnDifferentInstances_doesNotShareOrOverwriteMappings() {
    MysqlSlotLifecycle lifecycle =
        lifecycle(mock(JdbcTemplate.class), mock(CredentialGroupMembership.class));
    Slot slotA = slot(INSTANCE_A, SLOT_ID, "kg-aaaabbbb-main");
    Slot slotB = slot(INSTANCE_B, SLOT_ID, "kg-bbbbcccc-main");
    assertThat(lifecycle.lookupDatabase(slotA)).isEqualTo("kg-aaaabbbb-main");
    assertThat(lifecycle.lookupDatabase(slotB)).isEqualTo("kg-bbbbcccc-main");
    assertThat(lifecycle.lookupDatabase(slotA)).isEqualTo("kg-aaaabbbb-main");
    assertThat(lifecycle.lookupDatabase(slotB)).isEqualTo("kg-bbbbcccc-main");
  }

  @Test
  void deprovision_sameInstance_blocksAcquireUntilLeaveCompletes() throws Exception {
    JdbcTemplate jdbc = mock(JdbcTemplate.class);
    CredentialGroupMembership membership = mock(CredentialGroupMembership.class);
    CountDownLatch leaveEntered = new CountDownLatch(1);
    CountDownLatch releaseLeave = new CountDownLatch(1);
    CountDownLatch joinEntered = new CountDownLatch(1);
    when(membership.leave(anyLong(), anyString(), eq(true)))
        .thenAnswer(
            invocation -> {
              leaveEntered.countDown();
              assertThat(releaseLeave.await(5, TimeUnit.SECONDS)).isTrue();
              return new CredentialGroupLeaveResult(true, List.of());
            });
    when(membership.join(anyLong(), anyString(), anyString()))
        .thenAnswer(
            invocation -> {
              joinEntered.countDown();
              return createResult();
            });
    MysqlSlotLifecycle lifecycle = lifecycle(jdbc, membership);
    ExecutorService executor = Executors.newFixedThreadPool(2);
    Thread secondThread = null;
    try {
      Future<?> first = executor.submit(() -> lifecycle.deprovision(request(INSTANCE_A, SLOT_ID)));
      assertThat(leaveEntered.await(5, TimeUnit.SECONDS)).isTrue();
      FutureTask<Void> second =
          new FutureTask<>(
              () -> {
                lifecycle.acquire(request(INSTANCE_A, "slot-bbbb"));
                return null;
              });
      secondThread = new Thread(second, "second-acquire");
      secondThread.start();
      awaitQueued(MysqlSlotLifecycle.groupLockFor(handle(INSTANCE_A)), secondThread);
      assertThat(joinEntered.getCount()).isEqualTo(1);
      releaseLeave.countDown();
      first.get(5, TimeUnit.SECONDS);
      second.get(5, TimeUnit.SECONDS);
      assertThat(joinEntered.getCount()).isZero();
    } finally {
      releaseLeave.countDown();
      if (secondThread != null) {
        secondThread.interrupt();
        secondThread.join(TimeUnit.SECONDS.toMillis(5));
      }
      executor.shutdownNow();
    }
  }

  @Test
  void lookup_missRunsInsideLock_butProbeSqlRunsOutsideLock() {
    JdbcTemplate jdbc = mock(JdbcTemplate.class);
    MysqlSlotLifecycle lifecycle = lifecycle(jdbc, mock(CredentialGroupMembership.class));
    Slot slot = slot(INSTANCE_A, SLOT_ID, "kg-aaaabbbb-main");
    doAnswer(
            invocation -> {
              assertThat(
                      MysqlSlotLifecycle.groupLockFor(handle(INSTANCE_A)).isHeldByCurrentThread())
                  .isTrue();
              return "kg-aaaabbbb-main";
            })
        .when(slot)
        .resourceName();
    assertThat(lifecycle.lookupDatabase(slot)).isEqualTo("kg-aaaabbbb-main");
    doAnswer(
            invocation -> {
              assertThat(
                      MysqlSlotLifecycle.groupLockFor(handle(INSTANCE_A)).isHeldByCurrentThread())
                  .isFalse();
              return null;
            })
        .when(jdbc)
        .query(anyString(), any(RowCallbackHandler.class), any());
    InstanceCatalog catalog = mock(InstanceCatalog.class);
    when(catalog.require("mysql", INSTANCE_A)).thenReturn(handle(INSTANCE_A));
    new MysqlProbe(catalog, new MysqlConnectionRegistry(h -> jdbc, h -> jdbc), lifecycle)
        .probeStats(slot);
  }

  @Test
  void acquire_differentInstances_allowSameDatabaseName_withoutAdvancingWindow() {
    JdbcTemplate jdbc = mock(JdbcTemplate.class);
    CredentialGroupMembership membership = mock(CredentialGroupMembership.class);
    when(membership.join(anyLong(), anyString(), anyString())).thenReturn(createResult());
    MysqlSlotLifecycle lifecycle = lifecycle(jdbc, membership);
    assertThat(lifecycle.acquire(request(INSTANCE_A, SLOT_ID)).resourceName())
        .isEqualTo("kg-aaaabbbb-main");
    assertThat(lifecycle.acquire(request(INSTANCE_B, SLOT_ID)).resourceName())
        .isEqualTo("kg-aaaabbbb-main");
    verify(jdbc, times(2)).execute("CREATE DATABASE `kg-aaaabbbb-main`");
  }

  private static MysqlSlotLifecycle lifecycle(
      JdbcTemplate jdbc, CredentialGroupMembership membership) {
    return new MysqlSlotLifecycle(
        new MysqlConnectionRegistry(handle -> jdbc, handle -> jdbc), membership, req -> null);
  }

  private static InstanceHandle handle(String name) {
    return handle(name, "jdbc:mysql://ut:3306/");
  }

  private static InstanceHandle handle(String name, String endpoint) {
    return new InstanceHandle(
        name,
        "mysql",
        "8.4",
        endpoint,
        null,
        new SlotCredentials("root", "rootpass", null),
        Map.of());
  }

  private static ShellRequest request(String instanceName, String slotId) {
    return new ShellRequest(
        slotId,
        "kg-aaaabbbb-main",
        "shared",
        new ShellSpec(
            "main", true, new SlotCredentials("shared", "secret", null), null, null, null),
        handle(instanceName),
        null,
        null,
        1L);
  }

  private static CredentialGroupJoinResult createResult() {
    return new CredentialGroupJoinResult(
        CredentialGroupJoinDecision.CREATE, "shared", "secret", null, List.of());
  }

  private static Slot slot(String instanceName, String slotId, String resourceName) {
    Slot slot = mock(Slot.class);
    when(slot.slotId()).thenReturn(slotId);
    when(slot.resourceName()).thenReturn(resourceName);
    when(slot.instance())
        .thenReturn(
            new InstanceDescriptor(
                instanceName,
                "mysql",
                "8.4",
                "jdbc:mysql://ut:3306/",
                null,
                true,
                0L,
                1,
                null,
                null,
                null));
    return slot;
  }

  private static void awaitQueued(ReentrantLock lock, Thread thread) {
    long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
    while (!lock.hasQueuedThread(thread) && System.nanoTime() < deadline) {
      LockSupport.parkNanos(TimeUnit.MILLISECONDS.toNanos(1));
    }
    assertThat(lock.hasQueuedThread(thread))
        .as("second thread must be queued on the instance lock before releasing the first")
        .isTrue();
  }

  private static String instanceName(InvocationOnMock invocation) {
    return SLOT_ID.equals(invocation.getArgument(1)) ? INSTANCE_A : INSTANCE_B;
  }
}
