/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.es.driver;

import co.elastic.clients.elasticsearch.ElasticsearchClient;
import co.elastic.clients.elasticsearch.indices.ElasticsearchIndicesClient;
import co.elastic.clients.transport.endpoints.BooleanResponse;
import com.sun.net.httpserver.HttpServer;
import com.wxcount.common.exception.InternalErrorException;
import com.wxcount.kailash.plugin.es.InMemorySnapshotStore;
import com.wxcount.kailash.sdk.dto.InstanceHandle;
import com.wxcount.kailash.sdk.dto.ShellRequest;
import com.wxcount.kailash.sdk.dto.ShellSpec;
import com.wxcount.kailash.sdk.dto.SlotCredentials;
import com.wxcount.kailash.sdk.slot.CredentialGroupJoinDecision;
import com.wxcount.kailash.sdk.slot.CredentialGroupJoinResult;
import com.wxcount.kailash.sdk.slot.CredentialGroupLeaveResult;
import com.wxcount.kailash.sdk.slot.CredentialGroupMembership;
import com.wxcount.kailash.sdk.spi.InstanceCatalog;
import java.net.InetSocketAddress;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.locks.LockSupport;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.Function;
import org.junit.jupiter.api.Test;
import org.mockito.invocation.InvocationOnMock;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

class EsCredentialGroupLockTest {

  private static final String SLOT_ID = "slot-aaaabbbbccccddddeeeeffff00001111";
  private static final String INSTANCE_A = "lock-es-a";
  private static final String INSTANCE_B = "lock-es-e";
  private static final String GROUP_HEX = "aaaabbbb";

  @Test
  void lockMapping_sameNameAndNegativeHash_areStable() {
    assertThat(EsGroupState.groupLockFor(handle(INSTANCE_A)))
        .isSameAs(EsGroupState.groupLockFor(handle(INSTANCE_A, "http://other:9200")))
        .isSameAs(EsGroupState.groupLockFor(handle(INSTANCE_A)));
    assertThat(Math.floorMod(INSTANCE_A.hashCode(), 256))
        .isNotEqualTo(Math.floorMod(INSTANCE_B.hashCode(), 256));
    assertThat(EsGroupState.groupLockFor(handle(INSTANCE_A)))
        .isNotSameAs(EsGroupState.groupLockFor(handle(INSTANCE_B)));
    assertThat(EsGroupState.groupLockFor(handle("\u1100negative-hash"))).isNotNull();
  }

