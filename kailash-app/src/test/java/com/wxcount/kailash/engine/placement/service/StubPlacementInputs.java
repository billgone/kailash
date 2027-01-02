/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.placement.service;

import com.wxcount.kailash.engine.agent.repository.AgentRepository;
import com.wxcount.kailash.engine.agent.repository.OperationRepository;
import com.wxcount.kailash.engine.audit.service.AuditService;
import com.wxcount.kailash.engine.placement.PlacementProperties;
import com.wxcount.kailash.engine.placement.repository.AffinityRepository;
import com.wxcount.kailash.engine.slot.repository.LoopbackRepositories;
import com.wxcount.kailash.engine.slot.repository.PgPoolResourceRepository;
import com.wxcount.kailash.engine.slot.repository.SlotRepository;
import com.wxcount.kailash.engine.tenant.repository.TenantRepository;
import com.wxcount.kailash.engine.tenant.service.TenantRegistryService;
import org.mockito.Mockito;

public final class StubPlacementInputs {

  private StubPlacementInputs() {}

  public static PlacementInputs over(SlotRepository slotRepository) {
    return over(slotRepository, lenientPoolRepository());
  }

  public static PlacementInputs over(
      SlotRepository slotRepository, PgPoolResourceRepository pgPoolResourceRepository) {
    return new PlacementInputs(
        new TenantRegistryService(
            Mockito.mock(TenantRepository.class, Mockito.withSettings().lenient())),
        Mockito.mock(AgentRepository.class, Mockito.withSettings().lenient()),
        Mockito.mock(OperationRepository.class, Mockito.withSettings().lenient()),
        slotRepository,
        pgPoolResourceRepository,
        affinityService());
  }

  public static PgPoolResourceRepository lenientPoolRepository() {
    return LoopbackRepositories.pgPoolResourceRepository();
  }

  public static TenantRegistryService lenientTenantRegistry() {
    return new TenantRegistryService(
        Mockito.mock(TenantRepository.class, Mockito.withSettings().lenient()));
  }

  public static AffinityService affinityService() {
    return new AffinityService(
        Mockito.mock(AffinityRepository.class, Mockito.withSettings().lenient()),
        org.mockito.Mockito.mock(
            com.wxcount.kailash.engine.slot.repository.InstanceRepository.class,
            Mockito.withSettings().lenient()),
        Mockito.mock(AuditService.class, Mockito.withSettings().lenient()),
        new PlacementProperties());
  }
}
