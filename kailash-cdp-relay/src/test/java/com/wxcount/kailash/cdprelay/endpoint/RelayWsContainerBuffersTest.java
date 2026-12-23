/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.cdprelay.endpoint;

import com.wxcount.common.exception.InternalErrorException;
import jakarta.servlet.ServletContext;
import jakarta.websocket.server.ServerContainer;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockServletContext;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class RelayWsContainerBuffersTest {

  private static final int MAX_REQUEST_SIZE_BYTES = 8 * 1024 * 1024;

  @Test
  @DisplayName(
      "① real container: ServletContext with ServerContainer → raises receive buffer to the"
          + " configured value")
  void realContainer_setsBufferSize() {
    ServerContainer container = mock(ServerContainer.class);
    ServletContext servletContext = mock(ServletContext.class);
    when(servletContext.getAttribute(ServerContainer.class.getName())).thenReturn(container);

    RelayWsContainerBuffers buffers = new RelayWsContainerBuffers(MAX_REQUEST_SIZE_BYTES);
    buffers.setServletContext(servletContext);
    buffers.afterPropertiesSet();

    verify(container).setDefaultMaxTextMessageBufferSize(MAX_REQUEST_SIZE_BYTES);
  }

  @Test
  @DisplayName(
      "② mock servlet environment (no ServerContainer attribute) → skipped without"
          + " throwing (capability probe)")
  void mockServletEnvironment_skips() {
    RelayWsContainerBuffers buffers = new RelayWsContainerBuffers(MAX_REQUEST_SIZE_BYTES);
    buffers.setServletContext(new MockServletContext());

    assertDoesNotThrow(buffers::afterPropertiesSet);
  }

  @Test
  @DisplayName("③ non-servlet environment (servletContext null) → fail-fast IllegalStateException")
  void noServletContext_failsFast() {
    RelayWsContainerBuffers buffers = new RelayWsContainerBuffers(MAX_REQUEST_SIZE_BYTES);

    assertThatThrownBy(buffers::afterPropertiesSet)
        .isInstanceOf(InternalErrorException.class)
        .hasMessageContaining("ServletContext");
  }
}
