/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.sdk.spi;

import com.wxcount.common.error.ErrorCode;
import com.wxcount.common.error.SystemErrorCode;
import com.wxcount.common.exception.BaseException;

/**
 * Base exception for SnapshotStore operation failures ({@link BaseException} descendant — the
 * drivers' snapshot/restore paths must not let checked exceptions pollute the SPI signatures).
 *
 * <p>Default error code is {@link SystemErrorCode#IO_ERROR} (payload read/write/delete are local
 * filesystem operations); subclasses may override it — {@link SnapshotNotFoundException} carries
 * {@code sys.resource_not_found}.
 *
 * @author kailash-sdk
 * @since 0.2.13
 */
public class SnapshotStoreException extends BaseException {

  public SnapshotStoreException(String message) {
    super(SystemErrorCode.IO_ERROR, message);
  }

  public SnapshotStoreException(String message, Throwable cause) {
    super(SystemErrorCode.IO_ERROR, message, cause);
  }

  /** Subclass escape hatch to carry a more specific error code (e.g. 404 for "not found"). */
  protected SnapshotStoreException(ErrorCode errorCode, String message) {
    super(errorCode, message);
  }

  /**
   * A cross-status exception family: this class defaults to {@code sys.io_error} (500) and
   * subclasses may carry other statuses (such as the {@code sys.resource_not_found} 404 of {@link
   * SnapshotNotFoundException}) — there is no unified range constraint; an explicit declaration is
   * not validated ({@link BaseException}'s abstract method requires subclasses to declare the
   * validation semantics, since wxcount-java 0.3.25).
   */
  @Override
  protected void validateHttpStatus(ErrorCode errorCode) {

  }
}
