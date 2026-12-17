/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.agent.websocket;

import com.wxcount.ijsonrpc.JsonRpcServer;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.socket.config.annotation.WebSocketConfigurer;
import org.springframework.web.socket.config.annotation.WebSocketHandlerRegistry;

@Configuration
public class AgentWebSocketConfig implements WebSocketConfigurer {

  static final String AGENT_WS_PATH = "/api/internal/dataplane/agent-ws";

  private final AgentConnectionRegistry connectionRegistry;

  public AgentWebSocketConfig(AgentConnectionRegistry connectionRegistry) {
    this.connectionRegistry = connectionRegistry;
  }

  @Override
  public void registerWebSocketHandlers(WebSocketHandlerRegistry registry) {
    registry
        .addHandler(connectionRegistry.observingHandler(), AGENT_WS_PATH)
        .addInterceptors(new AgentHandshakeInterceptor(connectionRegistry));
  }
}
