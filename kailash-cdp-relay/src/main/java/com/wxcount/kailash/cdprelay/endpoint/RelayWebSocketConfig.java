/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.cdprelay.endpoint;

import org.springframework.web.socket.config.annotation.WebSocketConfigurer;
import org.springframework.web.socket.config.annotation.WebSocketHandlerRegistry;

public final class RelayWebSocketConfig implements WebSocketConfigurer {

  private final CdpWebSocketHandler handler;
  private final CdpHandshakeInterceptor interceptor;

  public RelayWebSocketConfig(CdpWebSocketHandler handler, CdpHandshakeInterceptor interceptor) {
    this.handler = handler;
    this.interceptor = interceptor;
  }

  @Override
  public void registerWebSocketHandlers(WebSocketHandlerRegistry registry) {
    registry.addHandler(handler, "/api/slots/{slotId}/cdp").addInterceptors(interceptor);
  }
}
