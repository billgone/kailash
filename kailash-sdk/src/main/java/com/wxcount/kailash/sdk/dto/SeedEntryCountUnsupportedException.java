/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.sdk.dto;

import com.wxcount.common.error.SystemErrorCode;
import com.wxcount.common.exception.InternalErrorException;

/**
 * A plugin seed specification has not implemented the required entry-count contract.
 *
 * <p>This is a plugin migration defect, not invalid client input. The default {@link
 * SeedSpec#seedEntryCount()} throws this exception so older plugins fail explicitly instead of
 * throwing {@code AbstractMethodError} or silently bypassing the entry limit.
 */
public class SeedEntryCountUnsupportedException extends InternalErrorException {

  /**
   * @param message migration details identifying the plugin class and category
   */
  public SeedEntryCountUnsupportedException(String message) {
    super(SystemErrorCode.ILLEGAL_STATE, message);
  }
}
