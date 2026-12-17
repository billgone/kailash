/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.sdk.spi;

import com.wxcount.common.error.SystemErrorCode;

/**
 * The snapshot payload does not exist (the ref was never written, has been deleted, or the data
 * directory was wiped) — drivers translate it into each category's existing "snapshot not found"
 * error code, keeping the consumer-facing error shape unchanged. Error code is {@code
 * sys.resource_not_found} (404).
 *
 * @author kailash-sdk
 * @since 0.2.13
 */
public class SnapshotNotFoundException extends SnapshotStoreException {

  public SnapshotNotFoundException(String snapshotRef) {
    super(SystemErrorCode.RESOURCE_NOT_FOUND, "snapshot payload not found, ref=" + snapshotRef);
  }
}
