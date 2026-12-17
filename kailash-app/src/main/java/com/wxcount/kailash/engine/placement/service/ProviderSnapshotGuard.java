/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.placement.service;

import com.wxcount.common.exception.ConflictException;
import com.wxcount.kailash.engine.agent.repository.AgentEntity;
import com.wxcount.kailash.engine.agent.repository.AgentRepository;
import com.wxcount.kailash.engine.tenant.repository.TenantEntity;
import com.wxcount.kailash.engine.tenant.service.TenantRegistryService;
import com.wxcount.kailash.sdk.error.SlotErrorCode;
import org.springframework.stereotype.Component;

@Component
public class ProviderSnapshotGuard {

  private final AgentRepository agentRepository;
  private final TenantRegistryService tenantRegistry;

  public ProviderSnapshotGuard(
      AgentRepository agentRepository, TenantRegistryService tenantRegistry) {
    this.agentRepository = agentRepository;
    this.tenantRegistry = tenantRegistry;
  }

  public void requireUsableByTenant(String snapshotAgentId, String requesterTenantId) {
    if (requesterTenantId == null || snapshotAgentId == null) {
      return;
    }
    AgentEntity agent = agentRepository.findById(snapshotAgentId).orElse(null);
    if (agent == null || !AgentPlacementMeta.POOL_PROVIDER.equals(agent.getPool())) {
      return;
    }
    boolean fallbackEnabled =
        tenantRegistry.find(requesterTenantId).map(TenantEntity::isProviderFallback).orElse(false);
    if (fallbackEnabled) {
      return;
    }
    throw new ConflictException(
        SlotErrorCode.SLOT_PLACEMENT_CONFLICT,
        "snapshot resides in provider pool, fallback disabled (tenant "
            + requesterTenantId
            + " providerFallback=DISABLED refuses provider pool usage - re-enable providerFallback"
            + " or take snapshots inside your own sites)");
  }
}
