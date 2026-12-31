/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.slot.service;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;

final class CredentialGroupPasswordPolicy {

  private static final int FAILURE_LIMIT = 5;
  private static final Duration FAILURE_WINDOW = Duration.ofMinutes(5);
  private static final int FAILURE_SWEEP_THRESHOLD = 10_000;

  enum Result {
    OK,
    LOCKED,
    MISMATCH
  }

  private final Clock clock;
  private final ConcurrentMap<Long, Deque<Instant>> joinFailures = new ConcurrentHashMap<>();

  CredentialGroupPasswordPolicy(Clock clock) {
    this.clock = clock;
  }

  Result check(long groupId, String expected, String actual) {
    Result[] result = new Result[1];
    joinFailures.compute(
        groupId,
        (key, failures) -> {
          Instant now = clock.instant();
          Instant cutoff = now.minus(FAILURE_WINDOW);
          Deque<Instant> timestamps = failures == null ? new ArrayDeque<>() : failures;
          pruneExpired(timestamps, cutoff);
          if (timestamps.size() >= FAILURE_LIMIT) {
            result[0] = Result.LOCKED;
            return timestamps;
          }
          if (matches(expected, actual)) {
            result[0] = Result.OK;
            return null;
          }
          timestamps.addLast(now);
          result[0] = Result.MISMATCH;
          return timestamps;
        });
    sweepIfBloated(clock.instant().minus(FAILURE_WINDOW));
    return result[0];
  }

  boolean matches(String expected, String actual) {
    return constantTimeEquals(expected, actual);
  }

  private static boolean constantTimeEquals(String expected, String actual) {
    return MessageDigest.isEqual(
        (expected == null ? "" : expected).getBytes(StandardCharsets.UTF_8),
        (actual == null ? "" : actual).getBytes(StandardCharsets.UTF_8));
  }

  private void sweepIfBloated(Instant cutoff) {
    if (joinFailures.size() <= FAILURE_SWEEP_THRESHOLD) {
      return;
    }
    joinFailures.forEach(
        (key, failures) ->
            joinFailures.compute(
                key,
                (k, current) -> {
                  if (current == null) {
                    return null;
                  }
                  pruneExpired(current, cutoff);
                  return current.isEmpty() ? null : current;
                }));
  }

  private static void pruneExpired(Deque<Instant> timestamps, Instant cutoff) {
    while (!timestamps.isEmpty() && !timestamps.peekFirst().isAfter(cutoff)) {
      timestamps.pollFirst();
    }
  }
}
