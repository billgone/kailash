/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.placement.service;

import com.wxcount.common.exception.InternalErrorException;
import com.wxcount.kailash.engine.agent.repository.AgentEntity;
import com.wxcount.kailash.engine.agent.repository.AgentRepository;
import com.wxcount.kailash.engine.agent.repository.OperationEntity.OperationStatus;
import com.wxcount.kailash.engine.agent.repository.OperationRepository;
import com.wxcount.kailash.engine.placement.PlacementProperties;
import com.wxcount.kailash.engine.placement.repository.AffinityEntity;
import com.wxcount.kailash.engine.placement.repository.AffinityRepository;
import com.wxcount.kailash.engine.slot.repository.InstanceEntity;
import com.wxcount.kailash.engine.slot.repository.PgPoolResourceRepository;
import com.wxcount.kailash.engine.slot.repository.SlotRepository;
import com.wxcount.kailash.engine.tenant.repository.TenantEntity;
import com.wxcount.kailash.engine.tenant.repository.TenantRepository;
import com.wxcount.kailash.engine.tenant.service.TenantRegistryService;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class PlacementInputsTest {

  private static final String CATEGORY = "postgresql";
  private static final String TENANT = "tenant-a";

  @Mock private TenantRepository tenantRepository;
  @Mock private AgentRepository agentRepository;
  @Mock private OperationRepository operationRepository;
  @Mock private SlotRepository slotRepository;
  @Mock private PgPoolResourceRepository pgPoolResourceRepository;
  @Mock private AffinityRepository affinityRepository;

  private PlacementInputs inputs;

  @BeforeEach
  void setUp() {
    inputs =
        new PlacementInputs(
            new TenantRegistryService(tenantRepository),
            agentRepository,
            operationRepository,
            slotRepository,
            pgPoolResourceRepository,
            new AffinityService(
                affinityRepository,
                org.mockito.Mockito.mock(
                    com.wxcount.kailash.engine.slot.repository.InstanceRepository.class),
                org.mockito.Mockito.mock(
                    com.wxcount.kailash.engine.audit.service.AuditService.class),
                new PlacementProperties()));
  }

  @Test
  @DisplayName(
      "five sources assembled: tenant config/agent metadata/queuedOps/activeSlots/affinity hit each"
          + " in place")
  void buildAssemblesFiveSources() {
    when(tenantRepository.findByTenantId(TENANT))
        .thenReturn(Optional.of(tenant("[\"site-main\",\"site-dr\"]", true, 2)));
    when(agentRepository.findAll())
        .thenReturn(List.of(agent("agent-a", "TENANT", 3.0), agent("agent-p", "PROVIDER", 0.5)));
    when(operationRepository.countByAgentIdAndStatusIn(
            "agent-a", Set.of(OperationStatus.SENT, OperationStatus.DISCONNECTED)))
        .thenReturn(4L);
    when(slotRepository.countByInstanceNameAndPoolResourceIdIsNull(CATEGORY, "inst-a"))
        .thenReturn(4L);
    when(pgPoolResourceRepository.countLeasedByInstanceName("inst-a")).thenReturn(2L);
    when(slotRepository.countByTenantIdAndProvider(TENANT, true)).thenReturn(1L);
    when(affinityRepository.findByTenantIdAndClientIdAndCategory(TENANT, "client-1", CATEGORY))
        .thenReturn(Optional.of(affinity("inst-a")));

    PlacementRequest request =
        inputs.build(
            new PlacementIdentity(TENANT, "client-1"),
            CATEGORY,
            null,
            Set.of(),
            List.of(instance("inst-a", TENANT, "site-main", "agent-a")));

    assertThat(request.tenantId()).isEqualTo(TENANT);
    assertThat(request.sitePriority()).containsExactly("site-main", "site-dr");
    assertThat(request.providerFallbackEnabled()).isTrue();
    assertThat(request.providerQuota()).isEqualTo(2);
    assertThat(request.providerSlotCount()).isEqualTo(1L);
    assertThat(request.affinityInstance()).isEqualTo("inst-a");
    assertThat(request.agentMetaByAgentId().get("agent-a"))
        .isEqualTo(new AgentPlacementMeta("TENANT", 3.0));
    assertThat(request.agentMetaByAgentId().get("agent-p"))
        .isEqualTo(new AgentPlacementMeta("PROVIDER", 0.5));
    assertThat(request.queuedOpsByAgent()).containsEntry("agent-a", 4L);
    assertThat(request.activeSlotsByInstance()).containsEntry("inst-a", 6L);
  }

  @Test
  void sameInstanceName_doesNotLeakPostgresPoolCountIntoRedisScoreInput() {
    when(agentRepository.findAll()).thenReturn(List.of());
    when(slotRepository.countByInstanceNameAndPoolResourceIdIsNull("postgresql", "shared"))
        .thenReturn(1L);
    when(slotRepository.countByInstanceNameAndPoolResourceIdIsNull("redis", "shared"))
        .thenReturn(2L);
    when(pgPoolResourceRepository.countLeasedByInstanceName("shared")).thenReturn(3L);
    InstanceEntity redisShared = instance("shared", TENANT, "site-main", "agent-a");
    redisShared.setCategory("redis");

    PlacementRequest postgres =
        inputs.build(
            PlacementIdentity.PLATFORM,
            "postgresql",
            null,
            Set.of(),
            List.of(instance("shared", TENANT, "site-main", "agent-a")));
    PlacementRequest redis =
        inputs.build(PlacementIdentity.PLATFORM, "redis", null, Set.of(), List.of(redisShared));

    assertThat(postgres.activeSlotsByInstance()).containsEntry("shared", 4L);
    assertThat(redis.activeSlotsByInstance()).containsEntry("shared", 2L);
    verify(pgPoolResourceRepository, times(1)).countLeasedByInstanceName("shared");
  }

  @Test
  @DisplayName(
      "platform-level identity: no tenant config read and no affinity lookup; quota/fallback"
          + " defaults and counts always 0")
  void buildSkipsTenantSourcesForPlatform() {
    when(agentRepository.findAll()).thenReturn(List.of());

    PlacementRequest request =
        inputs.build(PlacementIdentity.PLATFORM, CATEGORY, null, Set.of(), List.of());

    assertThat(request.tenantId()).isNull();
    assertThat(request.sitePriority()).isEmpty();
    assertThat(request.providerFallbackEnabled()).isFalse();
    assertThat(request.providerQuota()).isNull();
    assertThat(request.providerSlotCount()).isZero();
    assertThat(request.affinityInstance()).isNull();
  }

  @Test
  @DisplayName(
      "PROVIDER count not read when fallback is off or quota is NULL (count always 0 -- quota check"
          + " short-circuits)")
  void buildSkipsProviderCountWhenFallbackDisabledOrQuotaNull() {
    when(tenantRepository.findByTenantId(TENANT))
        .thenReturn(Optional.of(tenant("[]", false, 2)))
        .thenReturn(Optional.of(tenant("[]", true, null)));

    PlacementRequest fallbackOff =
        inputs.build(new PlacementIdentity(TENANT, null), CATEGORY, null, Set.of(), List.of());
    assertThat(fallbackOff.providerSlotCount()).isZero();

    PlacementRequest quotaNull =
        inputs.build(new PlacementIdentity(TENANT, null), CATEGORY, null, Set.of(), List.of());
    assertThat(quotaNull.providerSlotCount()).isZero();
  }

  @Test
  @DisplayName("blank sitePriority = unset (no site filtering); same for an unregistered tenant")
  void buildTreatsBlankSitePriorityAsUnset() {
    when(tenantRepository.findByTenantId(TENANT))
        .thenReturn(Optional.of(tenant("  ", true, null)))
        .thenReturn(Optional.empty());

    PlacementRequest blank =
        inputs.build(new PlacementIdentity(TENANT, null), CATEGORY, null, Set.of(), List.of());
    assertThat(blank.sitePriority()).isEmpty();

    PlacementRequest unregistered =
        inputs.build(new PlacementIdentity(TENANT, null), CATEGORY, null, Set.of(), List.of());
    assertThat(unregistered.sitePriority()).isEmpty();
    assertThat(unregistered.providerFallbackEnabled()).isFalse();
  }

  @Test
  @DisplayName(
      "malformed sitePriority JSON: fail-fast InternalErrorException (no silent degradation to"
          + " no-filtering)")
  void buildFailsFastOnMalformedSitePriority() {
    when(tenantRepository.findByTenantId(TENANT))
        .thenReturn(Optional.of(tenant("{not-a-json-array}", true, null)));

    assertThatThrownBy(
            () ->
                inputs.build(
                    new PlacementIdentity(TENANT, null), CATEGORY, null, Set.of(), List.of()))
        .isInstanceOf(InternalErrorException.class)
        .hasMessageContaining("site_priority")
        .hasMessageContaining(TENANT);
  }

  @Test
  @DisplayName(
      "queuedOps/activeSlots aggregate only over candidate-relevant agents/instances (a repeated"
          + " agent counts once)")
  void buildAggregatesOncePerAgentAndInstance() {
    when(agentRepository.findAll()).thenReturn(List.of());
    when(slotRepository.countByInstanceNameAndPoolResourceIdIsNull(CATEGORY, "inst-a"))
        .thenReturn(2L);
    when(slotRepository.countByInstanceNameAndPoolResourceIdIsNull(CATEGORY, "inst-a2"))
        .thenReturn(0L);
    when(slotRepository.countByInstanceNameAndPoolResourceIdIsNull(CATEGORY, "inst-b"))
        .thenReturn(3L);
    when(operationRepository.countByAgentIdAndStatusIn(any(), any())).thenReturn(1L);

    PlacementRequest request =
        inputs.build(
            new PlacementIdentity(TENANT, null),
            CATEGORY,
            null,
            Set.of(),
            List.of(
                instance("inst-a", TENANT, "site-main", "agent-a"),
                instance("inst-a2", TENANT, "site-main", "agent-a"),
                instance("inst-b", TENANT, "site-main", "agent-b")));

    assertThat(request.queuedOpsByAgent()).hasSize(2);
    assertThat(request.activeSlotsByInstance()).hasSize(3);
  }

  private static TenantEntity tenant(String sitePriority, boolean fallback, Integer quota) {
    TenantEntity tenant = new TenantEntity();
    tenant.setTenantId(TENANT);
    tenant.setSitePriority(sitePriority);
    tenant.setProviderFallback(fallback);
    tenant.setProviderSlotQuota(quota);
    return tenant;
  }

  private static AgentEntity agent(String agentId, String pool, double weight) {
    AgentEntity agent = new AgentEntity();
    agent.setAgentId(agentId);
    agent.setPool(pool);
    agent.setWeight(weight);
    return agent;
  }

  private static InstanceEntity instance(
      String name, String tenantId, String site, String agentId) {
    InstanceEntity entity = new InstanceEntity();
    entity.setCategory(CATEGORY);
    entity.setName(name);
    entity.setTenantId(tenantId);
    entity.setSite(site);
    entity.setAgentId(agentId);
    entity.setCapacity(10);
    entity.setHealthy(true);
    return entity;
  }

  private static AffinityEntity affinity(String instanceName) {
    AffinityEntity entity = new AffinityEntity();
    entity.setTenantId(TENANT);
    entity.setClientId("client-1");
    entity.setCategory(CATEGORY);
    entity.setInstanceName(instanceName);
    entity.setUpdatedAt(java.time.Instant.now());
    return entity;
  }

  @Test
  void providerPoolMemberNames_nullAgentIdAndMetaLookup() {
    AgentEntity provider = new AgentEntity();
    provider.setAgentId("provider-a");
    provider.setPool("PROVIDER");
    when(agentRepository.findAll()).thenReturn(java.util.List.of(provider));

    InstanceEntity providerInstance = new InstanceEntity();
    providerInstance.setName("pg-provider");
    providerInstance.setAgentId("provider-a");
    InstanceEntity nullAgentInstance = new InstanceEntity();
    nullAgentInstance.setName("pg-null-agent");
    InstanceEntity unknownAgentInstance = new InstanceEntity();
    unknownAgentInstance.setName("pg-unknown-agent");
    unknownAgentInstance.setAgentId("ghost-agent");

    assertThat(
            inputs.providerPoolMemberNames(
                java.util.List.of(providerInstance, nullAgentInstance, unknownAgentInstance)))
        .containsExactly("pg-provider");
  }
}
