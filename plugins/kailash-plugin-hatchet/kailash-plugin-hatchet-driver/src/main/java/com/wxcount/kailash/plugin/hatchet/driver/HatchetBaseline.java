/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.hatchet.driver;

import java.util.List;

public record HatchetBaseline(
    List<String> cronIds, List<String> scheduleIds, List<String> rateLimitKeys) {}
