/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.slot.service;

import com.wxcount.kailash.engine.config.SlotSortWhitelist;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.PositiveOrZero;
import java.util.List;

public record SlotListQuery(
    List<String> categories,
    List<String> statuses,
    List<String> ownerUsernames,
    List<String> callerApps,
    List<String> callerRuns,
    String q,
    @PositiveOrZero int page,
    @Min(1) @Max(MAX_SIZE) int size,
    String sortField,
    boolean sortAsc) {

  public static final int MAX_SIZE = 100;
}
