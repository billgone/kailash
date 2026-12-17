/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.audit.service;

import java.time.Instant;

public record AuditEventQuery(
    String slotId,
    String callerApp,
    String callerRun,
    String category,
    String operator,
    String eventType,
    String outcome,
    String triggerSource,
    Instant from,
    Instant to,
    int page,
    int size,
    String sort) {}
