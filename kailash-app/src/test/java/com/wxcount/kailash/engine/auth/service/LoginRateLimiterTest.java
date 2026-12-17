/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.auth.service;

import com.wxcount.common.exception.UnauthorizedException;
import com.wxcount.kailash.engine.auth.AuthProperties;
import com.wxcount.kailash.engine.observability.KailashMetrics;
import java.lang.reflect.Field;
import java.time.Instant;
import java.util.Deque;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedDeque;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

class LoginRateLimiterTest {

  private final LoginRateLimiter limiter =
      new LoginRateLimiter(org.mockito.Mockito.mock(KailashMetrics.class));

  @Test
  void underLimitAllowed() {
    assertDoesNotThrow(() -> limiter.check("192.168.1.1", "alice"));
  }

  @Test
  void fiveFailuresThenLocked() {
    for (int i = 0; i < 5; i++) {
      limiter.check("192.168.1.1", "alice");
      limiter.recordFailure("192.168.1.1", "alice");
    }
    assertThrows(
        UnauthorizedException.class,
        () -> limiter.check("192.168.1.1", "alice"),
        "6th attempt should be locked");
  }

  @Test
  void differentUserIndependent() {
    for (int i = 0; i < 5; i++) {
      limiter.check("192.168.1.1", "alice");
      limiter.recordFailure("192.168.1.1", "alice");
    }
    assertDoesNotThrow(
        () -> limiter.check("192.168.1.1", "bob"), "bob should not be locked by alice's failures");
  }

  @Test
  void differentIpIndependent() {
    for (int i = 0; i < 5; i++) {
      limiter.check("192.168.1.1", "alice");
      limiter.recordFailure("192.168.1.1", "alice");
    }
    assertDoesNotThrow(
        () -> limiter.check("192.168.1.2", "alice"),
        "alice from different IP should not be locked");
  }

  @Test
  void successClearsCount() {
    for (int i = 0; i < 4; i++) {
      limiter.check("192.168.1.1", "alice");
      limiter.recordFailure("192.168.1.1", "alice");
    }
    limiter.clear("192.168.1.1", "alice");
    assertDoesNotThrow(
        () -> limiter.check("192.168.1.1", "alice"), "success should clear failure count");
  }

  @Test
  void periodicCleanupRemovesStaleEmptyQueues() throws Exception {
    Map<String, Deque<Instant>> failures = mapField(limiter, "failures");

    putEmptyQueue(failures, "10.9.9.1:stale");
    limiter.recordFailure("10.9.9.2", "live");
    for (int i = 0; i < 1000; i++) {
      limiter.check("10.9.9.3", "u" + i);
    }
    assertEquals(
        1,
        failures.size(),
        "cleanup should remove every empty queue, leaving only the non-empty live");
    assertTrue(
        failures.containsKey("10.9.9.2:live"),
        "the non-empty queue (live) must not be mistakenly removed: " + failures.keySet());
  }

  @Test
  void periodicCleanupRemovesExpiredFailureKeysBelowThreshold() throws Exception {
    Map<String, Deque<Instant>> failures = mapField(limiter, "failures");
    Instant expired = Instant.now().minus(LoginRateLimiter.LOCK_DURATION).minusSeconds(60);
    for (int i = 0; i < 1_000; i++) {
      putTimestamp(failures, "10.20.0.1:expired" + i, expired);
    }
    putTimestamp(failures, "10.20.0.1:live", Instant.now());

    warmUpChecks(limiter);
    limiter.check("10.20.0.2", "trigger");

    assertEquals(
        1, failures.size(), "expired account keys must be removed below the size threshold");
    assertTrue(failures.containsKey("10.20.0.1:live"), "live account key must survive cleanup");
  }

  @Test
  void periodicCleanupRemovesExpiredIpFailureKeysBelowThreshold() throws Exception {
    Map<String, Deque<Instant>> ipFailures = mapField(limiter, "ipFailures");
    Instant expired = Instant.now().minus(LoginRateLimiter.LOCK_DURATION).minusSeconds(60);
    for (int i = 0; i < 1_000; i++) {
      putTimestamp(ipFailures, "10.30.0." + i, expired);
    }
    putTimestamp(ipFailures, "10.30.1.1", Instant.now());

    warmUpChecks(limiter);
    limiter.check("10.30.2.1", "trigger");

    assertEquals(1, ipFailures.size(), "expired IP keys must be removed below the size threshold");
    assertTrue(ipFailures.containsKey("10.30.1.1"), "live IP key must survive cleanup");
  }

