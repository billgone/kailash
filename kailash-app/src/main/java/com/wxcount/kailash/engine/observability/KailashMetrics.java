/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.observability;

import com.wxcount.common.error.SystemErrorCode;
import com.wxcount.common.exception.InternalErrorException;
import com.wxcount.kailash.engine.config.KailashEngineBeans;
import com.wxcount.kailash.engine.slot.service.CategoryService;
import com.wxcount.kailash.sdk.dto.CategoryInfo;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import java.time.Duration;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;
import org.springframework.context.annotation.DependsOn;
import org.springframework.stereotype.Component;

@Component
@DependsOn(KailashEngineBeans.KAILASH_META_JSON_INITIALIZER_BEAN)
public class KailashMetrics {

  private final MeterRegistry registry;
  private final CategoryService categoryService;

  private final Timer slotAcquireTimer;
  private final Counter sweeperReclaimedCounter;
  private final Counter authFailuresCounter;
  private final Counter idempotentHitCounter;
  private final Counter idempotencyCollisionCounter;
  private final Map<String, Timer> bearerAuthTimers = new HashMap<>();

  private final java.util.Map<String, Gauge> slotActiveGauges =
      new java.util.concurrent.ConcurrentHashMap<>();
  private final java.util.Map<String, Gauge> instanceHealthyGauges =
      new java.util.concurrent.ConcurrentHashMap<>();

  public KailashMetrics(MeterRegistry registry, CategoryService categoryService) {
    this.registry = registry;
    this.categoryService = categoryService;
    this.slotAcquireTimer = Timer.builder("kailash.slot.acquire").register(registry);
    this.sweeperReclaimedCounter = Counter.builder("kailash.sweeper.reclaimed").register(registry);
    this.authFailuresCounter = Counter.builder("kailash.auth.failures").register(registry);
    this.idempotentHitCounter = Counter.builder("kailash.slot.idempotent.hit").register(registry);
    this.idempotencyCollisionCounter =
        Counter.builder("kailash.slot.idempotent.collision").register(registry);
    for (String outcome : List.of("hit", "miss", "rejected", "error")) {
      bearerAuthTimers.put(
          outcome, Timer.builder("kailash.auth.bearer").tag("outcome", outcome).register(registry));
    }
  }

  @jakarta.annotation.PostConstruct
  void registerCategoryGauges() {
    for (CategoryInfo info : categoryService.listCategories(null)) {
      slotActiveGauge(info.category());
      instanceHealthyGauge(info.category());
    }
  }

  public void recordAcquire(long durationMs) {
    slotAcquireTimer.record(durationMs, TimeUnit.MILLISECONDS);
  }

  public void incrementSweeperReclaimed() {
    sweeperReclaimedCounter.increment();
  }

  public void incrementAuthFailure() {
    authFailuresCounter.increment();
  }

  public void recordBearerAuth(Duration duration, String outcome) {
    Timer timer = bearerAuthTimers.get(outcome);
    if (timer == null) {
      throw new InternalErrorException(
          SystemErrorCode.ILLEGAL_STATE, "不支持的 Bearer 认证指标结果: " + outcome);
    }
    timer.record(duration);
  }

  public void incrementIdempotentHit() {
    idempotentHitCounter.increment();
  }

  public void incrementIdempotencyCollision() {
    idempotencyCollisionCounter.increment();
  }

  public Gauge slotActiveGauge(String category) {
    return slotActiveGauges.computeIfAbsent(
        category,
        c ->
            Gauge.builder(
                    "kailash.slots.active",
                    gaugeSupplier(() -> categoryService.countActiveSlots(c)))
                .tag("category", c)
                .register(registry));
  }

  public Gauge instanceHealthyGauge(String category) {
    return instanceHealthyGauges.computeIfAbsent(
        category,
        c ->
            Gauge.builder(
                    "kailash.instances.healthy",
                    gaugeSupplier(() -> categoryService.countHealthyInstances(c)))
                .tag("category", c)
                .register(registry));
  }

  private static Supplier<Number> gaugeSupplier(Supplier<Long> source) {
    return source::get;
  }
}
