/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.slot.service;

import com.wxcount.kailash.engine.config.SlotSortWhitelist;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.PositiveOrZero;

public record SnapshotListQuery(
    String slotId,
    String q,
    @PositiveOrZero int page,
    @Min(1) @Max(SlotListQuery.MAX_SIZE) int size,
    String sortField,
    boolean sortAsc) {}
