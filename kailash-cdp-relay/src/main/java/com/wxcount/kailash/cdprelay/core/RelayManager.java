/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.cdprelay.core;

import com.wxcount.common.error.SystemErrorCode;
import com.wxcount.common.exception.InternalErrorException;
import com.wxcount.kailash.cdprelay.seam.RelayLifecycle;
import com.wxcount.kailash.sdk.relay.CdpRelayHooks;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.stream.Collectors;
import lombok.extern.slf4j.Slf4j;
import org.springframework.web.socket.WebSocketSession;

@Slf4j
public final class RelayManager implements RelayLifecycle {

  private final ConcurrentMap<String, SlotState> slots = new ConcurrentHashMap<>();
  private final int maxConnectionsPerSlot;

  public RelayManager(int maxConnectionsPerSlot) {
    if (maxConnectionsPerSlot < 1) {
      throw new InternalErrorException(
          SystemErrorCode.CONFIGURATION_ERROR,
          "maxConnectionsPerSlot must be at least 1, got: " + maxConnectionsPerSlot);
    }
    this.maxConnectionsPerSlot = maxConnectionsPerSlot;
  }

  public int maxConnectionsPerSlot() {
    return maxConnectionsPerSlot;
  }

  public Optional<ConnectionReservation> tryReserve(String slotId, String user) {
    ConnectionReservation[] reserved = new ConnectionReservation[1];
    slots.compute(
        slotId,
        (key, state) -> {
          SlotState current = state != null ? state : new SlotState();
          if (current.occupiedCount() >= maxConnectionsPerSlot) {
            return current;
          }
          ConnectionReservation reservation = new ConnectionReservation();
          current.reservations().add(reservation);
          reserved[0] = reservation;
          return current;
        });
    if (reserved[0] != null && log.isDebugEnabled()) {
      log.debug("[cdp-relay] connection reserved: slotId={} user={}", slotId, user);
    }
    return Optional.ofNullable(reserved[0]);
  }

  public void release(String slotId, ConnectionReservation reservation) {
    slots.computeIfPresent(
        slotId,
        (key, state) -> {
          state.reservations().remove(reservation);
          return state.isEmpty() ? null : state;
        });
  }

  public void register(
      WebSocketSession session,
      ManagedConnection connection,
      CdpRelayHooks hooks,
      String user,
      Instant expiresAt,
      ConnectionReservation reservation) {
    String slotId = connection.slotId();
    String hooksLabel = hooks.getClass().getName();
    slots.compute(
        slotId,
        (key, state) -> {
          if (state == null || !state.reservations().remove(reservation)) {
            throw new InternalErrorException(
                SystemErrorCode.CONFIGURATION_ERROR,
                "relay connection has no active reservation: slotId=" + slotId);
          }
          state
              .open()
              .add(new OpenConnection(connection, user, hooksLabel, Instant.now(), expiresAt));
          return state;
        });
    log.info(
        "[cdp-relay] open slotId={} user={} remote={} hooks={}",
        slotId,
        user,
        session.getRemoteAddress(),
        hooksLabel);
  }

  public void unregister(WebSocketSession session, ManagedConnection connection) {
    OpenConnection open = take(connection.slotId(), connection);
    if (open == null) {
      if (log.isDebugEnabled()) {
        log.debug("[cdp-relay] unregister of unknown connection: slotId={}", connection.slotId());
      }
      return;
    }
    log.info(
        "[cdp-relay] close slotId={} user={} remote={} hooks={} lifetimeMs={}",
        open.connection().slotId(),
        open.user(),
        session.getRemoteAddress(),
        open.hooksLabel(),
        Duration.between(open.openedAt(), Instant.now()).toMillis());
  }

  @Override
  public void closeSlot(String slotId, String reason) {
    SlotState state = slots.get(slotId);
    if (state == null || state.open().isEmpty()) {
      if (log.isDebugEnabled()) {
        log.debug(
            "[cdp-relay] closeSlot with no live connections: slotId={} reason={}", slotId, reason);
      }
      return;
    }
    List<OpenConnection> snapshot =
        List.copyOf(state.open());
    for (OpenConnection entry : snapshot) {
      entry.connection().closeBoth(1000, reason);
    }
    log.info(
        "[cdp-relay] closeSlot slotId={} reason={} connections={}",
        slotId,
        reason,
        snapshot.size());
  }

  public int connectionCount(String slotId) {
    SlotState state = slots.get(slotId);
    return state == null ? 0 : state.occupiedCount();
  }

  public Set<String> activeSlotIds() {
    return slots.entrySet().stream()
        .filter(entry -> !entry.getValue().open().isEmpty())
        .map(Map.Entry::getKey)
        .collect(Collectors.toUnmodifiableSet());
  }

  public int closeExpired(Instant now) {
    int closed = 0;
    for (Map.Entry<String, SlotState> entry : slots.entrySet()) {
      boolean expired =
          entry.getValue().open().stream().anyMatch(oc -> oc.expiresAt().isBefore(now));
      if (expired) {
        closeSlot(entry.getKey(), "ttl expired");
        closed++;
      }
    }
    return closed;
  }

  @SuppressWarnings("PMD.CompareObjectsWithEquals")
  private OpenConnection take(String slotId, ManagedConnection connection) {
    OpenConnection[] removed = new OpenConnection[1];
    slots.compute(
        slotId,
        (key, state) -> {
          if (state == null) {
            return null;
          }
          state
              .open()
              .removeIf(
                  entry -> {
                    boolean match = entry.connection() == connection;
                    if (match) {
                      removed[0] = entry;
                    }
                    return match;
                  });
          return state.isEmpty() ? null : state;
        });
    return removed[0];
  }

  public static final class ConnectionReservation {
    private ConnectionReservation() {}
  }

  private static final class SlotState {
    private final Set<ConnectionReservation> reservations = ConcurrentHashMap.newKeySet();
    private final Set<OpenConnection> open = ConcurrentHashMap.newKeySet();

    private Set<ConnectionReservation> reservations() {
      return reservations;
    }

    private Set<OpenConnection> open() {
      return open;
    }

    private int occupiedCount() {
      return reservations.size() + open.size();
    }

    private boolean isEmpty() {
      return reservations.isEmpty() && open.isEmpty();
    }
  }

  private record OpenConnection(
      ManagedConnection connection,
      String user,
      String hooksLabel,
      Instant openedAt,
      Instant expiresAt) {}
}