  @Test
  void lockedCheckStillTriggersPeriodicCleanup() throws Exception {
    Map<String, Deque<Instant>> failures = mapField(limiter, "failures");
    Map<String, Deque<Instant>> ipFailures = mapField(limiter, "ipFailures");
    Instant expired = Instant.now().minus(LoginRateLimiter.LOCK_DURATION).minusSeconds(60);
    for (int i = 0; i < 1_000; i++) {
      putTimestamp(failures, "10.40.0.1:expired" + i, expired);
      putTimestamp(ipFailures, "10.40.1." + i, expired);
    }
    putTimestamp(failures, "10.40.0.1:live", Instant.now());
    putTimestamp(ipFailures, "10.40.2.1", Instant.now());
    for (int i = 0; i < LoginRateLimiter.MAX_FAILURES; i++) {
      limiter.recordFailure("10.40.0.2", "locked");
    }

    warmUpChecks(limiter);
    assertThrows(UnauthorizedException.class, () -> limiter.check("10.40.0.2", "locked"));

    assertFalse(
        failures.containsKey("10.40.0.1:expired0"), "locked check must clean account table");
    assertFalse(ipFailures.containsKey("10.40.1.0"), "locked check must clean IP table");
    assertTrue(failures.containsKey("10.40.0.1:live"), "live account key must survive cleanup");
    assertTrue(ipFailures.containsKey("10.40.2.1"), "live IP key must survive cleanup");
    assertTrue(failures.containsKey("10.40.0.2:locked"), "locked account key must remain tracked");
  }

  @Test
  void concurrentCleanupDoesNotLoseNewFailure() throws Exception {
    assertCleanupFirstDoesNotLoseWrite(
        limiter, "failures", "10.50.0.1:alice", () -> limiter.recordFailure("10.50.0.1", "alice"));
  }

  @Test
  void concurrentCleanupDoesNotLoseNewIpFailure() throws Exception {
    assertCleanupFirstDoesNotLoseWrite(
        limiter, "ipFailures", "10.50.0.1", () -> limiter.recordIpFailure("10.50.0.1"));
  }

  @Test
  void concurrentCleanupWaitsForInFlightFailureWrite() throws Exception {
    assertWriteFirstDoesNotLoseWrite(
        limiter, "failures", "10.60.0.1:alice", () -> limiter.recordFailure("10.60.0.1", "alice"));
  }

  @Test
  void concurrentCleanupWaitsForInFlightIpFailureWrite() throws Exception {
    assertWriteFirstDoesNotLoseWrite(
        limiter, "ipFailures", "10.60.0.1", () -> limiter.recordIpFailure("10.60.0.1"));
  }

  @Test
  void ipFailureLimit_29Allowed_30ThrowsIpLockedException() {
    for (int i = 0; i < 29; i++) {
      limiter.recordIpFailure("198.51.100.1");
    }
    assertDoesNotThrow(
        () -> limiter.checkIp("198.51.100.1"), "29 failures should remain below default limit 30");

    limiter.recordIpFailure("198.51.100.1");
    IpLockedException ex =
        assertThrows(
            IpLockedException.class,
            () -> limiter.checkIp("198.51.100.1"),
            "30 failures should trip IP gate");
    assertTrue(ex.ipLocked());
    assertEquals("AUTH-1002", ex.getErrorCode().code());
  }

  @Test
  void ipFailureLimit_differentIpIndependent() {
    for (int i = 0; i < 30; i++) {
      limiter.recordIpFailure("198.51.100.10");
    }
    assertThrows(IpLockedException.class, () -> limiter.checkIp("198.51.100.10"));
    assertDoesNotThrow(
        () -> limiter.checkIp("198.51.100.11"), "other IP must not be affected by locked IP");
  }

  @Test
  void bloatedFailuresMap_sweepsExpiredKeysOnCheck() throws Exception {
    Map<String, Deque<Instant>> map = mapField(limiter, "failures");

    Instant expired = Instant.now().minus(LoginRateLimiter.LOCK_DURATION).minusSeconds(60);
    for (int i = 0; i < 10_001; i++) {
      putTimestamp(map, "10.0.0.1:u" + i, expired);
    }
    limiter.recordFailure("10.0.0.2", "active");

    limiter.check("10.0.0.3", "fresh");

    assertTrue(
        map.size() <= 2, "expired keys should be swept when map exceeds 10_000: " + map.size());
    assertTrue(map.containsKey("10.0.0.2:active"), "non-expired active key must survive sweep");
  }

