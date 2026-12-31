/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.slot.service;

import com.wxcount.common.error.SystemErrorCode;
import com.wxcount.common.exception.InternalErrorException;
import com.wxcount.kailash.sdk.driver.AcquireResult;

public final class AcquireRecoveryException extends InternalErrorException {

  private static final long serialVersionUID = 1L;

  private final transient AcquireResult acquireResult;

  public AcquireRecoveryException(AcquireResult acquireResult) {
    super(
        SystemErrorCode.ILLEGAL_STATE,
        "agent acquire cleanup failed; real resource write-back attached");
    this.acquireResult = acquireResult;
  }

  public AcquireResult acquireResult() {
    return acquireResult;
  }
}
