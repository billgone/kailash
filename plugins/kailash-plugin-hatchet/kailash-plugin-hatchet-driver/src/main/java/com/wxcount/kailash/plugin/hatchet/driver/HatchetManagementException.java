/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.hatchet.driver;

import com.wxcount.common.error.SystemErrorCode;
import com.wxcount.common.exception.InternalErrorException;

public class HatchetManagementException extends InternalErrorException {

  private static final long serialVersionUID = 1L;

  private final Integer status;

  public HatchetManagementException(String message) {
    this(message, null, null);
  }

  public HatchetManagementException(String message, Throwable cause) {
    this(message, null, cause);
  }

  public HatchetManagementException(String message, Integer status) {
    this(message, status, null);
  }

  public HatchetManagementException(String message, Integer status, Throwable cause) {

    super(SystemErrorCode.INTERNAL_ERROR, message, cause);
    this.status = status;
  }

  public Integer getStatus() {
    return status;
  }

  public boolean isNotFound() {
    return status != null && status == 404;
  }
}
