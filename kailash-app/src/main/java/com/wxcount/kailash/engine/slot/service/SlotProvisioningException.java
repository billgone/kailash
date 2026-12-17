/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.slot.service;

import com.wxcount.common.error.ErrorCode;
import com.wxcount.common.error.SystemErrorCode;
import com.wxcount.common.exception.BaseException;

public class SlotProvisioningException extends BaseException {

  private static final long serialVersionUID = 1L;

  private final RuntimeException failure;

  public SlotProvisioningException(RuntimeException failure) {
    super(SystemErrorCode.ILLEGAL_STATE, failure);
    this.failure = failure;
  }

  public RuntimeException failure() {
    return failure;
  }

  @Override
  protected void validateHttpStatus(ErrorCode errorCode) {

  }
}
