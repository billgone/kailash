/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.placement.service;

import com.wxcount.kailash.engine.slot.repository.InstanceEntity;
import com.wxcount.kailash.sdk.slot.VersionMatcher;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;

public final class PlacementEngine {

  private PlacementEngine() {}

  public static PlacementDecision select(PlacementRequest request) {
    boolean platform = request.tenantId() == null;
    List<InstanceEntity> mainPool = mainPool(request, platform);
    List<InstanceEntity> providerPool = platform ? List.of() : providerPool(request);

    List<String> legs =
        platform || request.sitePriority().isEmpty()
            ? Collections.singletonList(null)
            : request.sitePriority();
    CauseTracker tracker = new CauseTracker();
    for (String site : legs) {
      Leg leg = pickFromPool(request, mainPool, site, false, tracker);
      if (!leg.ranked().isEmpty()) {
        return new PlacementDecision(leg.ranked(), leg.affinityTarget(), false, null);
      }
    }

    if (!platform && request.providerFallbackEnabled()) {
      Leg leg = pickFromPool(request, providerPool, null, true, tracker);
      if (!leg.ranked().isEmpty()) {
        return new PlacementDecision(leg.ranked(), leg.affinityTarget(), true, null);
      }
    }
    return reject(request, platform, tracker);
  }

  private static List<InstanceEntity> mainPool(PlacementRequest request, boolean platform) {
    if (platform) {
      return request.candidates();
    }
    return request.candidates().stream()
        .filter(i -> request.tenantId().equals(i.getTenantId()))
        .filter(i -> !isProvider(request, i))
        .toList();
  }

  private static List<InstanceEntity> providerPool(PlacementRequest request) {
    return request.candidates().stream().filter(i -> isProvider(request, i)).toList();
  }

  private static boolean isProvider(PlacementRequest request, InstanceEntity instance) {
    AgentPlacementMeta meta =
        instance.getAgentId() == null
            ? null
            : request.agentMetaByAgentId().get(instance.getAgentId());
    return meta != null && AgentPlacementMeta.POOL_PROVIDER.equals(meta.pool());
  }

  private record Leg(List<InstanceEntity> ranked, String affinityTarget) {}

  private static final class CauseTracker {

    private boolean fullSeen;

    private boolean quotaBlocked;

    private boolean boundUsableSeen;
  }

  private static Leg pickFromPool(
      PlacementRequest request,
      List<InstanceEntity> pool,
      String site,
      boolean providerLeg,
      CauseTracker tracker) {
    List<InstanceEntity> usable = new ArrayList<>();
    for (InstanceEntity instance : pool) {
      if (admits(request, instance, site, providerLeg, tracker)) {
        usable.add(instance);
      }
    }
    if (usable.isEmpty()) {
      return new Leg(List.of(), null);
    }

    if (request.affinityInstance() != null) {
      for (InstanceEntity instance : usable) {
        if (instance.getName().equals(request.affinityInstance())) {
          List<InstanceEntity> ranked = new ArrayList<>();
          ranked.add(instance);
          ranked.addAll(sortByScore(request, usable, instance.getName()));
          return new Leg(List.copyOf(ranked), request.affinityInstance());
        }
      }
    }
    return new Leg(sortByScore(request, usable, null), null);
  }

  private static boolean admits(
      PlacementRequest request,
      InstanceEntity instance,
      String site,
      boolean providerLeg,
      CauseTracker tracker) {
    return passesSiteHealthVersion(request, instance, site)
        && passesCapacityPrefilter(request, instance, tracker)
        && passesGroupAndQuota(request, instance, providerLeg, tracker);
  }

  private static boolean passesSiteHealthVersion(
      PlacementRequest request, InstanceEntity instance, String site) {
    if (site != null && !site.equals(instance.getSite())) {
      return false;
    }
    if (!instance.isHealthy()) {
      return false;
    }
    return request.requestedVersion() == null
        || VersionMatcher.matches(List.of(request.requestedVersion()), instance.getVersion());
  }

