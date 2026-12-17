/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.sdk.dto;

import java.time.Instant;
import java.util.List;

/**
 * Tenant policy view (the response body of the three {@code /api/tenants} endpoints; multitenancy
 * and placement design
 * kailash/docs/superpowers/specs/2026-10-17-kailash-multitenant-placement-design.md §2).
 *
 * <p>{@code sitePriority} is exposed as a JSON array (the persistence layer stores a JSON string
 * while the API surface is structured — an empty array and NULL mean the same as "no site
 * filtering"; this surface uniformly returns {@code null}); {@code providerSlotQuota} of {@code
 * null} = unlimited.
 *
 * @param tenantId tenant business key (ka_tenant primary key)
 * @param sitePriority site priority order (the site sequence of placement pipeline §5 ②; {@code
 *     null} = no site filtering)
 * @param providerFallback PROVIDER fallback switch ({@code true} = ENABLED — the PROVIDER pool may
 *     be used once the site sequence is exhausted)
 * @param providerSlotQuota the tenant's cap on active slots in the PROVIDER pool ({@code null} =
 *     unlimited)
 * @param createdAt when the policy row was created
 * @param updatedAt when the policy row was last changed
 * @author kailash-sdk
 * @since 1.0
 */
public record TenantResponse(
    String tenantId,
    List<String> sitePriority,
    boolean providerFallback,
    Integer providerSlotQuota,
    Instant createdAt,
    Instant updatedAt) {}
