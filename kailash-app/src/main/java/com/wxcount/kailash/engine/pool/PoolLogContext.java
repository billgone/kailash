/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.pool;

public record PoolLogContext(
    String requestId,
    String slotId,
    String resourceId,
    String category,
    String instanceName,
    String agentId,
    Long generation,
    Long attempt,
    String operationId,
    String action,
    String poolAction,
    String state,
    Long durationMs,
    String outcome,
    String errorCode) {}
