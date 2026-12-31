/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.minio.driver;

import com.wxcount.common.exception.InternalErrorException;
import com.wxcount.kailash.plugin.minio.InMemorySnapshotStore;
import com.wxcount.kailash.sdk.dto.InstanceHandle;
import com.wxcount.kailash.sdk.dto.ShellRequest;
import com.wxcount.kailash.sdk.dto.ShellSpec;
import com.wxcount.kailash.sdk.dto.SlotCredentials;
import com.wxcount.kailash.sdk.slot.CredentialGroupJoinDecision;
import com.wxcount.kailash.sdk.slot.CredentialGroupJoinResult;
import com.wxcount.kailash.sdk.slot.CredentialGroupLeaveResult;
import com.wxcount.kailash.sdk.slot.CredentialGroupMembership;
import com.wxcount.kailash.sdk.spi.InstanceCatalog;
import io.minio.BucketExistsArgs;
import io.minio.MinioClient;
import io.minio.admin.MinioAdminClient;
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

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

class MinioCredentialGroupLockTest {

  private static final String SLOT_ID = "slot-aaaabbbbccccddddeeeeffff00001111";
  private static final String INSTANCE_A = "lock-minio-a";
  private static final String INSTANCE_B = "lock-minio-e";
  private static final String GROUP_HEX = "aaaabbbb";

  @Test
  void lockMapping_sameNameAndNegativeHash_areStable() {
    assertThat(MinioGroupState.lockFor(handle(INSTANCE_A)))
        .isSameAs(MinioGroupState.lockFor(handle(INSTANCE_A, "http://other:9000")))
        .isSameAs(MinioGroupState.lockFor(handle(INSTANCE_A)));
    assertThat(Math.floorMod(INSTANCE_A.hashCode(), 256))
        .isNotEqualTo(Math.floorMod(INSTANCE_B.hashCode(), 256));
    assertThat(MinioGroupState.lockFor(handle(INSTANCE_A)))
        .isNotSameAs(MinioGroupState.lockFor(handle(INSTANCE_B)));
    assertThat(MinioGroupState.lockFor(handle("\u1100negative-hash"))).isNotNull();
  }

  @Test
  void acquire_differentInstances_doNotBlockEachOther_andJoinConfirmRunInsideLock()
      throws Exception {
    MinioAdminClient admin = mock(MinioAdminClient.class);
    CredentialGroupMembership membership = mock(CredentialGroupMembership.class);
    CountDownLatch firstJoin = new CountDownLatch(1);
    CountDownLatch releaseFirst = new CountDownLatch(1);
    CountDownLatch secondJoin = new CountDownLatch(1);
    when(membership.join(anyLong(), anyString(), anyString()))
        .thenAnswer(
            invocation -> {
              assertThat(
                      MinioGroupState.lockFor(handle(instanceName(invocation)))
                          .isHeldByCurrentThread())
                  .isTrue();
              if (SLOT_ID.equals(invocation.getArgument(1))) {
                firstJoin.countDown();
                assertThat(releaseFirst.await(5, TimeUnit.SECONDS)).isTrue();
              } else {
                secondJoin.countDown();
              }
              return reuseResult();
            });
    doAnswer(
            invocation -> {
              assertThat(
                      MinioGroupState.lockFor(handle(instanceName(invocation)))
                          .isHeldByCurrentThread())
                  .isTrue();
              return null;
            })
        .when(membership)
        .confirm(anyLong(), anyString(), anyString(), any());
    MinioSlotDriver driver = driver(admin, membership);
    ExecutorService executor = Executors.newFixedThreadPool(2);
    try {
      Future<?> first = executor.submit(() -> driver.acquire(request(INSTANCE_A, SLOT_ID)));
      assertThat(firstJoin.await(5, TimeUnit.SECONDS)).isTrue();
      Future<?> second = executor.submit(() -> driver.acquire(request(INSTANCE_B, "slot-bbbb")));
      assertThat(secondJoin.await(5, TimeUnit.SECONDS)).isTrue();
      second.get(5, TimeUnit.SECONDS);
      releaseFirst.countDown();
      first.get(5, TimeUnit.SECONDS);
      assertThat(MinioGroupState.lockFor(handle(INSTANCE_A)).isLocked()).isFalse();
    } finally {
      releaseFirst.countDown();
      executor.shutdownNow();
    }
  }

