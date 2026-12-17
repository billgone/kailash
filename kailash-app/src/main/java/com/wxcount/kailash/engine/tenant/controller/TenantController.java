/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.tenant.controller;

import com.wxcount.kailash.engine.tenant.facade.TenantFacade;
import com.wxcount.kailash.sdk.api.TenantsApi;
import com.wxcount.kailash.sdk.dto.CreateTenantRequest;
import com.wxcount.kailash.sdk.dto.TenantResponse;
import com.wxcount.kailash.sdk.dto.UpdateTenantRequest;
import io.swagger.v3.oas.annotations.Operation;
import jakarta.validation.Valid;
import java.util.List;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/tenants")
public class TenantController implements TenantsApi {

  private final TenantFacade tenantFacade;

  public TenantController(TenantFacade tenantFacade) {
    this.tenantFacade = tenantFacade;
  }

  @Operation(operationId = "listTenants")
  @GetMapping
  public List<TenantResponse> listTenantsEndpoint() {
    return listTenants();
  }

  @Operation(operationId = "createTenant")
  @PostMapping
  public TenantResponse createTenantEndpoint(@Valid @RequestBody CreateTenantRequest request) {
    return createTenant(
        request.tenantId(),
        request.sitePriority(),
        request.providerFallback(),
        request.providerSlotQuota());
  }

  @Operation(operationId = "updateTenant")
  @PutMapping("/{tenantId}")
  public TenantResponse updateTenantEndpoint(
      @PathVariable String tenantId, @Valid @RequestBody UpdateTenantRequest request) {
    return updateTenant(
        tenantId, request.sitePriority(), request.providerFallback(), request.providerSlotQuota());
  }

  @Override
  public List<TenantResponse> listTenants() {
    return tenantFacade.listTenants();
  }

  @Override
  public TenantResponse createTenant(
      String tenantId,
      List<String> sitePriority,
      Boolean providerFallback,
      Integer providerSlotQuota) {
    return tenantFacade.createTenant(tenantId, sitePriority, providerFallback, providerSlotQuota);
  }

  @Override
  public TenantResponse updateTenant(
      String tenantId,
      List<String> sitePriority,
      Boolean providerFallback,
      Integer providerSlotQuota) {
    return tenantFacade.updateTenant(tenantId, sitePriority, providerFallback, providerSlotQuota);
  }
}