  @Test
  void acquire_differentInstances_doNotBlockEachOther_andJoinRunsInsideLock() throws Exception {
    CredentialGroupMembership membership = mock(CredentialGroupMembership.class);
    CountDownLatch firstJoin = new CountDownLatch(1);
    CountDownLatch releaseFirst = new CountDownLatch(1);
    CountDownLatch secondJoin = new CountDownLatch(1);
    when(membership.join(anyLong(), anyString(), anyString()))
        .thenAnswer(
            invocation -> {
              assertThat(
                      EsGroupState.groupLockFor(handle(instanceName(invocation)))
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
    ElasticsearchSlotDriver driver = driver(membership);
    ExecutorService executor = Executors.newFixedThreadPool(2);
    try {
      Future<?> first = executor.submit(() -> driver.acquire(request(INSTANCE_A, SLOT_ID)));
      assertThat(firstJoin.await(5, TimeUnit.SECONDS)).isTrue();
      Future<?> second = executor.submit(() -> driver.acquire(request(INSTANCE_B, "slot-bbbb")));
      assertThat(secondJoin.await(5, TimeUnit.SECONDS)).isTrue();
      second.get(5, TimeUnit.SECONDS);
      releaseFirst.countDown();
      first.get(5, TimeUnit.SECONDS);
      assertThat(EsGroupState.groupLockFor(handle(INSTANCE_A)).isLocked()).isFalse();
    } finally {
      releaseFirst.countDown();
      executor.shutdownNow();
    }
  }

  @Test
  void acquire_sameInstance_serializesJoin() throws Exception {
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
    ElasticsearchSlotDriver driver = driver(membership);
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
      awaitQueued(EsGroupState.groupLockFor(handle(INSTANCE_A)), secondThread);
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
    ElasticsearchSlotDriver driver = driver(membership);
    assertThatThrownBy(() -> driver.acquire(request(INSTANCE_A, SLOT_ID)))
        .hasMessage("join failed");
    assertThat(EsGroupState.groupLockFor(handle(INSTANCE_A)).isLocked()).isFalse();
  }

  @Test
  void acquire_rollbackLeaveRunsInsideLock_andReleasesAfterFailure() {
    CredentialGroupMembership membership = mock(CredentialGroupMembership.class);
    when(membership.join(anyLong(), anyString(), anyString()))
        .thenReturn(
            new CredentialGroupJoinResult(
                CredentialGroupJoinDecision.CREATE, "shared", "secret", null, List.of()));
    when(membership.leave(anyLong(), anyString(), eq(true)))
        .thenAnswer(
            invocation -> {
              assertThat(EsGroupState.groupLockFor(handle(INSTANCE_A)).isHeldByCurrentThread())
                  .isTrue();
              return new CredentialGroupLeaveResult(true, List.of());
            });
    ElasticsearchSlotDriver driver = driver(membership);
    assertThatThrownBy(() -> driver.acquire(request(INSTANCE_A, SLOT_ID)))
        .isInstanceOf(InternalErrorException.class);
    assertThat(EsGroupState.groupLockFor(handle(INSTANCE_A)).isLocked()).isFalse();
  }

  @Test
  void deprovision_sharedGroupPlaceholder_onlyLeavesWithoutClientCalls() {
    CredentialGroupMembership membership = mock(CredentialGroupMembership.class);
    ElasticsearchClient client = mock(ElasticsearchClient.class);
    ElasticsearchSlotDriver driver = driver(membership, client, directExecutor());

    driver.deprovision(request(INSTANCE_A, SLOT_ID, "es-pending-" + SLOT_ID));

    verify(membership).leave(1L, SLOT_ID, false);
    verifyNoMoreInteractions(membership);
    verifyNoInteractions(client);
  }

  @Test
  void deprovision_leaveRunsInsideLock_andReleasesAfterwards() throws Exception {
    CredentialGroupMembership membership = mock(CredentialGroupMembership.class);
    when(membership.leave(anyLong(), anyString(), eq(true)))
        .thenAnswer(
            invocation -> {
              assertThat(EsGroupState.groupLockFor(handle(INSTANCE_A)).isHeldByCurrentThread())
                  .isTrue();
              return new CredentialGroupLeaveResult(false, List.of());
            });
    ElasticsearchClient client = mock(ElasticsearchClient.class);
    ElasticsearchIndicesClient indicesClient = mock(ElasticsearchIndicesClient.class);
    when(client.indices()).thenReturn(indicesClient);
    ExecutorService executor = Executors.newSingleThreadExecutor();
    try {
      ElasticsearchSlotDriver driver = driver(membership, client, executor);
      driver.deprovision(request(INSTANCE_A, SLOT_ID));
      verify(indicesClient).delete(any(Function.class));
      verify(membership).leave(1L, SLOT_ID, true);
      assertThat(EsGroupState.groupLockFor(handle(INSTANCE_A)).isLocked()).isFalse();
    } finally {
      executor.shutdownNow();
    }
  }

  @Test
  void acquire_confirmRunsInsideLock() throws Exception {
    HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
    server.createContext(
        "/",
        exchange -> {
          int status = "GET".equals(exchange.getRequestMethod()) ? 404 : 200;
          exchange.sendResponseHeaders(status, -1);
          exchange.close();
        });
    server.start();
    try {
      CredentialGroupMembership membership = mock(CredentialGroupMembership.class);
      when(membership.join(anyLong(), anyString(), anyString()))
          .thenReturn(
              new CredentialGroupJoinResult(
                  CredentialGroupJoinDecision.CREATE, "shared", "secret", GROUP_HEX, List.of()));
      doAnswer(
              invocation -> {
                assertThat(EsGroupState.groupLockFor(handle(INSTANCE_A)).isHeldByCurrentThread())
                    .isTrue();
                return null;
              })
          .when(membership)
          .confirm(anyLong(), anyString(), anyString(), eq(GROUP_HEX));
      ElasticsearchClient client = mock(ElasticsearchClient.class);
      ElasticsearchIndicesClient indices = mock(ElasticsearchIndicesClient.class);
      when(indices.exists(any(Function.class))).thenReturn(new BooleanResponse(false));
      when(client.indices()).thenReturn(indices);
      ElasticsearchSlotDriver driver = driver(membership, client, directExecutor());
      ShellRequest base = request(INSTANCE_A, SLOT_ID);
      InstanceHandle endpointHandle =
          handle(INSTANCE_A, "http://127.0.0.1:" + server.getAddress().getPort());
      ShellRequest req =
          new ShellRequest(
              base.slotId(),
              base.resourceName(),
              base.slotUsername(),
              new ShellSpec(null, false, null, null, null, null),
              endpointHandle,
              base.consumerSpec(),
              base.tenantId(),
              base.credentialGroupId());
      driver.acquire(req);
      assertThat(EsGroupState.groupLockFor(handle(INSTANCE_A)).isLocked()).isFalse();
    } finally {
      server.stop(0);
    }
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
              return new CredentialGroupLeaveResult(false, List.of());
            });
    when(membership.join(anyLong(), anyString(), anyString()))
        .thenAnswer(
            invocation -> {
              joinEntered.countDown();
              return reuseResult();
            });
    ElasticsearchClient client = mock(ElasticsearchClient.class);
    when(client.indices()).thenReturn(mock(ElasticsearchIndicesClient.class));
    ElasticsearchSlotDriver driver = driver(membership, client, directExecutor());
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
      awaitQueued(EsGroupState.groupLockFor(handle(INSTANCE_A)), secondThread);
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

  private static ExecutorService directExecutor() {
    ExecutorService executor = mock(ExecutorService.class);
    when(executor.submit(any(Callable.class)))
        .thenAnswer(
            invocation -> {
              FutureTask<Object> future = new FutureTask<>(invocation.getArgument(0));
              future.run();
              return future;
            });
    return executor;
  }

  private static ElasticsearchSlotDriver driver(CredentialGroupMembership membership) {
    return driver(membership, mock(ElasticsearchClient.class), directExecutor());
  }

  private static ElasticsearchSlotDriver driver(
      CredentialGroupMembership membership, ElasticsearchClient client, ExecutorService executor) {
    return new ElasticsearchSlotDriver(
        mock(InstanceCatalog.class),
        membership,
        new EsPluginProperties(),
        new InMemorySnapshotStore(),
        handle -> client,
        handle -> executor);
  }

  private static InstanceHandle handle(String name) {
    return handle(name, "http://ut:9200");
  }

  private static InstanceHandle handle(String name, String endpoint) {
    return new InstanceHandle(
        name,
        "elasticsearch",
        null,
        endpoint,
        null,
        new SlotCredentials("admin", "adminpass", null),
        Map.of());
  }

  private static ShellRequest request(String instanceName, String slotId) {
    return request(instanceName, slotId, "kg-" + GROUP_HEX + "-");
  }

  private static ShellRequest request(String instanceName, String slotId, String resourceName) {
    return new ShellRequest(
        slotId,
        resourceName,
        "shared",
        new ShellSpec(null, false, new SlotCredentials("shared", "secret", null), null, null, null),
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
