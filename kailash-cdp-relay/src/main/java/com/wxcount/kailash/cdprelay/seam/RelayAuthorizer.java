/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.cdprelay.seam;

import java.time.Instant;

public interface RelayAuthorizer {

  SlotView authorize(String slotId);

  record SlotView(
      String slotId,
      String category,
      String contextId,
      String instanceName,
      String chromeHttpBase,
      Instant expiresAt) {}
}