  @Test
  void checkIp_prunesOwnFullyExpiredBucket() throws Exception {
    Map<String, Deque<Instant>> ipFailures = mapField(limiter, "ipFailures");
    Instant expired = Instant.now().minus(LoginRateLimiter.LOCK_DURATION).minusSeconds(60);
    putTimestamp(ipFailures, "10.70.0.1", expired);
    putTimestamp(ipFailures, "10.70.0.1", expired);

    assertDoesNotThrow(() -> limiter.checkIp("10.70.0.1"), "fully expired failures must not lock");

    assertFalse(
        ipFailures.containsKey("10.70.0.1"),
        "a bucket that is empty after removeIf must be removed by its own checkIp");
  }

  @Test
  void bloatedIpFailuresMap_sweepsExpiredKeysOnCheckIp() throws Exception {
    Map<String, Deque<Instant>> map = mapField(limiter, "ipFailures");

    Instant expired = Instant.now().minus(LoginRateLimiter.LOCK_DURATION).minusSeconds(60);
    for (int i = 0; i < 10_001; i++) {
      putTimestamp(map, "10.1." + (i / 256) + "." + (i % 256), expired);
    }
    limiter.recordIpFailure("10.2.0.1");

    limiter.checkIp("10.2.0.2");

    assertTrue(
        map.size() <= 2, "expired IP keys should be swept when map exceeds 10_000: " + map.size());
    assertTrue(map.containsKey("10.2.0.1"), "non-expired IP key must survive sweep");
  }

  @Test
  void ipFailureLimit_respectsConfiguredProperty() {
    AuthProperties customProps = new AuthProperties();
    customProps.setIpFailureLimit(3);
    LoginRateLimiter customLimiter =
        new LoginRateLimiter(Mockito.mock(KailashMetrics.class), customProps);

    customLimiter.recordIpFailure("203.0.113.5");
    customLimiter.recordIpFailure("203.0.113.5");
    assertDoesNotThrow(() -> customLimiter.checkIp("203.0.113.5"));

    customLimiter.recordIpFailure("203.0.113.5");
    assertThrows(IpLockedException.class, () -> customLimiter.checkIp("203.0.113.5"));
  }

  private static void assertCleanupFirstDoesNotLoseWrite(
      LoginRateLimiter limiter, String mapName, String key, Runnable recordFailure)
      throws Exception {
    Map<String, Deque<Instant>> map = mapField(limiter, mapName);
    Instant expired = Instant.now().minus(LoginRateLimiter.LOCK_DURATION).minusSeconds(60);
    Deque<Instant> stale = Mockito.spy(new ConcurrentLinkedDeque<Instant>());
    stale.addLast(expired);
    CountDownLatch cleanupEntered = new CountDownLatch(1);
    CountDownLatch releaseCleanup = new CountDownLatch(1);
    Mockito.doAnswer(
            invocation -> {
              cleanupEntered.countDown();
              assertTrue(releaseCleanup.await(5, TimeUnit.SECONDS), "cleanup was not released");
              return invocation.callRealMethod();
            })
        .when(stale)
        .removeIf(Mockito.any());
    map.put(key, stale);
    warmUpChecks(limiter);

    CountDownLatch writerStarted = new CountDownLatch(1);
    FutureTask<Void> cleanupTask =
        new FutureTask<>(() -> limiter.check("10.50.0.2", "trigger"), null);
    FutureTask<Void> writerTask =
        new FutureTask<>(
            () -> {
              writerStarted.countDown();
              recordFailure.run();
            },
            null);
    Thread cleanupThread = new Thread(cleanupTask, mapName + "-cleanup");
    Thread writerThread = new Thread(writerTask, mapName + "-writer");
    try {
      cleanupThread.start();
      assertTrue(
          cleanupEntered.await(5, TimeUnit.SECONDS), "periodic cleanup did not prune stale key");

      writerThread.start();
      assertTrue(writerStarted.await(5, TimeUnit.SECONDS), "writer did not start");
      awaitBlockedInConcurrentHashMap(writerThread);

      releaseCleanup.countDown();
      cleanupTask.get(5, TimeUnit.SECONDS);
      writerTask.get(5, TimeUnit.SECONDS);

      Deque<Instant> current = map.get(key);
      assertNotNull(current, "new failure must recreate the removed key");
      assertEquals(1, current.size(), "only the new failure should remain");
      assertFalse(current.contains(expired), "expired timestamp must not survive cleanup");
    } finally {
      releaseCleanup.countDown();
      cleanupThread.interrupt();
      writerThread.interrupt();
    }
  }

