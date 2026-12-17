/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.sdk.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;
import java.util.List;

/**
 * create tenant request ({@code POST /api/tenants}, ROOT only; multitenant and placement design
 * kailash/docs/superpowers/specs/2026-10-17-kailash-multitenant-placement-design.md §2).
 *
 * <p>Layered validation (aligned with the {@link CreateUserRequest} pattern): shape constraints are
 * enforced by jakarta validation at the REST boundary (blank/over-column-width tenantId, missing
 * providerFallback, negative quota → 400); element-level semantics of sitePriority (blank or
 * duplicate elements) are validated in the facade→service layer (400 {@code
 * kailash.invalid_argument}) — in-process SDK direct calls bypass controller validation, so
 * business semantics converge in the service layer. Colliding with an existing tenant primary key →
 * 409 {@code TENANT_ALREADY_EXISTS}.
 *
 * @param tenantId tenant business key (ka_tenant primary key; column width 64)
 * @param sitePriority site priority order (optional; {@code null}/empty = do not filter by site;
 *     blank or duplicate elements → 400)
 * @param providerFallback PROVIDER fallback switch (required; a default does not make sense —
 *     fallback is the promise switch for "data egress to the shared pool" and must be explicit)
 * @param providerSlotQuota cap on active slots in the PROVIDER pool (optional; {@code null} =
 *     unlimited; negative → 400)
 * @author kailash-sdk
 * @since 1.0
 */
public record CreateTenantRequest(
    @NotBlank @Size(max = 64) String tenantId,
    List<String> sitePriority,
    @NotNull Boolean providerFallback,
    @PositiveOrZero Integer providerSlotQuota) {}
