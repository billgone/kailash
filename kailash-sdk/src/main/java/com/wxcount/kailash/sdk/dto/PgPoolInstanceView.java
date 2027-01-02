/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.sdk.dto;

import java.util.Map;

/**
 * Administration view of a PostgreSQL empty-pool instance; excludes schema, role, password, and
 * address.
 */
public record PgPoolInstanceView(
    String instanceName,
    Integer capacity,
    Integer poolCapacity,
    Map<String, Long> stateCounts,
    Double oldestWaitSeconds,
    String lastError) {}