  private static void assertWriteFirstDoesNotLoseWrite(
      LoginRateLimiter limiter, String mapName, String key, Runnable recordFailure)
      throws Exception {
    Map<String, Deque<Instant>> map = mapField(limiter, mapName);
    Deque<Instant> live = Mockito.spy(new ConcurrentLinkedDeque<Instant>());
    CountDownLatch writeEntered = new CountDownLatch(1);
    CountDownLatch releaseWrite = new CountDownLatch(1);
    Mockito.doAnswer(
            invocation -> {
              writeEntered.countDown();
              assertTrue(releaseWrite.await(5, TimeUnit.SECONDS), "write was not released");
              return invocation.callRealMethod();
            })
        .when(live)
        .addLast(Mockito.any(Instant.class));
    map.put(key, live);
    warmUpChecks(limiter);

    FutureTask<Void> writerTask = new FutureTask<>(recordFailure, null);
    FutureTask<Void> cleanupTask =
        new FutureTask<>(() -> limiter.check("10.60.0.2", "trigger"), null);
    Thread writerThread = new Thread(writerTask, mapName + "-writer");
    Thread cleanupThread = new Thread(cleanupTask, mapName + "-cleanup");
    try {
      writerThread.start();
      assertTrue(writeEntered.await(5, TimeUnit.SECONDS), "failure write did not start");

      cleanupThread.start();
      awaitBlockedInConcurrentHashMap(cleanupThread);

      releaseWrite.countDown();
      writerTask.get(5, TimeUnit.SECONDS);
      cleanupTask.get(5, TimeUnit.SECONDS);

      Deque<Instant> current = map.get(key);
      assertNotNull(current, "cleanup must not remove a key with an in-flight failure write");
      assertEquals(1, current.size(), "the in-flight failure must remain tracked");
    } finally {
      releaseWrite.countDown();
      writerThread.interrupt();
      cleanupThread.interrupt();
    }
  }

  private static void awaitBlockedInConcurrentHashMap(Thread thread) throws InterruptedException {
    long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
    String lastStack = "thread never entered BLOCKED state";
    while (System.nanoTime() < deadline) {
      if (thread.getState() == Thread.State.BLOCKED) {
        lastStack = stackTrace(thread);
        if (lastStack.contains(ConcurrentHashMap.class.getName() + ".compute")
            || lastStack.contains(ConcurrentHashMap.class.getName() + ".computeIfPresent")) {
          return;
        }
      }
      Thread.sleep(10);
    }
    fail("thread did not block in ConcurrentHashMap.compute/computeIfPresent: " + lastStack);
  }

  private static String stackTrace(Thread thread) {
    StringBuilder result = new StringBuilder();
    for (StackTraceElement frame : thread.getStackTrace()) {
      result.append(frame).append('\n');
    }
    return result.toString();
  }

  private static void warmUpChecks(LoginRateLimiter limiter) {
    for (int i = 0; i < 999; i++) {
      limiter.check("10.0.0.1", "warmup" + i);
    }
  }

  @SuppressWarnings("unchecked")
  private static Map<String, Deque<Instant>> mapField(LoginRateLimiter limiter, String name)
      throws Exception {
    Field field = LoginRateLimiter.class.getDeclaredField(name);
    field.setAccessible(true);
    return (Map<String, Deque<Instant>>) field.get(limiter);
  }

  private static void putTimestamp(Map<String, Deque<Instant>> map, String key, Instant timestamp) {
    Deque<Instant> timestamps = new ConcurrentLinkedDeque<>();
    timestamps.addLast(timestamp);
    map.put(key, timestamps);
  }

  private static void putEmptyQueue(Map<String, Deque<Instant>> map, String key) {
    map.put(key, new ConcurrentLinkedDeque<>());
  }
}
