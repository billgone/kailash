/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.chrome.driver;

import com.wxcount.common.error.SystemErrorCode;
import com.wxcount.common.exception.BaseException;
import com.wxcount.common.exception.InternalErrorException;
import java.time.Duration;

public interface TransientCdpClient extends AutoCloseable {

  static TransientCdpClient open(String chromeHttpBase) {
    return WsTransientCdpClient.open(chromeHttpBase);
  }

  static TransientCdpClient open(
      String chromeHttpBase, Duration connectTimeout, Duration responseTimeout) {
    return WsTransientCdpClient.open(chromeHttpBase, connectTimeout, responseTimeout);
  }

  <T> T send(String method, Object params, Class<T> resultType);

  @Override
  void close();

  final class CdpCommandException extends BaseException {

    public CdpCommandException(String method, String chromeMessage) {
      super(SystemErrorCode.IO_ERROR, "CDP command " + method + " failed: " + chromeMessage);
    }

    @Override
    protected void validateHttpStatus(com.wxcount.common.error.ErrorCode errorCode) {

    }
  }
}