  @Test
  void acquire_sameInstance_serializesJoin() throws Exception {
    MinioAdminClient admin = mock(MinioAdminClient.class);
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
              return reuseResult();
            });
    MinioSlotDriver driver = driver(admin, membership);
    ExecutorService executor = Executors.newFixedThreadPool(2);
    Thread secondThread = null;
    try {
      Future<?> first = executor.submit(() -> driver.acquire(request(INSTANCE_A, SLOT_ID)));
      assertThat(firstJoin.await(5, TimeUnit.SECONDS)).isTrue();
      FutureTask<Void> second =
          new FutureTask<>(
              () -> {
                driver.acquire(request(INSTANCE_A, "slot-bbbb"));
                return null;
              });
      secondThread = new Thread(second, "second-acquire");
      secondThread.start();
      awaitQueued(MinioGroupState.lockFor(handle(INSTANCE_A)), secondThread);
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
    MinioSlotDriver driver = driver(mock(MinioAdminClient.class), membership);
    assertThatThrownBy(() -> driver.acquire(request(INSTANCE_A, SLOT_ID)))
        .hasMessage("join failed");
    assertThat(MinioGroupState.lockFor(handle(INSTANCE_A)).isLocked()).isFalse();
  }

  @Test
  void acquire_rollbackLeaveRunsInsideLock_andReleasesAfterFailure() throws Exception {
    MinioAdminClient admin = mock(MinioAdminClient.class);
    CredentialGroupMembership membership = mock(CredentialGroupMembership.class);
    when(membership.join(anyLong(), anyString(), anyString()))
        .thenReturn(
            new CredentialGroupJoinResult(
                CredentialGroupJoinDecision.CREATE, "shared", "secret", GROUP_HEX, List.of()));
    doThrow(new IllegalStateException("confirm failed"))
        .when(membership)
        .confirm(anyLong(), anyString(), anyString(), eq(GROUP_HEX));
    when(membership.leave(anyLong(), anyString(), eq(true)))
        .thenAnswer(
            invocation -> {
              assertThat(MinioGroupState.lockFor(handle(INSTANCE_A)).isHeldByCurrentThread())
                  .isTrue();
              return new CredentialGroupLeaveResult(true, List.of());
            });
    MinioSlotDriver driver = driver(admin, membership);
    assertThatThrownBy(() -> driver.acquire(request(INSTANCE_A, SLOT_ID)))
        .isInstanceOf(InternalErrorException.class);
    assertThat(MinioGroupState.lockFor(handle(INSTANCE_A)).isLocked()).isFalse();
  }

  @Test
  void deprovision_sharedGroupPlaceholder_onlyLeavesWithoutClientCalls() {
    CredentialGroupMembership membership = mock(CredentialGroupMembership.class);
    MinioClient dataClient = mock(MinioClient.class);
    MinioAdminClient adminClient = mock(MinioAdminClient.class);
    MinioSlotDriver driver = driver(dataClient, adminClient, membership);

    driver.deprovision(request(INSTANCE_A, SLOT_ID, "minio-bucket-" + SLOT_ID));

    verify(membership).leave(1L, SLOT_ID, false);
    verifyNoMoreInteractions(membership);
    verifyNoInteractions(dataClient, adminClient);
  }

  @Test
  void deprovision_leaveRunsInsideLock_andReleasesAfterwards() throws Exception {
    CredentialGroupMembership membership = mock(CredentialGroupMembership.class);
    when(membership.leave(anyLong(), anyString(), eq(true)))
        .thenAnswer(
            invocation -> {
              assertThat(MinioGroupState.lockFor(handle(INSTANCE_A)).isHeldByCurrentThread())
                  .isTrue();
              return new CredentialGroupLeaveResult(false, List.of());
            });
    MinioClient dataClient = mock(MinioClient.class);
    when(dataClient.bucketExists(any(BucketExistsArgs.class))).thenReturn(false);
    MinioAdminClient adminClient = mock(MinioAdminClient.class);
    MinioSlotDriver driver = driver(dataClient, adminClient, membership);
    driver.deprovision(request(INSTANCE_A, SLOT_ID));
    verify(dataClient).bucketExists(any(BucketExistsArgs.class));
    verify(membership).leave(1L, SLOT_ID, true);
    verifyNoInteractions(adminClient);
    assertThat(MinioGroupState.lockFor(handle(INSTANCE_A)).isLocked()).isFalse();
  }

  @Test
  void acquire_confirmRunsInsideLock() {
    CredentialGroupMembership membership = mock(CredentialGroupMembership.class);
    when(membership.join(anyLong(), anyString(), anyString()))
        .thenReturn(
            new CredentialGroupJoinResult(
                CredentialGroupJoinDecision.CREATE, "shared", "secret", GROUP_HEX, List.of()));
    doAnswer(
            invocation -> {
              assertThat(MinioGroupState.lockFor(handle(INSTANCE_A)).isHeldByCurrentThread())
                  .isTrue();
              return null;
            })
        .when(membership)
        .confirm(anyLong(), anyString(), anyString(), eq(GROUP_HEX));
    MinioSlotDriver driver = driver(mock(MinioAdminClient.class), membership);
    driver.acquire(request(INSTANCE_A, SLOT_ID));
    assertThat(MinioGroupState.lockFor(handle(INSTANCE_A)).isLocked()).isFalse();
  }

  @Test
  void deprovision_sameInstance_blocksAcquireUntilLeaveCompletes() throws Exception {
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
              return reuseResult();
            });
    MinioClient dataClient = mock(MinioClient.class);
    when(dataClient.bucketExists(any(BucketExistsArgs.class))).thenReturn(false);
    MinioSlotDriver driver = driver(dataClient, mock(MinioAdminClient.class), membership);
    ExecutorService executor = Executors.newFixedThreadPool(2);
    Thread secondThread = null;
    try {
      Future<?> first = executor.submit(() -> driver.deprovision(request(INSTANCE_A, SLOT_ID)));
      assertThat(leaveEntered.await(5, TimeUnit.SECONDS)).isTrue();
      FutureTask<Void> second =
          new FutureTask<>(
              () -> {
                driver.acquire(request(INSTANCE_A, "slot-bbbb"));
                return null;
              });
      secondThread = new Thread(second, "second-acquire");
      secondThread.start();
      awaitQueued(MinioGroupState.lockFor(handle(INSTANCE_A)), secondThread);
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

  private static MinioSlotDriver driver(
      MinioAdminClient admin, CredentialGroupMembership membership) {
    return driver(mock(MinioClient.class), admin, membership);
  }

  private static MinioSlotDriver driver(
      MinioClient dataClient, MinioAdminClient admin, CredentialGroupMembership membership) {
    return new MinioSlotDriver(
        mock(InstanceCatalog.class),
        membership,
        new MinioPluginProperties(),
        new InMemorySnapshotStore(),
        handle -> dataClient,
        handle -> admin);
  }

  private static InstanceHandle handle(String name) {
    return handle(name, "http://ut:9000");
  }

  private static InstanceHandle handle(String name, String endpoint) {
    return new InstanceHandle(
        name,
        "minio",
        null,
        endpoint,
        null,
        new SlotCredentials("admin", "adminpass", null),
        Map.of());
  }

  private static ShellRequest request(String instanceName, String slotId) {
    return request(instanceName, slotId, "kg-" + GROUP_HEX + "-main");
  }

  private static ShellRequest request(String instanceName, String slotId, String resourceName) {
    return new ShellRequest(
        slotId,
        resourceName,
        "shared",
        new ShellSpec(
            "main", true, new SlotCredentials("shared", "secret", null), null, null, null),
        handle(instanceName),
        null,
        null,
        1L);
  }

  private static CredentialGroupJoinResult reuseResult() {
    return new CredentialGroupJoinResult(
        CredentialGroupJoinDecision.REUSE, "shared", "secret", GROUP_HEX, List.of());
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
