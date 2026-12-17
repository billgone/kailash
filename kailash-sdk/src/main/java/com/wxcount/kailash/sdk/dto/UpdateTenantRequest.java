/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.sdk.dto;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PositiveOrZero;
import java.util.List;

/**
 * Tenant policy update request ({@code PUT /api/tenants/{tenantId}}, ROOT only; multitenancy and
 * placement design
 * kailash/docs/superpowers/specs/2026-10-17-kailash-multitenant-placement-design.md §8
 * TENANT_POLICY_CHANGE trigger surface) — PUT has <b>full-replace semantics</b>: all three fields
 * are replaced wholesale; {@code sitePriority} of {@code null} = clears site filtering, and {@code
 * providerSlotQuota} of {@code null} = unlimited.
 *
 * <p>Layered validation same as {@link CreateTenantRequest}: a non-boolean providerFallback / a
 * non-string-array sitePriority is intercepted at the REST boundary by deserialization (400); blank
 * or duplicate elements are intercepted at the facade→service layer (400); an unregistered tenant
 * yields 404 {@code TENANT_NOT_FOUND}.
 *
 * @param sitePriority site priority order ({@code null} = clear — no site filtering; blank or
 *     duplicate elements → 400)
 * @param providerFallback PROVIDER fallback switch (required)
 * @param providerSlotQuota cap on active slots in the PROVIDER pool ({@code null} = unlimited;
 *     negative → 400)
 * @author kailash-sdk
 * @since 1.0
 */
public record UpdateTenantRequest(
    List<String> sitePriority,
    @NotNull Boolean providerFallback,
    @PositiveOrZero Integer providerSlotQuota) {}
