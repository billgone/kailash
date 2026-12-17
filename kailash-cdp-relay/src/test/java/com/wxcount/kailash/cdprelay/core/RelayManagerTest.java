/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.cdprelay.core;

import com.wxcount.common.exception.InternalErrorException;
import com.wxcount.kailash.sdk.relay.CdpRelayHooks;
import java.net.InetSocketAddress;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.web.socket.WebSocketSession;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class RelayManagerTest {

  private static final CdpRelayHooks HOOKS = mock(CdpRelayHooks.class);

  @Test
  @DisplayName(
      "① multi-connection registration index: two connections on same slot, one on another"
          + " — connectionCount counts per slot, unknown slot is 0")
  void multiConnectionRegistration_indexedBySlot() {
    RelayManager manager = new RelayManager(1000);
    StubConnection a1 = new StubConnection("slot-a");
    StubConnection a2 = new StubConnection("slot-a");
    StubConnection b1 = new StubConnection("slot-b");

    register(manager, session(), a1, "alice");
    register(manager, session(), a2, "bob");
    register(manager, session(), b1, "carol");

    assertThat(manager.connectionCount("slot-a")).isEqualTo(2);
    assertThat(manager.connectionCount("slot-b")).isEqualTo(1);
    assertThat(manager.connectionCount("slot-unknown")).isZero();
  }

  @Test
  @DisplayName(
      "② closeSlot closes all: every connection of the slot gets closeBoth(1000, reason),"
          + " other slots unaffected, index untouched (removal belongs to unregister)")
  void closeSlot_closesAllConnectionsOfSlotOnly() {
    RelayManager manager = new RelayManager(1000);
    StubConnection a1 = new StubConnection("slot-a");
    StubConnection a2 = new StubConnection("slot-a");
    StubConnection b1 = new StubConnection("slot-b");
    register(manager, session(), a1, "alice");
    register(manager, session(), a2, "alice");
    register(manager, session(), b1, "bob");

    manager.closeSlot("slot-a", "slot returned");

    assertThat(a1.closeCodes).containsExactly(1000);
    assertThat(a1.closeReasons).containsExactly("slot returned");
    assertThat(a2.closeCodes).containsExactly(1000);
    assertThat(a2.closeReasons).containsExactly("slot returned");
    assertThat(b1.closeCodes).isEmpty();
    assertThat(manager.connectionCount("slot-a"))
        .as(
            "closeSlot only closes the bridge, does not remove from index (removal belongs"
                + " to handler afterConnectionClosed → unregister)")
        .isEqualTo(2);

    manager.unregister(session(), a1);
    manager.unregister(session(), a2);
    assertThat(manager.connectionCount("slot-a")).isZero();
    assertThat(manager.connectionCount("slot-b")).isEqualTo(1);
  }

  @Test
  @DisplayName(
      "③ unregistered slotId: closeSlot/unregister are no-op without throwing; repeated"
          + " unregister is also no-op")
  void unknownSlot_operationsAreNoOp() {
    RelayManager manager = new RelayManager(1000);

    assertThatCode(() -> manager.closeSlot("slot-none", "ttl sweep")).doesNotThrowAnyException();

    StubConnection connection = new StubConnection("slot-none");
    assertThatCode(() -> manager.unregister(session(), connection)).doesNotThrowAnyException();

    register(manager, session(), connection, "alice");
    manager.unregister(session(), connection);
    assertThatCode(() -> manager.unregister(session(), connection))
        .doesNotThrowAnyException();
    assertThat(manager.connectionCount("slot-none")).isZero();
  }

  @Test
  @DisplayName(
      "④ concurrent register/closeSlot/unregister: 10 threads truly interleaved, no"
          + " deadlock, no lost registration (exact-count invariant), no leftovers")
  void concurrentRegisterCloseUnregister_noDeadlockNoLoss() throws Exception {
    RelayManager manager = new RelayManager(1000);
    int threads = 10;
    int iterations = 50;
    String[] slotIds = {"slot-0", "slot-1", "slot-2", "slot-3"};
    List<StubConnection> registered = new CopyOnWriteArrayList<>();
    CyclicBarrier startGate = new CyclicBarrier(threads);
    ExecutorService pool = Executors.newFixedThreadPool(threads);
    List<Future<?>> futures = new ArrayList<>();
    int expectedUnregisters = 0;
    try {
      for (int t = 0; t < threads; t++) {
        final int threadIdx = t;
        int unregisterPoints = 0;
        for (int i = 0; i < iterations; i++) {
          if (i % 5 == 0) {
            unregisterPoints++;
          }
        }
        expectedUnregisters += unregisterPoints;
        futures.add(
            pool.submit(
                () -> {
                  startGate.await();
                  for (int i = 0; i < iterations; i++) {
                    String slotId = slotIds[(threadIdx * 7 + i) % slotIds.length];
                    StubConnection connection = new StubConnection(slotId);
                    registered.add(connection);
                    register(manager, session(), connection, "user-" + threadIdx);
                    if (i % 3 == 0) {
                      manager.closeSlot(slotId, "race close");
                    }
                    if (i % 5 == 0) {
                      manager.unregister(session(), connection);
                    }
                  }
                  return null;
                }));
      }
      for (Future<?> future : futures) {
        future.get(60, TimeUnit.SECONDS);
      }
    } finally {
      pool.shutdownNow();
    }

    int live = registered.size() - expectedUnregisters;
    int indexed = 0;
    for (String slotId : slotIds) {
      indexed += manager.connectionCount(slotId);
    }
    assertThat(indexed)
        .as(
            "registered(%d) minus in-loop unregisters(%d) should all remain in the index",
            registered.size(), expectedUnregisters)
        .isEqualTo(live);

    for (StubConnection connection : registered) {
      manager.unregister(session(), connection);
    }
    for (String slotId : slotIds) {
      assertThat(manager.connectionCount(slotId)).as("slot %s leftover", slotId).isZero();
    }
  }

  @Test
  @DisplayName(
      "⑤ closeExpired closes only expired slots: slots with deadline before now all get"
          + " closeBoth(1000, \"ttl expired\"), unexpired slots unaffected, returns closed slot"
          + " count")
  void closeExpiredClosesOnlyExpiredSlots() {
    RelayManager manager = new RelayManager(1000);
    StubConnection expired = new StubConnection("slot-expired");
    StubConnection alive = new StubConnection("slot-alive");

    register(manager, session(), expired, "alice", Instant.now().minusSeconds(1));
    register(manager, session(), alive, "bob", Instant.now().plusSeconds(600));

    int closed = manager.closeExpired(Instant.now());

    assertThat(closed).isEqualTo(1);
    assertThat(expired.closeCodes)
        .as("expired bridge is closed (same downstream close semantics as closeSlot)")
        .containsExactly(1000);
    assertThat(expired.closeReasons).containsExactly("ttl expired");
    assertThat(alive.closeCodes).as("alive bridge stays open").isEmpty();
  }

  @Test
  @DisplayName(
      "⑥ activeSlotIds reflects the registry: snapshot of slots with live bridges, slot"
          + " gone after unregister")
  void activeSlotIdsReflectsRegistry() {
    RelayManager manager = new RelayManager(1000);
    StubConnection a = new StubConnection("slot-a");
    StubConnection b = new StubConnection("slot-b");
    register(manager, session(), a, "alice");
    register(manager, session(), b, "bob");

    assertThat(manager.activeSlotIds()).containsExactlyInAnyOrder("slot-a", "slot-b");

    manager.unregister(session(), a);

    assertThat(manager.activeSlotIds()).containsExactly("slot-b");
  }

  @Test
  @DisplayName(
      "⑦ concurrent reservations: exactly the limit is admitted and releases are idempotent")
  void concurrentReservations_neverExceedLimitAndReleaseCleanly() throws Exception {
    RelayManager manager = new RelayManager(2);
    int threads = 10;
    CyclicBarrier start = new CyclicBarrier(threads);
    ExecutorService pool = Executors.newFixedThreadPool(threads);
    List<Future<RelayManager.ConnectionReservation>> futures = new ArrayList<>();
    List<RelayManager.ConnectionReservation> admitted = new ArrayList<>();
    try {
      for (int i = 0; i < threads; i++) {
        futures.add(
            pool.submit(
                () -> {
                  start.await(10, TimeUnit.SECONDS);
                  return manager.tryReserve("slot-a", "alice").orElse(null);
                }));
      }
      for (Future<RelayManager.ConnectionReservation> future : futures) {
        RelayManager.ConnectionReservation reservation = future.get(10, TimeUnit.SECONDS);
        if (reservation != null) {
          admitted.add(reservation);
        }
      }
    } finally {
      pool.shutdownNow();
    }
    assertThat(admitted).hasSize(2);
    assertThat(manager.connectionCount("slot-a")).isEqualTo(2);

    manager.release("slot-a", admitted.get(0));
    manager.release("slot-a", admitted.get(0));
    assertThat(manager.connectionCount("slot-a")).isEqualTo(1);
    RelayManager.ConnectionReservation replacement =
        manager.tryReserve("slot-a", "alice").orElseThrow();
    assertThat(manager.tryReserve("slot-a", "alice")).isEmpty();
    manager.release("slot-a", admitted.get(1));
    manager.release("slot-a", replacement);
    manager.release("slot-a", replacement);
    assertThat(manager.connectionCount("slot-a")).isZero();
    assertThat(manager.activeSlotIds()).doesNotContain("slot-a");
  }

  @Test
  @DisplayName("⑧ constructor rejects a limit below 1 with InternalErrorException")
  void constructorRejectsNonPositiveLimit() {
    assertThatThrownBy(() -> new RelayManager(0))
        .isInstanceOf(InternalErrorException.class)
        .hasMessageContaining("must be at least 1");
    assertThatThrownBy(() -> new RelayManager(-1))
        .isInstanceOf(InternalErrorException.class)
        .hasMessageContaining("must be at least 1");
  }

  @Test
  @DisplayName(
      "⑨ register without an active reservation (already released) fails fast and leaves"
          + " no state behind")
  void registerWithoutActiveReservation_throwsAndLeavesNoState() {
    RelayManager manager = new RelayManager(2);
    RelayManager.ConnectionReservation reservation =
        manager.tryReserve("slot-a", "alice").orElseThrow();
    manager.release("slot-a", reservation);
    StubConnection connection = new StubConnection("slot-a");

    assertThatThrownBy(
            () ->
                manager.register(
                    session(),
                    connection,
                    HOOKS,
                    "alice",
                    Instant.now().plusSeconds(600),
                    reservation))
        .isInstanceOf(InternalErrorException.class)
        .hasMessageContaining("no active reservation");
    assertThat(manager.connectionCount("slot-a")).isZero();
    assertThat(manager.activeSlotIds()).doesNotContain("slot-a");
  }

  @Test
  @DisplayName(
      "⑩ activeSlotIds only reports slots with established bridges: a reservations-only slot"
          + " is excluded until register promotes it")
  void activeSlotIds_excludesReservationOnlySlots() {
    RelayManager manager = new RelayManager(2);
    RelayManager.ConnectionReservation reservation =
        manager.tryReserve("slot-a", "alice").orElseThrow();

    assertThat(manager.activeSlotIds())
        .as("a slot holding only a handshake reservation has no live bridge yet")
        .doesNotContain("slot-a");

    manager.register(
        session(),
        new StubConnection("slot-a"),
        HOOKS,
        "alice",
        Instant.now().plusSeconds(600),
        reservation);

    assertThat(manager.activeSlotIds()).containsExactly("slot-a");
  }

  private static void register(
      RelayManager manager, WebSocketSession session, StubConnection connection, String user) {
    RelayManager.ConnectionReservation reservation =
        manager.tryReserve(connection.slotId(), user).orElseThrow();
    manager.register(session, connection, HOOKS, user, Instant.now().plusSeconds(600), reservation);
  }

  private static void register(
      RelayManager manager,
      WebSocketSession session,
      StubConnection connection,
      String user,
      Instant expiresAt) {
    RelayManager.ConnectionReservation reservation =
        manager.tryReserve(connection.slotId(), user).orElseThrow();
    manager.register(session, connection, HOOKS, user, expiresAt, reservation);
  }

  private static WebSocketSession session() {
    WebSocketSession session = mock(WebSocketSession.class);
    when(session.getRemoteAddress()).thenReturn(new InetSocketAddress("10.0.0.7", 49152));
    return session;
  }

  private static final class StubConnection implements ManagedConnection {

    private final String slotId;
    private final List<Integer> closeCodes = new CopyOnWriteArrayList<>();
    private final List<String> closeReasons = new CopyOnWriteArrayList<>();

    StubConnection(String slotId) {
      this.slotId = slotId;
    }

    @Override
    public String slotId() {
      return slotId;
    }

    @Override
    public void closeBoth(int code, String reason) {
      closeCodes.add(code);
      closeReasons.add(reason);
    }
  }
}
