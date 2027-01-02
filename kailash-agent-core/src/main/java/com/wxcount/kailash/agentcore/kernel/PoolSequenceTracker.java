/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.agentcore.kernel;

import com.wxcount.common.exception.BadRequestException;
import com.wxcount.kailash.sdk.error.KailashErrorCode;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.locks.ReentrantLock;
import lombok.extern.slf4j.Slf4j;

@Slf4j
public final class PoolSequenceTracker {

  public static final int DEFAULT_TOMBSTONE_CAPACITY = 10_000;

  private final int tombstoneCapacity;
  private final ReentrantLock lock = new ReentrantLock();
  private final Map<String, Sequence> active;

  @SuppressWarnings("PMD.LooseCoupling")
  private final LinkedHashMap<String, Sequence> tombstones;

  private boolean evictionWarningLogged;
  private long tombstoneEvictions;

  public PoolSequenceTracker() {
    this(DEFAULT_TOMBSTONE_CAPACITY);
  }

  public PoolSequenceTracker(int tombstoneCapacity) {
    if (tombstoneCapacity < 1) {
      throw invalid("tombstoneCapacity must be >= 1");
    }
    this.tombstoneCapacity = tombstoneCapacity;
    this.active = new HashMap<>();
    this.tombstones = new LinkedHashMap<>(16, 0.75f, true);
  }

  public void accept(String resourceId, Long generation, Long attempt) {
    accept(resourceId, generation, attempt, "LEGACY");
  }

  public void accept(String resourceId, Long generation, Long attempt, String operation) {
    lock.lock();
    try {
      if (resourceId == null) {
        return;
      }
      String normalizedOperation =
          operation == null ? "LEGACY" : operation.toUpperCase(Locale.ROOT);
      Sequence tombstone = tombstones.get(resourceId);
      if (tombstone != null) {
        if (!"DISCARD".equals(normalizedOperation)) {
          throw invalid("pool resource has been discarded: " + resourceId);
        }
        long nextGeneration = generation == null ? tombstone.generation() : generation;
        long nextAttempt = attempt == null ? tombstone.attempt() : attempt;
        if (nextGeneration < tombstone.generation()) {
          throw stale("generation", resourceId, nextGeneration, tombstone.generation());
        }
        if (nextAttempt < tombstone.attempt()) {
          throw stale("attempt", resourceId, nextAttempt, tombstone.attempt());
        }
        tombstones.put(resourceId, new Sequence(nextGeneration, nextAttempt));
        return;
      }
      Sequence previous = active.get(resourceId);
      if (previous != null) {
        if (generation != null && generation < previous.generation()) {
          throw stale("generation", resourceId, generation, previous.generation());
        }
        if (attempt != null && attempt < previous.attempt()) {
          throw stale("attempt", resourceId, attempt, previous.attempt());
        }
      }
      long nextGeneration =
          generation == null ? (previous == null ? 0L : previous.generation()) : generation;
      long nextAttempt = attempt == null ? (previous == null ? 0L : previous.attempt()) : attempt;
      active.put(resourceId, new Sequence(nextGeneration, nextAttempt));
    } finally {
      lock.unlock();
    }
  }

  public void discard(String resourceId) {
    lock.lock();
    try {
      if (resourceId == null) {
        return;
      }
      Sequence sequence = active.remove(resourceId);
      tombstones.put(resourceId, sequence == null ? new Sequence(0L, 0L) : sequence);
      if (tombstones.size() > tombstoneCapacity) {
        Map.Entry<String, Sequence> eldest = tombstones.entrySet().iterator().next();
        tombstones.remove(eldest.getKey());
        tombstoneEvictions++;
        if (!evictionWarningLogged) {
          evictionWarningLogged = true;
          log.warn(
              "[pool-sequence] DISCARD tombstone capacity exceeded, capacity={}, evicted={},"
                  + " totalEvicted={}; older DISCARD ids are no longer protected in memory",
              tombstoneCapacity,
              1,
              tombstoneEvictions);
        }
      }
    } finally {
      lock.unlock();
    }
  }

  public int activeSize() {
    lock.lock();
    try {
      return active.size();
    } finally {
      lock.unlock();
    }
  }

  public int tombstoneSize() {
    lock.lock();
    try {
      return tombstones.size();
    } finally {
      lock.unlock();
    }
  }

  private static BadRequestException stale(
      String field, String resourceId, long received, long seen) {
    return invalid(
        "stale pool "
            + field
            + " for resource "
            + resourceId
            + ": received "
            + received
            + ", already seen "
            + seen);
  }

  private static BadRequestException invalid(String detail) {
    return new BadRequestException(KailashErrorCode.INVALID_ARGUMENT, detail);
  }

  private record Sequence(long generation, long attempt) {}
}
