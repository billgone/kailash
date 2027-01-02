/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.pool;

import com.wxcount.kailash.engine.pool.model.PgPoolResourceState;
import com.wxcount.kailash.engine.pool.model.PoolCountProjection;
import com.wxcount.kailash.engine.pool.model.PoolWaitProjection;
import com.wxcount.kailash.engine.pool.service.PoolPrewarmService;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class PoolMetricsTest {

  @Test
  void updateRegistersDesignNamesAndQueriesOnScrape() {
    SimpleMeterRegistry registry = new SimpleMeterRegistry();
    PoolPrewarmService prewarm = mock(PoolPrewarmService.class);
    PoolMetrics metrics = new PoolMetrics(registryProvider(registry), prewarm);
    PoolMetrics.PoolKey ready = new PoolMetrics.PoolKey("pg-a", PgPoolResourceState.READY);
    PoolMetrics.PoolKey recycling = new PoolMetrics.PoolKey("pg-a", PgPoolResourceState.RECYCLING);
    Instant since = Instant.now().minusSeconds(10);
    PoolCountProjection count = mock(PoolCountProjection.class);
    when(count.getInstanceName()).thenReturn("pg-a");
    when(count.getState()).thenReturn(PgPoolResourceState.READY);
    when(count.getResourceCount()).thenReturn(2L);
    PoolWaitProjection wait = mock(PoolWaitProjection.class);
    when(wait.getInstanceName()).thenReturn("pg-a");
    when(wait.getState()).thenReturn(PgPoolResourceState.RECYCLING);
    when(wait.getMinWaitSince()).thenReturn(since);
    when(prewarm.resourceCounts()).thenReturn(List.of(count));
    when(prewarm.oldestWaits()).thenReturn(List.of(wait));

    metrics.update(Map.of(ready, 2L, recycling, 1L), Map.of(recycling, since));

    assertThat(registry.get("kailash.pool.resources").tag("state", "READY").gauge().value())
        .isEqualTo(2.0);
    assertThat(registry.get("kailash.pool.wait.oldest").tag("state", "RECYCLING").gauge().value())
        .isGreaterThanOrEqualTo(10.0);
    assertThat(registry.find("kailash.pool.wait.oldest").tag("state", "READY").gauge()).isNull();

    when(count.getResourceCount()).thenReturn(3L);
    when(wait.getMinWaitSince()).thenReturn(Instant.now().minusSeconds(20));
    assertThat(registry.get("kailash.pool.resources").tag("state", "READY").gauge().value())
        .isEqualTo(3.0);
    assertThat(registry.get("kailash.pool.wait.oldest").tag("state", "RECYCLING").gauge().value())
        .isGreaterThanOrEqualTo(20.0);
  }

  @Test
  void declaredInstanceWithNoRowsStillRegistersReadyZeroGauge() {
    SimpleMeterRegistry registry = new SimpleMeterRegistry();
    PoolPrewarmService prewarm = mock(PoolPrewarmService.class);
    when(prewarm.resourceCounts()).thenReturn(List.of());
    when(prewarm.oldestWaits()).thenReturn(List.of());
    PoolMetrics metrics = new PoolMetrics(registryProvider(registry), prewarm);

    metrics.update(Map.of(), Map.of(), List.of("pg-empty"));

    assertThat(
            registry
                .get("kailash.pool.resources")
                .tag("instance_name", "pg-empty")
                .tag("state", "READY")
                .gauge()
                .value())
        .isZero();
    assertThat(
            registry
                .get("kailash.pool.wait.oldest")
                .tag("instance_name", "pg-empty")
                .tag("state", "PREPARING")
                .gauge()
                .value())
        .isZero();
  }

  @Test
  void disabledInstanceRemovesPreviouslyRegisteredGauges() {
    SimpleMeterRegistry registry = new SimpleMeterRegistry();
    PoolPrewarmService prewarm = mock(PoolPrewarmService.class);
    when(prewarm.resourceCounts()).thenReturn(List.of());
    when(prewarm.oldestWaits()).thenReturn(List.of());
    PoolMetrics metrics = new PoolMetrics(registryProvider(registry), prewarm);

    metrics.update(Map.of(), Map.of(), List.of("pg-disabled"));
    metrics.update(Map.of(), Map.of(), List.of());

    assertThat(
            registry
                .find("kailash.pool.resources")
                .tag("instance_name", "pg-disabled")
                .tag("state", "READY")
                .gauge())
        .isNull();
    assertThat(
            registry
                .find("kailash.pool.wait.oldest")
                .tag("instance_name", "pg-disabled")
                .tag("state", "PREPARING")
                .gauge())
        .isNull();
  }

  @Test
  void recordsAcquireReleaseAndRecycleWithDesignTypes() {
    SimpleMeterRegistry registry = new SimpleMeterRegistry();
    PoolMetrics metrics =
        new PoolMetrics(registryProvider(registry), mock(PoolPrewarmService.class));

    metrics.recordAcquire("hit");
    metrics.recordReleaseToReady("pg-a", 0.25);
    io.micrometer.core.instrument.Timer.Sample sample = metrics.startRecycleTimer();
    metrics.recordRecycle(sample, "pg-a", "success");

    assertThat(registry.get("kailash.pool.acquire").tag("result", "hit").counter().count())
        .isEqualTo(1.0);
    assertThat(registry.get("kailash.pool.release.to.ready").summary().count()).isEqualTo(1L);
    assertThat(registry.get("kailash.pool.recycle").tag("outcome", "success").timer().count())
        .isEqualTo(1L);
  }

  @Test
  void missingRegistryIsNoOp() {
    PoolMetrics metrics = new PoolMetrics(registryProvider(null), mock(PoolPrewarmService.class));

    metrics.update(Map.of(), Map.of());
    metrics.recordAcquire("miss");
    metrics.recordReleaseToReady("pg-a", 1.0);
    metrics.recordRecycle(null, "pg-a", "failure");
    assertThat(metrics.oldestSeconds(new PoolMetrics.PoolKey("pg-a", PgPoolResourceState.READY)))
        .isZero();
  }

  @SuppressWarnings("unchecked")
  private static ObjectProvider<MeterRegistry> registryProvider(MeterRegistry registry) {
    ObjectProvider<MeterRegistry> provider = mock(ObjectProvider.class);
    when(provider.getIfAvailable()).thenReturn(registry);
    return provider;
  }
}
