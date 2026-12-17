/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.cdprelay.endpoint;

import com.wxcount.common.error.SystemErrorCode;
import com.wxcount.common.exception.InternalErrorException;
import jakarta.servlet.ServletContext;
import jakarta.websocket.server.ServerContainer;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.InitializingBean;
import org.springframework.web.context.ServletContextAware;

@Slf4j
public final class RelayWsContainerBuffers implements ServletContextAware, InitializingBean {

  private final int maxTextMessageBufferSize;
  private ServletContext servletContext;

  public RelayWsContainerBuffers(int maxTextMessageBufferSize) {
    this.maxTextMessageBufferSize = maxTextMessageBufferSize;
  }

  @Override
  public void setServletContext(ServletContext servletContext) {
    this.servletContext = servletContext;
  }

  @Override
  public void afterPropertiesSet() {
    if (servletContext == null) {

      throw new InternalErrorException(
          SystemErrorCode.ILLEGAL_STATE, "RelayWsContainerBuffers requires a ServletContext");
    }
    Object container = servletContext.getAttribute(ServerContainer.class.getName());
    if (!(container instanceof ServerContainer serverContainer)) {
      if (log.isDebugEnabled()) {
        log.debug(
            "[cdp-relay] no jakarta websocket ServerContainer in ServletContext (mock servlet"
                + " environment?), skip receive-buffer config");
      }
      return;
    }
    serverContainer.setDefaultMaxTextMessageBufferSize(maxTextMessageBufferSize);
  }
}
