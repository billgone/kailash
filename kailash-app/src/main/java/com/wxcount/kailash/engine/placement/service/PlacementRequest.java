/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.placement.service;

import com.wxcount.kailash.engine.slot.repository.InstanceEntity;
import java.util.List;
import java.util.Map;
import java.util.Set;

public record PlacementRequest(
    String tenantId,
    String category,
    String requestedVersion,
    String affinityInstance,
    boolean providerFallbackEnabled,
    Integer providerQuota,
    long providerSlotCount,
    List<String> sitePriority,
    List<InstanceEntity> candidates,
    Set<String> groupBoundInstances,
    Map<String, AgentPlacementMeta> agentMetaByAgentId,
    Map<String, Long> queuedOpsByAgent,
    Map<String, Long> activeSlotsByInstance) {

  public static Builder builder() {
    return new Builder();
  }

  public static final class Builder {

    private String tenantId;
    private String category;
    private String requestedVersion;
    private String affinityInstance;
    private boolean providerFallbackEnabled;
    private Integer providerQuota;
    private long providerSlotCount;
    private List<String> sitePriority = List.of();
    private List<InstanceEntity> candidates = List.of();
    private Set<String> groupBoundInstances = Set.of();
    private Map<String, AgentPlacementMeta> agentMetaByAgentId = Map.of();
    private Map<String, Long> queuedOpsByAgent = Map.of();
    private Map<String, Long> activeSlotsByInstance = Map.of();

    private Builder() {

    }

    public Builder tenantId(String tenantId) {
      this.tenantId = tenantId;
      return this;
    }

    public Builder category(String category) {
      this.category = category;
      return this;
    }

    public Builder requestedVersion(String requestedVersion) {
      this.requestedVersion = requestedVersion;
      return this;
    }

    public Builder affinityInstance(String affinityInstance) {
      this.affinityInstance = affinityInstance;
      return this;
    }

    public Builder providerFallbackEnabled(boolean enabled) {
      this.providerFallbackEnabled = enabled;
      return this;
    }

    public Builder providerQuota(Integer quota) {
      this.providerQuota = quota;
      return this;
    }

    public Builder providerSlotCount(long count) {
      this.providerSlotCount = count;
      return this;
    }

    public Builder sitePriority(List<String> sitePriority) {
      this.sitePriority = sitePriority == null ? List.of() : List.copyOf(sitePriority);
      return this;
    }

    public Builder candidates(List<InstanceEntity> candidates) {
      this.candidates = candidates == null ? List.of() : List.copyOf(candidates);
      return this;
    }

    public Builder groupBound(Set<String> groupBoundInstances) {
      this.groupBoundInstances =
          groupBoundInstances == null ? Set.of() : Set.copyOf(groupBoundInstances);
      return this;
    }

    public Builder agentMeta(Map<String, AgentPlacementMeta> agentMetaByAgentId) {
      this.agentMetaByAgentId =
          agentMetaByAgentId == null ? Map.of() : Map.copyOf(agentMetaByAgentId);
      return this;
    }

    public Builder queuedOps(Map<String, Long> queuedOpsByAgent) {
      this.queuedOpsByAgent = queuedOpsByAgent == null ? Map.of() : Map.copyOf(queuedOpsByAgent);
      return this;
    }

    public Builder activeSlots(Map<String, Long> activeSlotsByInstance) {
      this.activeSlotsByInstance =
          activeSlotsByInstance == null ? Map.of() : Map.copyOf(activeSlotsByInstance);
      return this;
    }

    public PlacementRequest build() {
      return new PlacementRequest(
          tenantId,
          category,
          requestedVersion,
          affinityInstance,
          providerFallbackEnabled,
          providerQuota,
          providerSlotCount,
          sitePriority,
          candidates,
          groupBoundInstances,
          agentMetaByAgentId,
          queuedOpsByAgent,
          activeSlotsByInstance);
    }
  }
}
