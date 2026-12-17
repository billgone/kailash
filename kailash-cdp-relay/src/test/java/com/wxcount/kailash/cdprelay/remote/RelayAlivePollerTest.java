/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.cdprelay.remote;

import com.wxcount.common.exception.ServiceUnavailableException;
import com.wxcount.kailash.cdprelay.core.RelayConnection;
import com.wxcount.kailash.cdprelay.core.RelayManager;
import com.wxcount.kailash.sdk.error.KailashErrorCode;
import com.wxcount.kailash.sdk.relay.CdpRelayHooks;
import java.net.InetSocketAddress;
import java.time.Duration;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.web.socket.WebSocketSession;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class RelayAlivePollerTest {

  private static final CdpRelayHooks HOOKS = mock(CdpRelayHooks.class);

  @Test
  @DisplayName(
      "alive returns only slot-a: slot-b closed with slot released, slot-a stays connected")
  void pollOnceClosesVanishedSlots() {
    RelayManager manager = new RelayManager(4);
    RelayConnection slotA = connection("slot-a");
    RelayConnection slotB = connection("slot-b");
    register(manager, slotA);
    register(manager, slotB);
    FakeDataplaneClient client = new FakeDataplaneClient(Set.of("slot-a"), null);
    RelayAlivePoller poller = new RelayAlivePoller(manager, client);

    poller.pollOnce();

    assertThat(client.aliveCalls).isEqualTo(1);
    assertThat(client.requestedSlotIds).containsExactlyInAnyOrder("slot-a", "slot-b");

    verify(slotA, never()).closeBoth( anyInt(), anyString());

    verify(slotB).closeBoth(1000, "slot released");
  }

  @Test
  @DisplayName(
      "control plane 503: round skipped without propagating, both existing bridges stay connected")
  void pollOnceSkipsOnControlPlaneFailure() {
    RelayManager manager = new RelayManager(4);
    RelayConnection slotA = connection("slot-a");
    RelayConnection slotB = connection("slot-b");
    register(manager, slotA);
    register(manager, slotB);
    ServiceUnavailableException failure =
        new ServiceUnavailableException(KailashErrorCode.SERVICE_UNAVAILABLE, "control plane down");
    FakeDataplaneClient client = new FakeDataplaneClient(Set.of(), failure);
    RelayAlivePoller poller = new RelayAlivePoller(manager, client);

    assertThatCode(poller::pollOnce).doesNotThrowAnyException();

    assertThat(client.aliveCalls).isEqualTo(1);

    verify(slotA, never()).closeBoth( anyInt(), anyString());

    verify(slotB, never()).closeBoth( anyInt(), anyString());

  }

  @Test
  @DisplayName("no local bridges at all: control plane alive not called")
  void pollOnceNoopWhenEmpty() {
    FakeDataplaneClient client = new FakeDataplaneClient(Set.of(), null);
    RelayAlivePoller poller = new RelayAlivePoller(new RelayManager(4), client);

    poller.pollOnce();

    assertThat(client.aliveCalls).isZero();
  }

  private static RelayConnection connection(String slotId) {
    RelayConnection connection = mock(RelayConnection.class);
    when(connection.slotId()).thenReturn(slotId);
    return connection;
  }

  private static void register(RelayManager manager, RelayConnection connection) {
    RelayManager.ConnectionReservation reservation =
        manager.tryReserve(connection.slotId(), "relay-user").orElseThrow();
    manager.register(
        session(), connection, HOOKS, "relay-user", Instant.now().plusSeconds(600), reservation);
  }

  private static WebSocketSession session() {
    WebSocketSession session = mock(WebSocketSession.class);
    when(session.getRemoteAddress()).thenReturn(new InetSocketAddress("10.0.0.7", 49152));
    return session;
  }

  private static final class FakeDataplaneClient extends DataplaneClient {

    private final Set<String> alive;
    private final RuntimeException failure;
    private int aliveCalls;
    private Collection<String> requestedSlotIds;

    FakeDataplaneClient(Set<String> alive, RuntimeException failure) {
      super("http://127.0.0.1", "service-token", null, null, Duration.ofSeconds(1));
      this.alive = alive;
      this.failure = failure;
    }

    @Override
    public Set<String> alive(Collection<String> slotIds) {
      aliveCalls++;
      requestedSlotIds = List.copyOf(slotIds);
      if (failure != null) {
        throw failure;
      }
      return alive;
    }
  }
}
