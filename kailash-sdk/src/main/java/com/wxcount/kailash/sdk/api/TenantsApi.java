/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.sdk.api;

import com.wxcount.kailash.sdk.dto.TenantResponse;
import java.util.List;

/**
 * Tenant configuration management contract ({@code /api/tenants} three endpoints, ROOT-only;
 * multitenant and placement design
 * kailash/docs/superpowers/specs/2026-10-17-kailash-multitenant-placement-design.md §2/§8).
 *
 * <p>Management-plane contract, <b>included</b> in the OpenAPI export and the six-language
 * generated clients ({@code TenantControllerApi}, same as {@code UserApi}) — placement policy is
 * configured by the SaaS operator through this plane and is invisible to slot consumers; it lives
 * on a different plane from the dataplane internal endpoints ({@code @Hidden}, deliberately
 * excluded from the public contract).
 */
public interface TenantsApi {

  /**
   * Lists all tenant configurations (ROOT-only).
   *
   * @return all tenants (tenantId ascending)
   * @throws com.wxcount.common.exception.ForbiddenException the caller is not ROOT (FORBIDDEN, 403)
   */
  List<TenantResponse> listTenants();

  /**
   * Creates a tenant (ROOT-only).
   *
   * @param tenantId tenant business key (ka_tenant primary key; blank or over 64 characters → DTO
   *     bean validation 400)
   * @param sitePriority site priority order (optional; {@code null}/empty = no site filtering;
   *     blank or duplicate elements → 400)
   * @param providerFallback PROVIDER fallback switch (required)
   * @param providerSlotQuota active slot cap of the PROVIDER pool (optional; {@code null} =
   *     unlimited; negative → 400)
   * @return the created tenant configuration
   * @throws com.wxcount.common.exception.ForbiddenException the caller is not ROOT (FORBIDDEN, 403)
   * @throws com.wxcount.common.exception.BadRequestException sitePriority has blank or duplicate
   *     elements (INVALID_ARGUMENT, 400)
   * @throws com.wxcount.common.exception.ConflictException tenant ID already exists
   *     (TENANT_ALREADY_EXISTS, 409)
   */
  TenantResponse createTenant(
      String tenantId,
      List<String> sitePriority,
      Boolean providerFallback,
      Integer providerSlotQuota);

  /**
   * Updates tenant policy (ROOT-only; whole-replacement semantics — all three fields are replaced
   * in full; the change is audited as {@code TENANT_POLICY_CHANGE}).
   *
   * @param tenantId tenant business key (path parameter)
   * @param sitePriority site priority order ({@code null} = clears site filtering; blank or
   *     duplicate elements → 400)
   * @param providerFallback PROVIDER fallback switch (required)
   * @param providerSlotQuota active slot cap of the PROVIDER pool ({@code null} = unlimited;
   *     negative → 400)
   * @return the updated tenant configuration
   * @throws com.wxcount.common.exception.ForbiddenException the caller is not ROOT (FORBIDDEN, 403)
   * @throws com.wxcount.common.exception.BadRequestException sitePriority has blank or duplicate
   *     elements (INVALID_ARGUMENT, 400)
   * @throws com.wxcount.common.exception.NotFoundException tenant does not exist (TENANT_NOT_FOUND,
   *     404)
   */
  TenantResponse updateTenant(
      String tenantId,
      List<String> sitePriority,
      Boolean providerFallback,
      Integer providerSlotQuota);
}
