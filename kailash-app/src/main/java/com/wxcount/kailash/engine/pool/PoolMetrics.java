/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.pool;

import com.wxcount.kailash.engine.pool.model.PgPoolResourceState;
import com.wxcount.kailash.engine.pool.model.PoolCountProjection;
import com.wxcount.kailash.engine.pool.model.PoolWaitProjection;
import com.wxcount.kailash.engine.pool.service.PoolPrewarmService;
import io.micrometer.core.instrument.DistributionSummary;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.Meter;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import java.time.Duration;
import java.time.Instant;
import java.util.Collection;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Component;

@Component
public class PoolMetrics {

  private final MeterRegistry registry;
  private final PoolPrewarmService prewarmService;
  private final Set<PoolKey> resourceGaugeKeys = ConcurrentHashMap.newKeySet();
  private final Set<PoolKey> waitGaugeKeys = ConcurrentHashMap.newKeySet();

  PoolMetrics(ObjectProvider<MeterRegistry> registryProvider, PoolPrewarmService prewarmService) {
    this.registry = registryProvider.getIfAvailable();
    this.prewarmService = prewarmService;
  }

  public record PoolKey(String instanceName, PgPoolResourceState state) {
    public PoolKey {
      Objects.requireNonNull(instanceName, "instanceName");
      Objects.requireNonNull(state, "state");
    }
  }

  public void update(Map<PoolKey, Long> counts, Map<PoolKey, Instant> oldestSince) {
    Set<String> instanceNames = new HashSet<>();
    for (PoolKey key : counts.keySet()) {
      instanceNames.add(key.instanceName());
    }
    update(counts, oldestSince, instanceNames);
  }

  public void update(
      Map<PoolKey, Long> counts,
      Map<PoolKey, Instant> oldestSince,
      Collection<String> instanceNames) {
    if (registry == null) {
      return;
    }
    GaugeKeys keys = desiredKeys(counts, oldestSince, instanceNames);
    for (PoolKey key : keys.resourceKeys()) {
      resourceGaugeKeys.add(key);
      Gauge.builder("kailash.pool.resources", this, metrics -> metrics.count(key))
          .tag("instance_name", key.instanceName())
          .tag("state", key.state().name())
          .tag("layer", "empty")
          .strongReference(true)
          .register(registry);
    }
    for (PoolKey key : keys.waitKeys()) {
      waitGaugeKeys.add(key);
      Gauge.builder("kailash.pool.wait.oldest", this, metrics -> metrics.oldestSeconds(key))
          .baseUnit("seconds")
          .tag("instance_name", key.instanceName())
          .tag("state", key.state().name())
          .tag("layer", "empty")
          .strongReference(true)
          .register(registry);
    }
    removeStaleGauges("kailash.pool.resources", resourceGaugeKeys, keys.resourceKeys());
    removeStaleGauges("kailash.pool.wait.oldest", waitGaugeKeys, keys.waitKeys());
  }

  private record GaugeKeys(Set<PoolKey> resourceKeys, Set<PoolKey> waitKeys) {}

  private static GaugeKeys desiredKeys(
      Map<PoolKey, Long> counts,
      Map<PoolKey, Instant> oldestSince,
      Collection<String> instanceNames) {
    Set<PoolKey> resourceKeys = new HashSet<>();
    Set<PoolKey> waitKeys = new HashSet<>();
    for (PoolKey key : counts.keySet()) {
      if (instanceNames.contains(key.instanceName())) {
        resourceKeys.add(key);
      }
    }
    for (PoolKey key : oldestSince.keySet()) {
      if (instanceNames.contains(key.instanceName()) && isWaitingState(key.state())) {
        waitKeys.add(key);
      }
    }
    for (String instanceName : instanceNames) {
      for (PgPoolResourceState state : EnumSet.allOf(PgPoolResourceState.class)) {
        PoolKey key = new PoolKey(instanceName, state);
        resourceKeys.add(key);
        if (isWaitingState(state)) {
          waitKeys.add(key);
        }
      }
    }
    return new GaugeKeys(resourceKeys, waitKeys);
  }

  private void removeStaleGauges(
      String name, Set<PoolKey> registeredKeys, Set<PoolKey> desiredKeys) {
    registeredKeys.removeIf(
        key -> {
          if (desiredKeys.contains(key)) {
            return false;
          }
          Meter meter =
              registry
                  .find(name)
                  .tags(
                      "instance_name",
                      key.instanceName(),
                      "state",
                      key.state().name(),
                      "layer",
                      "empty")
                  .meter();
          if (meter != null) {
            registry.remove(meter);
          }
          return true;
        });
  }

  public double oldestSeconds(PoolKey key) {
    for (PoolWaitProjection row : prewarmService.oldestWaits()) {
      if (key.instanceName().equals(row.getInstanceName())
          && key.state() == row.getState()
          && row.getMinWaitSince() != null) {
        return Math.max(0L, Duration.between(row.getMinWaitSince(), Instant.now()).toMillis())
            / 1000.0;
      }
    }
    return 0.0;
  }

  private static boolean isWaitingState(PgPoolResourceState state) {
    return state == PgPoolResourceState.REVOKING
        || state == PgPoolResourceState.RECYCLING
        || state == PgPoolResourceState.PREPARING
        || state == PgPoolResourceState.DISCARDING;
  }

  public void recordAcquire(String result) {
    if (registry != null) {
      registry
          .counter("kailash.pool.acquire", "result", result, "category", "postgresql")
          .increment();
    }
  }

  public void recordReleaseToReady(String instanceName, double seconds) {
    if (registry != null) {
      DistributionSummary.builder("kailash.pool.release.to.ready")
          .baseUnit("seconds")
          .publishPercentileHistogram()
          .tag("instance_name", instanceName)
          .tag("layer", "empty")
          .register(registry)
          .record(seconds);
    }
  }

  public Timer.Sample startRecycleTimer() {
    return registry == null ? null : Timer.start(registry);
  }

  public void recordRecycle(Timer.Sample sample, String instanceName, String outcome) {
    if (registry == null || sample == null) {
      return;
    }
    sample.stop(
        Timer.builder("kailash.pool.recycle")
            .tag("instance_name", instanceName)
            .tag("outcome", outcome)
            .tag("layer", "empty")
            .register(registry));
  }

  private double count(PoolKey key) {
    for (PoolCountProjection row : prewarmService.resourceCounts()) {
      if (key.instanceName().equals(row.getInstanceName()) && key.state() == row.getState()) {
        return row.getResourceCount();
      }
    }
    return 0.0;
  }
}
