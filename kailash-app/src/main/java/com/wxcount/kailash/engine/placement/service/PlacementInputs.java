/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.placement.service;

import com.wxcount.kailash.engine.agent.repository.AgentEntity;
import com.wxcount.kailash.engine.agent.repository.AgentRepository;
import com.wxcount.kailash.engine.agent.repository.OperationEntity.OperationStatus;
import com.wxcount.kailash.engine.agent.repository.OperationRepository;
import com.wxcount.kailash.engine.placement.repository.AffinityEntity;
import com.wxcount.kailash.engine.slot.repository.InstanceEntity;
import com.wxcount.kailash.engine.slot.repository.PgPoolResourceRepository;
import com.wxcount.kailash.engine.slot.repository.SlotRepository;
import com.wxcount.kailash.engine.tenant.repository.TenantEntity;
import com.wxcount.kailash.engine.tenant.service.TenantRegistryService;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import org.springframework.stereotype.Component;

@Component
public class PlacementInputs {

  private static final String POSTGRESQL_CATEGORY = "postgresql";

  private static final Set<OperationStatus> QUEUED_STATUSES =
      EnumSet.of(OperationStatus.SENT, OperationStatus.DISCONNECTED);

  private final TenantRegistryService tenantRegistry;
  private final AgentRepository agentRepository;
  private final OperationRepository operationRepository;
  private final SlotRepository slotRepository;
  private final PgPoolResourceRepository pgPoolResourceRepository;
  private final AffinityService affinityService;

  public PlacementInputs(
      TenantRegistryService tenantRegistry,
      AgentRepository agentRepository,
      OperationRepository operationRepository,
      SlotRepository slotRepository,
      PgPoolResourceRepository pgPoolResourceRepository,
      AffinityService affinityService) {
    this.tenantRegistry = tenantRegistry;
    this.agentRepository = agentRepository;
    this.operationRepository = operationRepository;
    this.slotRepository = slotRepository;
    this.pgPoolResourceRepository = pgPoolResourceRepository;
    this.affinityService = affinityService;
  }

  public PlacementRequest build(
      PlacementIdentity identity,
      String category,
      String requestedVersion,
      Set<String> groupBoundInstances,
      List<InstanceEntity> candidates) {
    TenantEntity tenant =
        identity.tenantId() == null ? null : tenantRegistry.find(identity.tenantId()).orElse(null);
    Map<String, AgentPlacementMeta> agentMeta = loadAgentMeta();
    AffinityEntity affinity =
        affinityService.lookup(identity.tenantId(), identity.clientId(), category);
    boolean fallbackEnabled = tenant != null && tenant.isProviderFallback();
    Integer quota = tenant == null ? null : tenant.getProviderSlotQuota();
    return PlacementRequest.builder()
        .tenantId(identity.tenantId())
        .category(category)
        .requestedVersion(requestedVersion)
        .affinityInstance(affinity == null ? null : affinity.getInstanceName())
        .providerFallbackEnabled(fallbackEnabled)
        .providerQuota(quota)
        .providerSlotCount(
            fallbackEnabled && quota != null
                ? slotRepository.countByTenantIdAndProvider(identity.tenantId(), true)
                : 0L)
        .sitePriority(sitePriorityLegs(tenant))
        .candidates(candidates)
        .groupBound(groupBoundInstances)
        .agentMeta(agentMeta)
        .queuedOps(loadQueuedOps(candidates))
        .activeSlots(loadActiveSlots(category, candidates))
        .build();
  }

  private List<String> sitePriorityLegs(TenantEntity tenant) {
    if (tenant == null) {
      return List.of();
    }
    List<String> parsed =
        tenantRegistry.parseSitePriority(tenant.getTenantId(), tenant.getSitePriority());
    return parsed == null ? List.of() : parsed;
  }

  @SuppressWarnings("PMD.UseConcurrentHashMap")
  private Map<String, AgentPlacementMeta> loadAgentMeta() {
    Map<String, AgentPlacementMeta> meta = new LinkedHashMap<>();
    for (AgentEntity agent : agentRepository.findAll()) {
      meta.put(agent.getAgentId(), new AgentPlacementMeta(agent.getPool(), agent.getWeight()));
    }
    return meta;
  }

  public Set<String> providerPoolMemberNames(List<InstanceEntity> candidates) {
    Map<String, AgentPlacementMeta> meta = loadAgentMeta();
    return candidates.stream()
        .filter(
            instance -> {
              if (instance.getAgentId() == null) {
                return false;
              }
              AgentPlacementMeta agentMeta = meta.get(instance.getAgentId());
              return agentMeta != null && AgentPlacementMeta.POOL_PROVIDER.equals(agentMeta.pool());
            })
        .map(InstanceEntity::getName)
        .collect(Collectors.toUnmodifiableSet());
  }

  @SuppressWarnings("PMD.UseConcurrentHashMap")
  private Map<String, Long> loadQueuedOps(List<InstanceEntity> candidates) {
    Map<String, Long> queued = new LinkedHashMap<>();
    for (InstanceEntity instance : candidates) {
      String agentId = instance.getAgentId();
      if (agentId != null && !queued.containsKey(agentId)) {
        queued.put(
            agentId, operationRepository.countByAgentIdAndStatusIn(agentId, QUEUED_STATUSES));
      }
    }
    return queued;
  }

  @SuppressWarnings("PMD.UseConcurrentHashMap")
  private Map<String, Long> loadActiveSlots(String category, List<InstanceEntity> candidates) {
    Map<String, Long> active = new LinkedHashMap<>();
    for (InstanceEntity instance : candidates) {
      long leased =
          slotRepository.countByInstanceNameAndPoolResourceIdIsNull(category, instance.getName());
      if (POSTGRESQL_CATEGORY.equals(category)) {
        leased += pgPoolResourceRepository.countLeasedByInstanceName(instance.getName());
      }
      active.putIfAbsent(instance.getName(), leased);
    }
    return active;
  }
}
