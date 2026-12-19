/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.auth.cache;

import com.wxcount.common.cache.ExpiringCacheValue;
import com.wxcount.kailash.sdk.auth.UserRole;
import java.time.Instant;

public record BearerIdentity(
    int schemaVersion,
    String userId,
    String username,
    UserRole role,
    String tenantId,
    Instant expiresAt)
    implements ExpiringCacheValue {

  public static final int SCHEMA_VERSION = 1;
}
