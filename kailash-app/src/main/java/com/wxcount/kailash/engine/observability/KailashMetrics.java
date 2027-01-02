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
import com.wxcount.kailash.sdk.error.KailashErrorCode;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.Meter;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import jakarta.annotation.PostConstruct;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Supplier;
import org.springframework.context.annotation.DependsOn;
import org.springframework.stereotype.Component;

@Component
@DependsOn(KailashEngineBeans.KAILASH_META_JSON_INITIALIZER_BEAN)
public class KailashMetrics {

  private static final String SOURCE_TAG = "kailash_source";

  private static final String METRICS_UP = "kailash.agent.metrics.up";
  private static final String METRICS_PULL_FAILURES = "kailash.agent.metrics.pull.failures";
  private static final String METRICS_PULL = "kailash.agent.metrics.pull";
  private static final String METRICS_WITHHELD_FAMILIES = "kailash.agent.metrics.withheld.families";
  private static final String METRICS_FORWARDING_ERRORS = "kailash.agent.metrics.forwarding.errors";

  private static final List<String> AGENT_SCOPED_METER_NAMES =
      List.of(METRICS_UP, METRICS_PULL_FAILURES, METRICS_PULL, METRICS_WITHHELD_FAMILIES);

  private final MeterRegistry registry;
  private final CategoryService categoryService;

  private final Timer slotAcquireTimer;
  private final Counter sweeperReclaimedCounter;
  private final Counter authFailuresCounter;
  private final Counter idempotentHitCounter;
  private final Counter idempotencyCollisionCounter;
  private final Map<String, Timer> bearerAuthTimers = new ConcurrentHashMap<>();

  private final Counter agentMetricsForwardingErrorsCounter;

  private final Map<String, Gauge> slotActiveGauges = new ConcurrentHashMap<>();
  private final Map<String, Gauge> instanceHealthyGauges = new ConcurrentHashMap<>();

  private final Map<String, AgentMeters> agentMeters = new ConcurrentHashMap<>();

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
    this.agentMetricsForwardingErrorsCounter =
        Counter.builder(METRICS_FORWARDING_ERRORS).register(registry);
  }

  @PostConstruct
  void registerCategoryGauges() {
    for (CategoryInfo info : categoryService.listCategories(null)) {
      slotActiveGauge(info.category());
      instanceHealthyGauge(info.category());
    }
  }

  public void recordCredentialGroupOperation(String operation, String outcome, long durationMs) {
    Timer.builder("kailash.slot.credential-group.operation")
        .tag("operation", operation)
        .tag("outcome", outcome)
        .register(registry)
        .record(durationMs, TimeUnit.MILLISECONDS);
  }

  public void recordAcquire(long durationMs) {
    slotAcquireTimer.record(durationMs, TimeUnit.MILLISECONDS);
  }

  public void recordSlotPhase(String operation, String phase, String outcome, long durationMs) {
    Timer.builder("kailash.slot.phase")
        .tag("operation", operation)
        .tag("phase", phase)
        .tag("outcome", outcome)
        .register(registry)
        .record(durationMs, TimeUnit.MILLISECONDS);
  }

  public void recordAgentOperation(String op, String phase, String outcome, long durationMs) {
    recordAgentOperation(op, phase, outcome, durationMs, "none");
  }

  public void recordAgentOperation(
      String op, String phase, String outcome, long durationMs, String poolAction) {
    if (poolAction == null
        || !Set.of("none", "REVOKE", "RECYCLE", "DISCARD").contains(poolAction)) {
      throw new InternalErrorException(
          SystemErrorCode.ILLEGAL_STATE, "不支持的 agent operation poolAction: " + poolAction);
    }
    Timer.builder("kailash.agent.operation")
        .tag("op", op)
        .tag("phase", phase)
        .tag("outcome", outcome)
        .tag("poolAction", poolAction)
        .register(registry)
        .record(durationMs, TimeUnit.MILLISECONDS);
  }

  public void incrementSweeperReclaimed() {
    sweeperReclaimedCounter.increment();
  }

  public void incrementAuthFailure() {
    authFailuresCounter.increment();
  }

  public void recordBearerAuth(Duration duration, String outcome) {
    Timer timer = outcome == null ? null : bearerAuthTimers.get(outcome);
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

  public void registerAgentMetrics(String agentId) {
    agentMeters.computeIfAbsent(agentId, id -> new AgentMeters(registry, id));
  }

  public void unregisterAgentMetrics(String agentId) {
    agentMeters.remove(agentId);
    for (String name : AGENT_SCOPED_METER_NAMES) {
      for (Meter meter : registry.find(name).tags(SOURCE_TAG, agentId).meters()) {
        registry.remove(meter);
      }
    }
  }

  public void setAgentMetricsUp(String agentId, boolean up) {
    requireAgentMeters(agentId).up.set(up ? 1 : 0);
  }

  public void incrementAgentMetricsPullFailures(String agentId, String reason) {
    requireAgentMeters(agentId);
    Counter.builder(METRICS_PULL_FAILURES)
        .tag(SOURCE_TAG, agentId)
        .tag("reason", reason)
        .register(registry)
        .increment();
  }

  public void recordAgentMetricsPull(String agentId, String trigger, long durationMs) {
    requireAgentMeters(agentId);
    Timer.builder(METRICS_PULL)
        .tag(SOURCE_TAG, agentId)
        .tag("trigger", trigger)
        .register(registry)
        .record(durationMs, TimeUnit.MILLISECONDS);
  }

  public void setAgentMetricsWithheldFamilies(String agentId, int count) {
    requireAgentMeters(agentId).withheldFamilies.set(count);
  }

  public void incrementAgentMetricsForwardingErrors() {
    agentMetricsForwardingErrorsCounter.increment();
  }

  private AgentMeters requireAgentMeters(String agentId) {
    AgentMeters meters = agentMeters.get(agentId);
    if (meters == null) {
      throw new InternalErrorException(
          KailashErrorCode.INTERNAL_ERROR,
          "agent metrics not registered, call registerAgentMetrics first, agentId=" + agentId);
    }
    return meters;
  }

  private static final class AgentMeters {

    private final AtomicInteger up = new AtomicInteger();
    private final AtomicInteger withheldFamilies = new AtomicInteger();

    private AgentMeters(MeterRegistry registry, String agentId) {
      Gauge.builder(METRICS_UP, up, AtomicInteger::doubleValue)
          .tag(SOURCE_TAG, agentId)
          .register(registry);
      Gauge.builder(METRICS_WITHHELD_FAMILIES, withheldFamilies, AtomicInteger::doubleValue)
          .tag(SOURCE_TAG, agentId)
          .register(registry);
    }
  }
}
