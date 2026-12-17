/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.redis.common;

import com.wxcount.common.error.SystemErrorCode;
import com.wxcount.common.exception.InternalErrorException;

public class CamelliaAdminException extends InternalErrorException {

  private final int httpStatus;

  public CamelliaAdminException(int httpStatus, String message) {
    this(httpStatus, message, null);
  }

  public CamelliaAdminException(int httpStatus, String message, Throwable cause) {
    super(SystemErrorCode.ILLEGAL_STATE, "[" + httpStatus + "] " + message, cause);
    this.httpStatus = httpStatus;
  }

  public int httpStatus() {
    return httpStatus;
  }
}
