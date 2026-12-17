/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.agent.websocket;

import com.wxcount.ijsonrpc.JsonRpcServerHandler;
import com.wxcount.kailash.sdk.auth.AuthContext;
import com.wxcount.kailash.sdk.auth.UserRole;
import java.net.URI;
import java.util.HashMap;
import java.util.Map;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.server.ServerHttpRequest;
import org.springframework.http.server.ServerHttpResponse;
import org.springframework.web.socket.WebSocketHandler;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class AgentHandshakeInterceptorTest {

  private final AgentConnectionRegistry connectionRegistry = mock(AgentConnectionRegistry.class);
  private final AgentHandshakeInterceptor interceptor =
      new AgentHandshakeInterceptor(connectionRegistry);

  private final ServerHttpRequest request = mock(ServerHttpRequest.class);
  private final ServerHttpResponse response = mock(ServerHttpResponse.class);
  private final WebSocketHandler wsHandler = mock(WebSocketHandler.class);
  private final Map<String, Object> attributes = new HashMap<>();

  AgentHandshakeInterceptorTest() {
    when(request.getURI()).thenReturn(URI.create("ws://localhost/api/internal/dataplane/agent-ws"));
  }

  @AfterEach
  void clearThreadContext() {
    AuthContext.clear();
  }

  private static void authenticateAs(UserRole role) {
    AuthContext.set(new AuthContext.CurrentUser("uid-1", "agent-a", role, null));
  }

  @Test
  void beforeHandshake_agentRole_allowedAndRegistersIdentity() {
    authenticateAs(UserRole.AGENT);

    boolean allowed = interceptor.beforeHandshake(request, response, wsHandler, attributes);

    assertThat(allowed).isTrue();
    assertThat(attributes).containsEntry(JsonRpcServerHandler.ATTR_CONNECTION_KEY, "agent-a");
    verify(connectionRegistry).principalConnected(AuthContext.get());
  }

  @Test
  void beforeHandshake_rootRole_allowed() {
    authenticateAs(UserRole.ROOT);

    assertThat(interceptor.beforeHandshake(request, response, wsHandler, attributes)).isTrue();
    verify(connectionRegistry).principalConnected(any());
  }

  @Test
  void beforeHandshake_userRole_rejected403() {
    authenticateAs(UserRole.USER);

    boolean allowed = interceptor.beforeHandshake(request, response, wsHandler, attributes);

    assertThat(allowed).isFalse();
    verify(response).setStatusCode(HttpStatus.FORBIDDEN);
    verify(connectionRegistry, never()).principalConnected(any());
  }

  @Test
  void beforeHandshake_noContext_rejected401() {
    boolean allowed = interceptor.beforeHandshake(request, response, wsHandler, attributes);

    assertThat(allowed).isFalse();
    verify(response).setStatusCode(HttpStatus.UNAUTHORIZED);
    verify(connectionRegistry, never()).principalConnected(any());
  }

  @Test
  void afterHandshake_withException_unregistersIdentity() {
    authenticateAs(UserRole.AGENT);

    interceptor.afterHandshake(request, response, wsHandler, new IllegalStateException("boom"));

    verify(connectionRegistry).principalHandshakeFailed("agent-a");
  }

  @Test
  void afterHandshake_success_noCleanup() {
    interceptor.afterHandshake(request, response, wsHandler, null);

    verify(connectionRegistry, never()).principalHandshakeFailed(any());
  }
}
