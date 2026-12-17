/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.placement.service;

public record PlacementIdentity(String tenantId, String clientId) {

  public static final PlacementIdentity PLATFORM = new PlacementIdentity(null, null);

  public boolean platform() {
    return tenantId == null;
  }
}