  private static boolean passesCapacityPrefilter(
      PlacementRequest request, InstanceEntity instance, CauseTracker tracker) {
    Long active = request.activeSlotsByInstance().get(instance.getName());
    if (instance.getCapacity() != null && active != null && active >= instance.getCapacity()) {
      tracker.fullSeen = true;
      return false;
    }
    return true;
  }

  private static boolean passesGroupAndQuota(
      PlacementRequest request,
      InstanceEntity instance,
      boolean providerLeg,
      CauseTracker tracker) {
    boolean boundMember =
        !request.groupBoundInstances().isEmpty()
            && request.groupBoundInstances().contains(instance.getName());
    if (boundMember) {
      tracker.boundUsableSeen = true;
    }
    if (!request.groupBoundInstances().isEmpty() && !boundMember) {
      return false;
    }
    if (providerLeg
        && request.providerQuota() != null
        && request.providerSlotCount() >= request.providerQuota()) {
      tracker.quotaBlocked = true;
      return false;
    }
    return true;
  }

  private static List<InstanceEntity> sortByScore(
      PlacementRequest request, List<InstanceEntity> usable, String excludedInstance) {
    return usable.stream()
        .filter(i -> !i.getName().equals(excludedInstance))
        .sorted(
            Comparator.comparingDouble((InstanceEntity i) -> score(request, i))
                .thenComparing(InstanceEntity::getName))
        .toList();
  }

  private static double score(PlacementRequest request, InstanceEntity instance) {
    AgentPlacementMeta meta =
        instance.getAgentId() == null
            ? null
            : request.agentMetaByAgentId().get(instance.getAgentId());
    double weight = meta == null ? 1.0 : meta.weight();
    long active = request.activeSlotsByInstance().getOrDefault(instance.getName(), 0L);
    long queued =
        instance.getAgentId() == null
            ? 0L
            : request.queuedOpsByAgent().getOrDefault(instance.getAgentId(), 0L);
    return (active + queued + 1) / weight;
  }

  private static PlacementDecision reject(
      PlacementRequest request, boolean platform, CauseTracker tracker) {
    if (!request.groupBoundInstances().isEmpty() && !tracker.boundUsableSeen) {
      return rejection(
          PlacementFailure.GROUP_BOUND_UNAVAILABLE,
          "credential group bound instance(s) "
              + request.groupBoundInstances()
              + " unavailable for category "
              + request.category()
              + " - placement refuses cross-site migration (wait for recovery, or release and"
              + " regroup)");
    }
    if (!platform && !request.providerFallbackEnabled()) {
      return rejection(
          PlacementFailure.SITES_EXHAUSTED_FALLBACK_DISABLED,
          "tenant "
              + request.tenantId()
              + " site sequence exhausted ("
              + (request.sitePriority().isEmpty() ? "no site filter" : request.sitePriority())
              + ") and provider fallback disabled - release slots, restore site capacity, or"
              + " enable providerFallback (ka_tenant.provider_fallback)");
    }
    if (tracker.quotaBlocked) {
      return rejection(
          PlacementFailure.PROVIDER_QUOTA_EXHAUSTED,
          quotaExhaustedMessage(
              request.tenantId(), request.providerQuota(), request.providerSlotCount()));
    }
    if (tracker.fullSeen) {
      return rejection(
          PlacementFailure.ALL_AT_CAPACITY,
          "all candidate instances at capacity for category " + request.category());
    }
    return rejection(
        PlacementFailure.NO_HEALTHY,
        "no healthy instance for category " + request.category() + " in the placement pool");
  }

  private static PlacementDecision rejection(PlacementFailure reason, String message) {
    Objects.requireNonNull(reason, "rejection reason");
    return new PlacementDecision(
        List.of(), null, false, new PlacementDecision.Rejection(reason, message));
  }

  public static String quotaExhaustedMessage(String tenantId, Integer quota, long active) {
    return "provider pool quota exhausted for tenant "
        + tenantId
        + " (quota="
        + quota
        + ", active="
        + active
        + ")";
  }
}
