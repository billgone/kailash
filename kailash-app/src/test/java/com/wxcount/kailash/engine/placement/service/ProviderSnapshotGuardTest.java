/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.placement.service;

import com.wxcount.common.exception.ConflictException;
import com.wxcount.kailash.engine.agent.repository.AgentEntity;
import com.wxcount.kailash.engine.agent.repository.AgentRepository;
import com.wxcount.kailash.engine.tenant.service.TenantRegistryService;
import java.util.Optional;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class ProviderSnapshotGuardTest {

  private final AgentRepository agentRepository = mock(AgentRepository.class);
  private final TenantRegistryService tenantRegistry = mock(TenantRegistryService.class);
  private final ProviderSnapshotGuard guard =
      new ProviderSnapshotGuard(agentRepository, tenantRegistry);

  @Test
  void missingAgentRowPasses() {
    when(agentRepository.findById("gone-agent")).thenReturn(Optional.empty());

    assertThatCode(() -> guard.requireUsableByTenant("gone-agent", "tenant-1"))
        .doesNotThrowAnyException();
  }

  @Test
  void tenantPoolAgentPasses() {
    AgentEntity tenantAgent = new AgentEntity();
    tenantAgent.setAgentId("tenant-agent");
    tenantAgent.setPool("TENANT");
    when(agentRepository.findById("tenant-agent")).thenReturn(Optional.of(tenantAgent));

    assertThatCode(() -> guard.requireUsableByTenant("tenant-agent", "tenant-1"))
        .doesNotThrowAnyException();
  }

  @Test
  void providerSnapshotWithMissingTenantRowIsRefused() {
    AgentEntity providerAgent = new AgentEntity();
    providerAgent.setAgentId("provider-agent");
    providerAgent.setPool("PROVIDER");
    when(agentRepository.findById("provider-agent")).thenReturn(Optional.of(providerAgent));
    when(tenantRegistry.find(anyString())).thenReturn(Optional.empty());

    assertThatThrownBy(() -> guard.requireUsableByTenant("provider-agent", "tenant-1"))
        .isInstanceOf(ConflictException.class);
  }

  @Test
  void nullTenantOrNullAgentPassesThrough() {
    assertThatCode(() -> guard.requireUsableByTenant("provider-agent", null))
        .doesNotThrowAnyException();
    assertThatCode(() -> guard.requireUsableByTenant(null, "tenant-1")).doesNotThrowAnyException();
    verifyNoInteractions(agentRepository);
  }
}
