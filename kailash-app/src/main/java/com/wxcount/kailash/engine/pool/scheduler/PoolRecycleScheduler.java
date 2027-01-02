/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.pool.scheduler;

import com.wxcount.kailash.engine.pool.PoolProperties;
import com.wxcount.kailash.engine.slot.facade.PoolFacade;
import com.wxcount.kailash.engine.slot.facade.PoolFacade.PoolWorkItem;
import jakarta.annotation.PreDestroy;
import java.time.Duration;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
@Slf4j
public class PoolRecycleScheduler {

  private final PoolFacade poolFacade;
  private final ExecutorService executor;
  private final AtomicInteger pendingTasks = new AtomicInteger();
  private final Set<String> queuedOrRunning = ConcurrentHashMap.newKeySet();

  public PoolRecycleScheduler(PoolFacade poolFacade, PoolProperties properties) {
    this.poolFacade = poolFacade;
    this.executor =
        Executors.newFixedThreadPool(Math.max(1, properties.getWorker().getParallelism()));
  }

  @Scheduled(fixedDelayString = "${kailash.pool.worker.scan-interval:1s}")
  public void scheduledScan() {
    scan();
  }

  public int scan() {
    poolFacade.poolMaintenance();
    List<PoolWorkItem> candidates = poolFacade.workerCandidates();
    for (PoolWorkItem candidate : candidates) {
      if (!queuedOrRunning.add(candidate.resourceId())) {
        continue;
      }
      pendingTasks.incrementAndGet();
      try {
        executor.execute(
            () -> {
              try {
                poolFacade.processWorkerCandidate(candidate.resourceId());
              } catch (RuntimeException e) {
                log.warn(
                    "[pool-worker] unexpected task failure, resourceId={}, instanceName={},"
                        + " reason={}",
                    candidate.resourceId(),
                    candidate.instanceName(),
                    e.getClass().getSimpleName());
              } finally {
                pendingTasks.decrementAndGet();
                queuedOrRunning.remove(candidate.resourceId());
              }
            });
      } catch (RuntimeException e) {
        pendingTasks.decrementAndGet();
        queuedOrRunning.remove(candidate.resourceId());
        throw e;
      }
    }
    return candidates.size();
  }

  public boolean awaitIdle(Duration timeout) {
    long deadline = System.nanoTime() + timeout.toNanos();
    while (pendingTasks.get() > 0) {
      if (System.nanoTime() >= deadline) {
        return false;
      }
      try {
        TimeUnit.MILLISECONDS.sleep(10);
      } catch (InterruptedException e) {
        Thread.currentThread().interrupt();
        return false;
      }
    }
    return true;
  }

  @PreDestroy
  void close() {
    executor.shutdownNow();
  }
}
