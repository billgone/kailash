/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.auth.service;

import com.wxcount.common.exception.UnauthorizedException;
import com.wxcount.kailash.engine.auth.AuthProperties;
import com.wxcount.kailash.engine.observability.KailashMetrics;
import com.wxcount.kailash.sdk.error.AuthErrorCode;
import java.time.Duration;
import java.time.Instant;
import java.util.Deque;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedDeque;
import java.util.concurrent.atomic.AtomicLong;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

@Component
public class LoginRateLimiter {

  static final int MAX_FAILURES = 5;

  static final Duration LOCK_DURATION = Duration.ofMinutes(5);

  private static final int CLEANUP_INTERVAL = 1000;

  static final int MAX_TRACKED_KEYS = 10_000;

  private final Map<String, Deque<Instant>> failures = new ConcurrentHashMap<>();

  private final Map<String, Deque<Instant>> ipFailures = new ConcurrentHashMap<>();

  private final AtomicLong checkCount = new AtomicLong();

  private final KailashMetrics metrics;
  private final AuthProperties properties;

  LoginRateLimiter(KailashMetrics metrics) {
    this(metrics, new AuthProperties());
  }

  @Autowired
  public LoginRateLimiter(KailashMetrics metrics, AuthProperties properties) {
    this.metrics = metrics;
    this.properties = properties;
  }

  public void checkIp(String ip) {
    Instant cutoff = Instant.now().minus(LOCK_DURATION);
    try {
      Deque<Instant> timestamps =
          ipFailures.compute(
              ip,
              (key, current) -> {
                if (current == null) {
                  return null;
                }
                current.removeIf(t -> t.isBefore(cutoff));
                return current.isEmpty() ? null : current;
              });
      if (timestamps != null && timestamps.size() >= properties.getIpFailureLimit()) {
        throw new IpLockedException();
      }
    } finally {
      sweepIfBloated(cutoff);
    }
  }

  public void recordIpFailure(String ip) {
    ipFailures.compute(
        ip,
        (key, current) -> {
          Deque<Instant> timestamps = current == null ? new ConcurrentLinkedDeque<>() : current;
          timestamps.addLast(Instant.now());
          return timestamps;
        });
  }

  public void check(String ip, String username) {
    String key = ip + ":" + username;
    Instant cutoff = Instant.now().minus(LOCK_DURATION);
    try {
      if (checkCount.incrementAndGet() % CLEANUP_INTERVAL == 0) {
        sweep(failures, cutoff);
        sweep(ipFailures, cutoff);
      }

      Deque<Instant> timestamps =
          failures.compute(
              key,
              (ignored, current) -> {
                Deque<Instant> queue = current == null ? new ConcurrentLinkedDeque<>() : current;
                queue.removeIf(t -> t.isBefore(cutoff));
                return queue.isEmpty() ? null : queue;
              });

      if (timestamps != null && timestamps.size() >= MAX_FAILURES) {
        throw new UnauthorizedException(AuthErrorCode.BAD_CREDENTIALS);
      }
    } finally {
      sweepIfBloated(cutoff);
    }
  }

  public void recordFailure(String ip, String username) {
    String key = ip + ":" + username;
    failures.compute(
        key,
        (ignored, current) -> {
          Deque<Instant> timestamps = current == null ? new ConcurrentLinkedDeque<>() : current;
          timestamps.addLast(Instant.now());
          return timestamps;
        });
    metrics.incrementAuthFailure();
  }

  public void clear(String ip, String username) {
    failures.remove(ip + ":" + username);
  }

  private void sweepIfBloated(Instant cutoff) {
    sweepMapIfBloated(failures, cutoff);
    sweepMapIfBloated(ipFailures, cutoff);
  }

  private static void sweepMapIfBloated(Map<String, Deque<Instant>> map, Instant cutoff) {
    if (map.size() > MAX_TRACKED_KEYS) {
      sweep(map, cutoff);
    }
  }

  private static void sweep(Map<String, Deque<Instant>> map, Instant cutoff) {
    for (String key : map.keySet()) {
      map.computeIfPresent(
          key,
          (ignored, timestamps) -> {
            timestamps.removeIf(t -> t.isBefore(cutoff));
            return timestamps.isEmpty() ? null : timestamps;
          });
    }
  }
}
