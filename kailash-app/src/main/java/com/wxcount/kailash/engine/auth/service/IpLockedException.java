/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.auth.service;

import com.wxcount.common.exception.UnauthorizedException;
import com.wxcount.kailash.sdk.error.AuthErrorCode;

public class IpLockedException extends UnauthorizedException {

  public IpLockedException() {
    super(AuthErrorCode.BAD_CREDENTIALS);
  }

  public boolean ipLocked() {
    return true;
  }
}
