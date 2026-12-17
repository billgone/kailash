/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.cdprelay.endpoint;

import com.wxcount.common.exception.BaseException;
import com.wxcount.kailash.cdprelay.core.RelayManager;
import com.wxcount.kailash.cdprelay.seam.RelayAuthorizer.SlotView;
import com.wxcount.kailash.sdk.auth.AuthContext;
import com.wxcount.kailash.sdk.relay.CdpRelayHooks;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.server.ServerHttpRequest;
import org.springframework.http.server.ServerHttpResponse;
import org.springframework.http.server.ServletServerHttpRequest;
import org.springframework.web.socket.WebSocketHandler;
import org.springframework.web.socket.server.HandshakeInterceptor;
import org.springframework.web.util.UriComponentsBuilder;
import org.springframework.web.util.UriTemplate;

@Slf4j
public final class CdpHandshakeInterceptor implements HandshakeInterceptor {

  private static final UriTemplate WS_PATH_TEMPLATE = new UriTemplate("/api/slots/{slotId}/cdp");
  private static final String ATTR_HANDSHAKE_RESERVATION =
      CdpHandshakeInterceptor.class.getName() + ".reservation";
  private static final String HEADER_WEBSOCKET_KEY = "Sec-WebSocket-Key";
  private static final String HEADER_WEBSOCKET_VERSION = "Sec-WebSocket-Version";

  private final RelaySeams seams;
  private final CdpTargetCatalog targetCatalog;
  private final RelayManager connections;

  public CdpHandshakeInterceptor(
      RelaySeams seams, CdpTargetCatalog targetCatalog, RelayManager connections) {
    this.seams = seams;
    this.targetCatalog = targetCatalog;
    this.connections = connections;
  }

  @Override
  public boolean beforeHandshake(
      ServerHttpRequest request,
      ServerHttpResponse response,
      WebSocketHandler wsHandler,
      Map<String, Object> attributes) {
    String slotId = WS_PATH_TEMPLATE.match(request.getURI().getPath()).get("slotId");
    if (slotId == null) {
      response.setStatusCode(HttpStatus.NOT_FOUND);
      return false;
    }
    if (!validateHandshakeProtocol(request, response, slotId)) {
      return false;
    }
    String targetId = extractTargetId(request);
    if (targetId != null && targetId.isBlank()) {
      log.warn("[cdp-relay] handshake rejected: blank targetId: slotId={}", slotId);
      response.setStatusCode(HttpStatus.BAD_REQUEST);
      return false;
    }
    try {
      SlotView slot = seams.authorize(slotId);
      CdpRelayHooks hooks = seams.hooksResolver().apply(slot.category());
      if (hooks == null) {
        log.warn(
            "[cdp-relay] handshake rejected: category has no CDP capability: slotId={} category={}",
            slotId,
            slot.category());
        response.setStatusCode(HttpStatus.NOT_IMPLEMENTED);
        return false;
      }
      if (targetId != null && !ownsTarget(slot, targetId)) {
        log.warn(
            "[cdp-relay] handshake rejected: targetId outside slot: slotId={} targetId={}",
            slotId,
            targetId);
        response.setStatusCode(HttpStatus.NOT_FOUND);
        return false;
      }
      String username = AuthContext.get().username();
      attributes.put(CdpWebSocketHandler.ATTR_SLOT, slot);
      attributes.put(CdpWebSocketHandler.ATTR_HOOKS, hooks);
      attributes.put(CdpWebSocketHandler.ATTR_USER, username);
      attributes.put(CdpWebSocketHandler.ATTR_TARGET_ID, targetId);
      if (!(request instanceof ServletServerHttpRequest servletRequest)) {
        log.error("[cdp-relay] relay requires a servlet websocket request");
        response.setStatusCode(HttpStatus.SERVICE_UNAVAILABLE);
        return false;
      }
      Optional<RelayManager.ConnectionReservation> reserved =
          connections.tryReserve(slotId, username);
      if (reserved.isEmpty()) {
        int current = connections.connectionCount(slotId);
        int limit = connections.maxConnectionsPerSlot();
        log.warn(
            "[cdp-relay] handshake rejected: slot connection limit reached:"
                + " slotId={} user={} current={} limit={}",
            slotId,
            username,
            current,
            limit);
        response.setStatusCode(HttpStatus.TOO_MANY_REQUESTS);
        return false;
      }
      RelayManager.ConnectionReservation reservation = reserved.orElseThrow();
      attributes.put(CdpWebSocketHandler.ATTR_RESERVATION, reservation);
      servletRequest.getServletRequest().setAttribute(ATTR_HANDSHAKE_RESERVATION, reservation);
      log.info(
          "[cdp-relay] handshake allowed: slotId={} user={} targetId={}",
          slotId,
          username,
          targetId);
      return true;
    } catch (ChromeUpstreamException e) {

      log.warn(
          "[cdp-relay] handshake upstream failure: slotId={} {} ({})",
          slotId,
          e.getMessage(),
          e.detail(),
          e);
      response.setStatusCode(HttpStatus.BAD_GATEWAY);
      return false;
    } catch (BaseException e) {
      log.info(
          "[cdp-relay] handshake denied: slotId={} status={} reason={}",
          slotId,
          e.getHttpStatus(),
          e.toString());
      response.setStatusCode(HttpStatusCode.valueOf(e.getHttpStatus()));
      return false;
    }
  }

