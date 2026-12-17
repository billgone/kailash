/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.placement.service;

import com.wxcount.kailash.engine.slot.repository.InstanceEntity;
import java.util.List;

public record PlacementDecision(
    List<InstanceEntity> rankedTargets,
    String affinityTarget,
    boolean providerFallback,
    Rejection rejection) {

  public record Rejection(PlacementFailure reason, String message) {}

  public boolean failed() {
    return rejection != null;
  }
}
