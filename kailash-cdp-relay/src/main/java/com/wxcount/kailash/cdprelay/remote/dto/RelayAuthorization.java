/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.cdprelay.remote.dto;

import com.wxcount.kailash.cdprelay.seam.RelayAuthorizer;
import com.wxcount.kailash.sdk.auth.UserRole;
import java.time.Instant;

public record RelayAuthorization(
    String slotId,
    String category,
    String contextId,
    String instanceName,
    String chromeHttpBase,
    Instant expiresAt,
    String userId,
    String username,
    UserRole role) {

  public RelayAuthorizer.SlotView toSlotView() {
    return new RelayAuthorizer.SlotView(
        slotId, category, contextId, instanceName, chromeHttpBase, expiresAt);
  }
}
