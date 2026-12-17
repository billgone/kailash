/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.cdprelay.endpoint;

import com.wxcount.kailash.cdprelay.core.RelayConnection;
import com.wxcount.kailash.cdprelay.core.RelayManager;
import com.wxcount.kailash.cdprelay.core.UpstreamConnection;
import com.wxcount.kailash.cdprelay.seam.RelayAuthorizer.SlotView;
import com.wxcount.kailash.sdk.relay.CdpRelayHooks;
import java.io.IOException;
import java.net.URI;
import java.util.Map;
import lombok.extern.slf4j.Slf4j;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;
import org.springframework.web.socket.handler.TextWebSocketHandler;

@Slf4j
public final class CdpWebSocketHandler extends TextWebSocketHandler {

  public static final String ATTR_SLOT = "relay.slot";

  public static final String ATTR_HOOKS = "relay.hooks";

  public static final String ATTR_USER = "relay.user";

  public static final String ATTR_TARGET_ID = "relay.targetId";

  public static final String ATTR_RESERVATION = "relay.reservation";

  private static final String ATTR_CONNECTION = "relay.connection";

  private final UpstreamJsonClient upstreamJson;
  private final RelayManager connections;
  private final long maxFrameBytes;

  public CdpWebSocketHandler(
      UpstreamJsonClient upstreamJson, RelayManager connections, long maxFrameBytes) {
    this.upstreamJson = upstreamJson;
    this.connections = connections;
    this.maxFrameBytes = maxFrameBytes;
  }

  @Override
  public void afterConnectionEstablished(WebSocketSession session) {
    Map<String, Object> attributes = session.getAttributes();
    SlotView slot = (SlotView) attributes.get(ATTR_SLOT);
    CdpRelayHooks hooks = (CdpRelayHooks) attributes.get(ATTR_HOOKS);
    String targetId = (String) attributes.get(ATTR_TARGET_ID);

    if (slot == null || hooks == null) {
      log.error(
          "[cdp-relay] session attributes missing relay entries, closing: sessionId={}",
          session.getId());
      releaseReservation(attributes, slot != null ? slot.slotId() : null);
      closeQuietly(session, 1011, "relay handshake state missing");
      return;
    }
    RelayConnection connection =
        new RelayConnection(session, hooks, slot.slotId(), slot.contextId());
    RelayManager.ConnectionReservation reservation =
        (RelayManager.ConnectionReservation) attributes.get(ATTR_RESERVATION);
    try {
      connections.register(
          session,
          connection,
          hooks,
          (String) attributes.get(ATTR_USER),
          slot.expiresAt(),
          reservation);
    } catch (RuntimeException e) {
      log.error(
          "[cdp-relay] connection registration failed, releasing reservation: slotId={} {}",
          slot.slotId(),
          e.toString());
      releaseReservation(attributes, slot.slotId());
      closeQuietly(session, 1011, "relay connection registration failed");
      return;
    }
    attributes.put(ATTR_CONNECTION, connection);
    URI upstreamUri;
    try {
      upstreamUri = resolveUpstreamUri(slot, targetId);
    } catch (ChromeUpstreamException e) {
      log.warn(
          "[cdp-relay] upstream endpoint resolution failed: slotId={} {} ({})",
          slot.slotId(),
          e.getMessage(),
          e.detail(),
          e);
      failBridge(session, attributes, connection, 1011, "upstream endpoint resolution failed");
      return;
    } catch (RuntimeException e) {
      log.error(
          "[cdp-relay] upstream endpoint resolution threw, closing bridge: slotId={} {}",
          slot.slotId(),
          e.toString());
      failBridge(session, attributes, connection, 1011, "upstream endpoint resolution failed");
      return;
    }
    try {
      UpstreamConnection.open(upstreamUri, connection, maxFrameBytes)
          .whenComplete(
              (upstream, error) -> {
                if (error != null) {
                  log.warn(
                      "[cdp-relay] upstream connect failed, closing bridge: slotId={} uri={} {}",
                      slot.slotId(),
                      upstreamUri,
                      error.toString());
                  failBridge(session, attributes, connection, 1011, "upstream connect failed");
                } else {

                  connection.upstreamReady(upstream);
                }
              });
    } catch (RuntimeException e) {
      log.warn(
          "[cdp-relay] upstream connect threw, closing bridge: slotId={} uri={} {}",
          slot.slotId(),
          upstreamUri,
          e.toString());
      failBridge(session, attributes, connection, 1011, "upstream connect failed");
    }
  }

