/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.agent.websocket;

import com.wxcount.common.exception.UnauthorizedException;
import com.wxcount.ijsonrpc.JsonRpcServerHandler;
import com.wxcount.kailash.sdk.auth.AuthContext;
import com.wxcount.kailash.sdk.auth.UserRole;
import java.util.Map;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.http.server.ServerHttpRequest;
import org.springframework.http.server.ServerHttpResponse;
import org.springframework.web.socket.WebSocketHandler;
import org.springframework.web.socket.server.HandshakeInterceptor;

@Slf4j
public final class AgentHandshakeInterceptor implements HandshakeInterceptor {

  private final AgentConnectionRegistry connectionRegistry;

  public AgentHandshakeInterceptor(AgentConnectionRegistry connectionRegistry) {
    this.connectionRegistry = connectionRegistry;
  }

  @Override
  public boolean beforeHandshake(
      ServerHttpRequest request,
      ServerHttpResponse response,
      WebSocketHandler wsHandler,
      Map<String, Object> attributes) {
    AuthContext.CurrentUser current;
    try {

      current = AuthContext.get();
    } catch (UnauthorizedException e) {
      log.warn("[agent-ws] handshake denied: no authenticated context, path={}", request.getURI());
      response.setStatusCode(HttpStatus.UNAUTHORIZED);
      return false;
    }
    if (current.role() != UserRole.AGENT && current.role() != UserRole.ROOT) {
      log.warn(
          "[agent-ws] handshake denied: role={} username={}", current.role(), current.username());
      response.setStatusCode(HttpStatus.FORBIDDEN);
      return false;
    }
    attributes.put(JsonRpcServerHandler.ATTR_CONNECTION_KEY, current.username());
    connectionRegistry.principalConnected(current);
    log.info(
        "[agent-ws] handshake allowed: agentId={}, role={}", current.username(), current.role());
    return true;
  }

  @Override
  public void afterHandshake(
      ServerHttpRequest request,
      ServerHttpResponse response,
      WebSocketHandler wsHandler,
      Exception exception) {
    if (exception == null) {
      return;
    }
    AuthContext.CurrentUser current;
    try {
      current = AuthContext.get();
    } catch (UnauthorizedException e) {
      log.warn(
          "[agent-ws] failed-handshake cleanup skipped: no authenticated context, path={}",
          request.getURI());
      return;
    }
    connectionRegistry.principalHandshakeFailed(current.username());
    log.warn(
        "[agent-ws] handshake failed after acceptance, identity unregistered, agentId={},"
            + " path={}, err={}",
        current.username(),
        request.getURI(),
        exception.toString());
  }
}
