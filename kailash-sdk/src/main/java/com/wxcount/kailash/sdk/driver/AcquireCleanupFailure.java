/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.sdk.driver;

import com.wxcount.common.error.SystemErrorCode;
import com.wxcount.common.exception.InternalErrorException;

/**
 * Recovery marker attached as a suppressed exception when snapshot composition created a real
 * resource but its local cleanup also failed.
 *
 * <p>The original exception remains the failure seen by the caller. This marker only carries the
 * real acquire write-back to the agent executor so the FAILED response can include {@code
 * acquireRecovery}; the control plane then persists it before retrying cleanup with the real
 * resource identity.
 */
public final class AcquireCleanupFailure extends InternalErrorException {

  private static final long serialVersionUID = 1L;

  private final transient AcquireResult acquireResult;

  public AcquireCleanupFailure(AcquireResult acquireResult) {
    super(
        SystemErrorCode.ILLEGAL_STATE, "acquire cleanup failed; real resource write-back attached");
    this.acquireResult = acquireResult;
  }

  public AcquireResult acquireResult() {
    return acquireResult;
  }
}
