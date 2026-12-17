/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.redis.common;

public class CamelliaAdminAuthException extends CamelliaAdminException {

  public CamelliaAdminAuthException(String message) {
    super(401, message);
  }
}
