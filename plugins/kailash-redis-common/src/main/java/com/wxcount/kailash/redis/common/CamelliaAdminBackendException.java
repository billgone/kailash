/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.redis.common;

public class CamelliaAdminBackendException extends CamelliaAdminException {

  public CamelliaAdminBackendException(String message) {
    super(502, message);
  }

  public CamelliaAdminBackendException(String message, Throwable cause) {
    super(-1, message, cause);
  }
}
