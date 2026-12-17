/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.slot.pool;

import com.wxcount.kailash.engine.slot.repository.InstanceEntity;
import java.util.List;

public record PlacedInstance(
    InstanceEntity entity,
    List<String> existingResourceNames,
    boolean providerFallback,
    boolean affinityHit) {}