  @Override
  protected void handleTextMessage(WebSocketSession session, TextMessage message) {
    RelayConnection connection = connectionOf(session);
    if (connection != null) {
      connection.onDownstreamText(message.getPayload());
    }
  }

  @Override
  public void handleTransportError(WebSocketSession session, Throwable exception) {
    RelayConnection connection = connectionOf(session);
    log.warn(
        "[cdp-relay] downstream transport error, closing bridge: sessionId={} {}",
        session.getId(),
        exception.toString());
    if (connection != null) {
      failBridge(session, session.getAttributes(), connection, 1011, "downstream transport error");
    } else {
      releaseReservation(session.getAttributes(), null);
      closeQuietly(session, 1011, "downstream transport error");
    }
  }

  @Override
  public void afterConnectionClosed(WebSocketSession session, CloseStatus closeStatus) {
    RelayConnection connection = (RelayConnection) session.getAttributes().get(ATTR_CONNECTION);
    if (connection == null) {
      if (log.isDebugEnabled()) {
        log.debug(
            "[cdp-relay] downstream closed without connection: sessionId={} status={}",
            session.getId(),
            closeStatus);
      }
      releaseReservation(session.getAttributes(), null);
      return;
    }
    connections.unregister(session, connection);
    releaseReservation(session.getAttributes(), connection.slotId());
    connection.closeBoth(closeStatus.getCode(), "client disconnected");
  }

  private void failBridge(
      WebSocketSession session,
      Map<String, Object> attributes,
      RelayConnection connection,
      int code,
      String reason) {
    connections.unregister(session, connection);
    releaseReservation(attributes, connection.slotId());
    connection.closeBoth(code, reason);
  }

  private void releaseReservation(Map<String, Object> attributes, String slotId) {
    Object reservation = attributes.get(ATTR_RESERVATION);
    String resolvedSlotId = slotId;
    if (resolvedSlotId == null && attributes.get(ATTR_SLOT) instanceof SlotView slot) {
      resolvedSlotId = slot.slotId();
    }
    if (resolvedSlotId != null
        && reservation instanceof RelayManager.ConnectionReservation reserved) {
      connections.release(resolvedSlotId, reserved);
    }
  }

  private URI resolveUpstreamUri(SlotView slot, String targetId) {
    if (targetId != null) {
      return URI.create(toWsScheme(slot.chromeHttpBase()) + "/devtools/page/" + targetId);
    }
    return URI.create(upstreamJson.browserWsUrl(slot.chromeHttpBase()));
  }

  private RelayConnection connectionOf(WebSocketSession session) {
    RelayConnection connection = (RelayConnection) session.getAttributes().get(ATTR_CONNECTION);
    if (connection == null) {
      log.error(
          "[cdp-relay] frame on session without connection, closing: sessionId={}",
          session.getId());
      closeQuietly(session, 1011, "relay bridge state missing");
    }
    return connection;
  }

  private static void closeQuietly(WebSocketSession session, int code, String reason) {
    try {
      session.close(new CloseStatus(code, reason));
    } catch (IOException | IllegalStateException e) {
      if (log.isDebugEnabled()) {
        log.debug(
            "[cdp-relay] session close failed (already closed?): sessionId={}, {}",
            session.getId(),
            e.toString());
      }
    }
  }

  private static String toWsScheme(String chromeHttpBase) {
    if (chromeHttpBase.startsWith("https://")) {
      return "wss://" + chromeHttpBase.substring("https://".length());
    }
    if (chromeHttpBase.startsWith("http://")) {
      return "ws://" + chromeHttpBase.substring("http://".length());
    }
    return chromeHttpBase;
  }
}
