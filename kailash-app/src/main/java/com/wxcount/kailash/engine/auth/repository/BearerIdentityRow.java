/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.auth.repository;

import com.wxcount.kailash.sdk.auth.UserRole;
import java.time.Instant;

public record BearerIdentityRow(
    String tokenHash,
    Instant expiresAt,
    String userId,
    String username,
    UserRole role,
    String tenantId) {}
