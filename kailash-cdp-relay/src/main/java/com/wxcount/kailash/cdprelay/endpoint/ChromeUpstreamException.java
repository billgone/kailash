/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.cdprelay.endpoint;

import com.wxcount.common.error.ErrorCode;
import com.wxcount.common.error.SystemErrorCode;
import com.wxcount.common.exception.BaseException;

final class ChromeUpstreamException extends BaseException {

  private final String detail;

  ChromeUpstreamException(String message, String detail, Throwable cause) {
    super(SystemErrorCode.IO_ERROR, message, cause);
    this.detail = detail;
  }

  @Override
  protected void validateHttpStatus(ErrorCode errorCode) {

  }

  String detail() {
    return detail;
  }
}