  @Override
  @SuppressWarnings("PMD.UncommentedEmptyMethodBody")
  public void afterHandshake(
      ServerHttpRequest request,
      ServerHttpResponse response,
      WebSocketHandler wsHandler,
      Exception exception) {
    if (exception == null) {
      return;
    }
    String path = request.getURI().getPath();
    String slotId = WS_PATH_TEMPLATE.match(path).get("slotId");
    if (slotId == null) {
      return;
    }
    Object reservation =
        request instanceof ServletServerHttpRequest servletRequest
            ? servletRequest.getServletRequest().getAttribute(ATTR_HANDSHAKE_RESERVATION)
            : null;
    if (reservation instanceof RelayManager.ConnectionReservation connectionReservation) {
      connections.release(slotId, connectionReservation);
    }
    log.warn(
        "[cdp-relay] websocket handshake failed after reservation: slotId={} {}",
        slotId,
        exception.toString());
  }

  private boolean validateHandshakeProtocol(
      ServerHttpRequest request, ServerHttpResponse response, String slotId) {
    HttpHeaders headers = request.getHeaders();
    if (!HttpMethod.GET.equals(request.getMethod())) {
      log.warn("[cdp-relay] handshake rejected: method is not GET: slotId={}", slotId);
      response.setStatusCode(HttpStatus.METHOD_NOT_ALLOWED);
      response.getHeaders().set(HttpHeaders.ALLOW, HttpMethod.GET.name());
      return false;
    }
    String upgrade = headers.getUpgrade();
    List<String> connection = headers.get(HttpHeaders.CONNECTION);
    boolean validConnection =
        connection != null
            && connection.size() == 1
            && ("Upgrade".equals(connection.get(0)) || "upgrade".equals(connection.get(0)));
    if (!"WebSocket".equalsIgnoreCase(upgrade) || !validConnection) {
      log.warn(
          "[cdp-relay] handshake rejected: missing websocket upgrade headers: slotId={}", slotId);
      response.setStatusCode(HttpStatus.BAD_REQUEST);
      return false;
    }
    String key = headers.getFirst(HEADER_WEBSOCKET_KEY);
    if (!isValidWebSocketKey(key)) {
      log.warn("[cdp-relay] handshake rejected: invalid websocket key: slotId={}", slotId);
      response.setStatusCode(HttpStatus.BAD_REQUEST);
      return false;
    }
    String version = headers.getFirst(HEADER_WEBSOCKET_VERSION);
    if (!"13".equals(version)) {
      log.warn(
          "[cdp-relay] handshake rejected: unsupported websocket version: slotId={} version={}",
          slotId,
          version);
      response.setStatusCode(HttpStatus.UPGRADE_REQUIRED);
      response.getHeaders().set(HEADER_WEBSOCKET_VERSION, "13");
      return false;
    }
    return true;
  }

  private static boolean isValidWebSocketKey(String key) {
    if (key == null || key.isBlank()) {
      return false;
    }
    try {
      return Base64.getDecoder().decode(key).length == 16;
    } catch (IllegalArgumentException e) {
      return false;
    }
  }

  private boolean ownsTarget(SlotView slot, String targetId) {
    return targetCatalog.slotTargets(slot.chromeHttpBase(), slot.contextId()).stream()
        .anyMatch(targetInfo -> targetId.equals(targetInfo.path("targetId").asString(null)));
  }

  private static String extractTargetId(ServerHttpRequest request) {
    return UriComponentsBuilder.fromUri(request.getURI())
        .build()
        .getQueryParams()
        .getFirst("targetId");
  }
}
