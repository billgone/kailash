/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.tenant.facade;

import com.wxcount.kailash.engine.audit.service.AuditEventRecord;
import com.wxcount.kailash.engine.audit.service.AuditService;
import com.wxcount.kailash.engine.auth.service.Authz;
import com.wxcount.kailash.engine.config.KailashMetaJson;
import com.wxcount.kailash.engine.tenant.repository.TenantEntity;
import com.wxcount.kailash.engine.tenant.service.TenantRegistryService;
import com.wxcount.kailash.sdk.api.TenantsApi;
import com.wxcount.kailash.sdk.audit.AuditEventType;
import com.wxcount.kailash.sdk.audit.TriggerSource;
import com.wxcount.kailash.sdk.auth.AuthContext;
import com.wxcount.kailash.sdk.dto.TenantResponse;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

@Slf4j
@Component
public class TenantFacade implements TenantsApi {

  private static final String ACTION_CREATE = "CREATE";
  private static final String ACTION_UPDATE = "UPDATE";

  private final TenantRegistryService tenantRegistry;
  private final AuditService auditService;

  public TenantFacade(TenantRegistryService tenantRegistry, AuditService auditService) {
    this.tenantRegistry = tenantRegistry;
    this.auditService = auditService;
  }

  @Override
  @Transactional(readOnly = true)
  public List<TenantResponse> listTenants() {
    Authz.requireRoot(AuthContext.get());
    return tenantRegistry.list().stream().map(this::toResponse).toList();
  }

  @Override
  @Transactional
  public TenantResponse createTenant(
      String tenantId,
      List<String> sitePriority,
      Boolean providerFallback,
      Integer providerSlotQuota) {
    Authz.requireRoot(AuthContext.get());
    TenantEntity created =
        tenantRegistry.create(tenantId, sitePriority, providerFallback, providerSlotQuota);
    auditPolicyChange(ACTION_CREATE, created, null);
    return toResponse(created);
  }

  @Override
  @Transactional
  public TenantResponse updateTenant(
      String tenantId,
      List<String> sitePriority,
      Boolean providerFallback,
      Integer providerSlotQuota) {
    Authz.requireRoot(AuthContext.get());

    Map<String, Object> previous =
        tenantRegistry
            .find(tenantId)
            .map(
                row -> {

                  @SuppressWarnings("PMD.UseConcurrentHashMap")
                  Map<String, Object> old = new LinkedHashMap<>();
                  old.put(
                      "sitePriority",
                      tenantRegistry.parseSitePriority(row.getTenantId(), row.getSitePriority()));
                  old.put("providerFallback", row.isProviderFallback());
                  old.put("providerSlotQuota", row.getProviderSlotQuota());
                  return old;
                })
            .orElse(null);
    TenantEntity updated =
        tenantRegistry.updatePolicy(tenantId, sitePriority, providerFallback, providerSlotQuota);
    auditPolicyChange(ACTION_UPDATE, updated, previous);
    return toResponse(updated);
  }

  @SuppressWarnings("PMD.UseConcurrentHashMap")
  private void auditPolicyChange(String action, TenantEntity entity, Map<String, Object> previous) {
    Map<String, Object> detail = new LinkedHashMap<>();
    detail.put("tenantId", entity.getTenantId());
    detail.put("action", action);
    detail.put(
        "sitePriority",
        tenantRegistry.parseSitePriority(entity.getTenantId(), entity.getSitePriority()));
    detail.put("providerFallback", entity.isProviderFallback());
    detail.put("providerSlotQuota", entity.getProviderSlotQuota());
    if (previous != null) {
      detail.put("previous", previous);
    }
    auditService.record(
        AuditEventRecord.builder()
            .eventType(AuditEventType.TENANT_POLICY_CHANGE)
            .outcome(AuditEventRecord.OUTCOME_SUCCESS)
            .operator(AuthContext.get().username())
            .triggerSource(TriggerSource.API)
            .resourceName(entity.getTenantId())
            .detailJson(KailashMetaJson.mapper().writeValueAsString(detail))
            .build());
    log.info(
        "[tenant-facade] tenant policy changed, tenantId={}, action={}, operator={}",
        entity.getTenantId(),
        action,
        AuthContext.get().username());
  }

  private TenantResponse toResponse(TenantEntity entity) {
    return new TenantResponse(
        entity.getTenantId(),
        tenantRegistry.parseSitePriority(entity.getTenantId(), entity.getSitePriority()),
        entity.isProviderFallback(),
        entity.getProviderSlotQuota(),
        entity.getCreatedAt(),
        entity.getUpdatedAt());
  }
}
