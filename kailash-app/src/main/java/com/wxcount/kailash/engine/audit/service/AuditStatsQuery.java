/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.audit.service;

import com.wxcount.kailash.sdk.dto.audit.Granularity;
import java.time.Instant;

public record AuditStatsQuery(String groupBy, Instant from, Instant to, Granularity granularity) {}
