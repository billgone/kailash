/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.slot.service;

import com.wxcount.kailash.engine.config.SlotSortWhitelist;
import java.time.Instant;
import java.util.List;

public record SlotStatsSampleQuery(
    String slotId,
    List<String> categories,
    Instant from,
    Instant to,
    int page,
    int size,
    String sortField,
    boolean sortAsc,
    String owner) {}
