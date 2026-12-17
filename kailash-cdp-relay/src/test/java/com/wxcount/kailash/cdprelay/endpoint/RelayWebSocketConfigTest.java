/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.cdprelay.endpoint;

import org.junit.jupiter.api.Test;
import org.springframework.web.socket.config.annotation.WebSocketHandlerRegistration;
import org.springframework.web.socket.config.annotation.WebSocketHandlerRegistry;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class RelayWebSocketConfigTest {

  @Test
  void registersWebSocketHandlerWithCorrectPathAndInterceptor() {
    CdpWebSocketHandler handler = mock(CdpWebSocketHandler.class);
    CdpHandshakeInterceptor interceptor = mock(CdpHandshakeInterceptor.class);
    RelayWebSocketConfig config = new RelayWebSocketConfig(handler, interceptor);

    @SuppressWarnings("unchecked")
    WebSocketHandlerRegistry registry = mock(WebSocketHandlerRegistry.class);
    @SuppressWarnings("unchecked")
    WebSocketHandlerRegistration registration = mock(WebSocketHandlerRegistration.class);
    when(registry.addHandler(handler, "/api/slots/{slotId}/cdp")).thenReturn(registration);

    config.registerWebSocketHandlers(registry);

    verify(registry).addHandler(handler, "/api/slots/{slotId}/cdp");
    verify(registration).addInterceptors(interceptor);
  }
}
