/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.agent.service;

import io.prometheus.metrics.model.snapshots.MetricSnapshot;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.LongSupplier;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

@Component
public class AgentMetricsStore {

  private final ConcurrentMap<String, AgentRecord> records = new ConcurrentHashMap<>();

  private final LongSupplier nanoClock;

  @Autowired
  public AgentMetricsStore() {
    this(System::nanoTime);
  }

  AgentMetricsStore(LongSupplier nanoClock) {
    this.nanoClock = nanoClock;
  }

  public boolean register(String agentId) {
    AgentRecord created = new AgentRecord();
    created.connected.set(true);
    AgentRecord existing = records.putIfAbsent(agentId, created);
    if (existing == null) {
      return true;
    }
    existing.connected.set(true);
    return false;
  }

  public void markDisconnected(String agentId) {
    AgentRecord record = records.get(agentId);
    if (record == null) {
      return;
    }
    record.connected.set(false);
    record.forwarded.set(List.of());
  }

  public boolean forget(String agentId) {
    return records.remove(agentId) != null;
  }

  public boolean exists(String agentId) {
    return records.containsKey(agentId);
  }

  public List<String> connectedAgentIds() {
    return records.entrySet().stream()
        .filter(entry -> entry.getValue().connected.get())
        .map(Map.Entry::getKey)
        .sorted()
        .toList();
  }

  public boolean isConnected(String agentId) {
    AgentRecord record = records.get(agentId);
    return record != null && record.connected.get();
  }

  public PullLock tryLock(String agentId) {
    AgentRecord record = records.get(agentId);
    if (record == null) {
      return null;
    }
    return record.pullPermits.tryAcquire() ? new PullLock(record) : null;
  }

  public PullLock lock(String agentId, Duration maxWait) throws InterruptedException {
    AgentRecord record = records.get(agentId);
    if (record == null) {
      return null;
    }
    boolean acquired = record.pullPermits.tryAcquire(maxWait.toMillis(), TimeUnit.MILLISECONDS);
    return acquired ? new PullLock(record) : null;
  }

  public boolean recordSuccess(String agentId, List<MetricSnapshot> forwarded) {
    AgentRecord record = records.get(agentId);
    if (record == null || !record.connected.get()) {
      return false;
    }
    record.forwarded.set(List.copyOf(forwarded));
    record.lastSuccessNanos.set(nanoClock.getAsLong());
    record.consecutiveFailures = 0;
    record.lastFailureLogAtNanos.clear();
    return true;
  }

  public void recordFailure(String agentId, String reason) {
    AgentRecord record = records.get(agentId);
    if (record == null) {
      return;
    }
    record.consecutiveFailures++;
    record.failureCounts.merge(reason, 1L, Long::sum);
  }

  List<MetricSnapshot> forwarded(String agentId) {
    AgentRecord record = records.get(agentId);
    return record == null ? List.of() : record.forwarded.get();
  }

  public List<ExposedAgent> exposedAgents(Duration staleAfter) {
    long nowNanos = nanoClock.getAsLong();
    long staleNanos = staleAfter.toNanos();
    List<ExposedAgent> result = new ArrayList<>();
    for (Map.Entry<String, AgentRecord> entry : records.entrySet()) {
      AgentRecord record = entry.getValue();
      if (!record.connected.get()
          || record.forwarded.get().isEmpty()
          || nowNanos - record.lastSuccessNanos.get() > staleNanos) {
        continue;
      }
      result.add(new ExposedAgent(entry.getKey(), record.forwarded.get()));
    }
    result.sort(Comparator.comparing(ExposedAgent::agentId));
    return result;
  }

  public boolean shouldLogFailure(String agentId, String reason, Duration minInterval) {
    AgentRecord record = records.get(agentId);
    if (record == null) {
      return false;
    }
    Long lastLogged = record.lastFailureLogAtNanos.get(reason);
    return lastLogged == null || nanoClock.getAsLong() - lastLogged >= minInterval.toNanos();
  }

  public void markFailureLogged(String agentId, String reason) {
    AgentRecord record = records.get(agentId);
    if (record == null) {
      return;
    }
    record.lastFailureLogAtNanos.put(reason, nanoClock.getAsLong());
  }

  public long consecutiveFailures(String agentId) {
    AgentRecord record = records.get(agentId);
    return record == null ? 0 : record.consecutiveFailures;
  }

  public record ExposedAgent(String agentId, List<MetricSnapshot> families) {}

  private static final class AgentRecord {

    private final AtomicBoolean connected = new AtomicBoolean();

    private final AtomicReference<List<MetricSnapshot>> forwarded =
        new AtomicReference<>(List.of());

    private final AtomicLong lastSuccessNanos = new AtomicLong();

    private long consecutiveFailures;

    private final Map<String, Long> failureCounts = new ConcurrentHashMap<>();

    private final Map<String, Long> lastFailureLogAtNanos = new ConcurrentHashMap<>();

    private final Semaphore pullPermits = new Semaphore(1);
  }

  public final class PullLock implements AutoCloseable {

    private final AgentRecord record;
    private final AtomicBoolean released = new AtomicBoolean();

    private PullLock(AgentRecord record) {
      this.record = record;
    }

    @Override
    public void close() {
      if (released.compareAndSet(false, true)) {
        record.pullPermits.release();
      }
    }
  }
}
