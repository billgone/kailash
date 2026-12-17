/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.cdprelay.seam;

public interface RelayLifecycle {

  void closeSlot(String slotId, String reason);
}
