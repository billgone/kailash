/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.auth.external;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.sun.net.httpserver.HttpServer;
import com.wxcount.common.exception.InternalErrorException;
import com.wxcount.kailash.engine.auth.AuthProperties;
import com.wxcount.kailash.engine.auth.external.RemoteUserDirectory.DirectorySnapshot;
import com.wxcount.kailash.engine.auth.external.RemoteUserDirectory.DirectoryUser;
import com.wxcount.kailash.sdk.auth.UserRole;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

@DisplayName("RemoteUserDirectory: directory fetch/cache/failure shapes/role mapping")
class RemoteUserDirectoryTest {

  private static final String IAM_TOKEN = "ut-directory-token";

  private static final String TENANT_CODE = "t-ut";

  private static final String DIRECTORY_JSON =
      "[{\"id\":\"u-zhang\",\"username\":\"zhangsan\",\"displayName\":\"Zhang San\","
          + "\"primaryEmail\":\"z@x.com\",\"status\":\"active\",\"roles\":[\"IAM_TEAM_VIEW\"],"
          + "\"teams\":[{\"teamId\":\"t1\"}]},"
          + "{\"id\":\"u-root\",\"username\":\"root-ish\",\"displayName\":\"Root-ish\","
          + "\"status\":\"inactive\",\"roles\":[\"KAILASH_ROOT\",\"OTHER\"],\"teams\":[]},"
          + "{\"id\":\"u-agent\",\"username\":\"agent-role\",\"displayName\":\"Agent Role\","
          + "\"status\":\"active\",\"roles\":[\"KAILASH_AGENT\"],\"teams\":[]}]";

  private static final String DIRECTORY_JSON_WITH_NEW_USER =
      DIRECTORY_JSON.substring(0, DIRECTORY_JSON.length() - 1)
          + ",{\"id\":\"u-new\",\"username\":\"new-user\",\"displayName\":\"New User\","
          + "\"status\":\"active\",\"roles\":[\"KAILASH_ROOT\"],\"teams\":[]}]";

  private static final class MutableClock extends Clock {
    private Instant now = Instant.parse("2026-10-04T00:00:00Z");

    void advanceSeconds(long seconds) {
      now = now.plusSeconds(seconds);
    }

    @Override
    public Instant instant() {
      return now;
    }

    @Override
    public java.time.ZoneId getZone() {
      return ZoneOffset.UTC;
    }

    @Override
    public Clock withZone(java.time.ZoneId zone) {
      return this;
    }
  }

  private static HttpServer directoryServer;

  private static final AtomicInteger HITS = new AtomicInteger();

  private static final AtomicReference<String> SEEN_AUTH = new AtomicReference<>();

  private static final String OVERSIZED_BODY_TAIL = "-TAIL-MUST-NOT-BE-LOGGED";

  private static final String OVERSIZED_BODY = "x".repeat(200) + OVERSIZED_BODY_TAIL;

  private static final String MISSING_ID_JSON =
      "[{\"username\":\"no-id\",\"displayName\":\"No Id\",\"status\":\"active\",\"roles\":[]}]";

  private enum Behavior {
    OK,
    ERROR_500,
    ERROR_500_OVERSIZED_BODY,
    MALFORMED,
    MISSING_ID,
    NULL_DIRECTORY,
    NEW_USER,
    HOLD
  }

  private static volatile Behavior behavior = Behavior.OK;

  private static volatile CountDownLatch handlerEntered;

  private static volatile CountDownLatch releaseHandler;

  @BeforeAll
  static void startDirectoryServer() throws IOException {
    directoryServer = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
    directoryServer.createContext(
        "/api/iam/tenants/" + TENANT_CODE + "/users",
        exchange -> {
          HITS.incrementAndGet();
          SEEN_AUTH.set(exchange.getRequestHeaders().getFirst("Authorization"));

          Behavior serving = behavior;
          if (serving == Behavior.HOLD) {
            handlerEntered.countDown();
            try {

              releaseHandler.await();
            } catch (InterruptedException e) {

              Thread.currentThread().interrupt();
              return;
            }
          } else if (serving == Behavior.ERROR_500) {
            exchange.sendResponseHeaders(500, -1);
            return;
          } else if (serving == Behavior.ERROR_500_OVERSIZED_BODY) {
            byte[] oversized = OVERSIZED_BODY.getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(500, oversized.length);
            try (var out = exchange.getResponseBody()) {
              out.write(oversized);
            }
            return;
          }
          String body =
              switch (serving) {
                case MALFORMED -> "not-json{";
                case MISSING_ID -> MISSING_ID_JSON;
                case NULL_DIRECTORY -> "null";
                case NEW_USER -> DIRECTORY_JSON_WITH_NEW_USER;
                default -> DIRECTORY_JSON;
              };
          byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
          exchange.getResponseHeaders().set("Content-Type", "application/json");
          exchange.sendResponseHeaders(200, bytes.length);
          try (var out = exchange.getResponseBody()) {
            out.write(bytes);
          }
        });
    directoryServer.start();
  }

  @AfterAll
  static void stopDirectoryServer() {
    if (directoryServer != null) {
      directoryServer.stop(0);
    }
  }

  private static String directoryBaseUrl() {
    return "http://127.0.0.1:" + directoryServer.getAddress().getPort();
  }

  private static AuthProperties propsFor(String baseUrl) {
    AuthProperties props = new AuthProperties();
    props.getExternal().setIamBaseUrl(baseUrl);
    props.getExternal().setIamToken(IAM_TOKEN);
    props.getExternal().setIamTenantCode(TENANT_CODE);
    return props;
  }

  private static RemoteUserDirectory directory(AuthProperties props, Clock clock) {
    return new RemoteUserDirectory(props, clock);
  }

  @Test
  @DisplayName(
      "fetch+parse: id/username/displayName/status/roles consumed + primaryEmail/teams ignored"
          + " + Bearer service credential")
  void fetch_parsesUsers_sendsBearerAndTenantPath() {
    RemoteUserDirectory directory = directory(propsFor(directoryBaseUrl()), new MutableClock());
    DirectorySnapshot snapshot = directory.current().orElseThrow();
    Map<String, DirectoryUser> byIds = snapshot.byIds(List.of("u-zhang", "u-missing"));
    assertEquals(
        1,
        byIds.size(),
        "a missing id does not error -- only hits are returned (directory query, not an assertion)");
    DirectoryUser zhangsan = byIds.get("u-zhang");
    assertEquals("zhangsan", zhangsan.username());
    assertEquals("Zhang San", zhangsan.displayName());
    assertEquals("active", zhangsan.status());
    assertEquals(List.of("IAM_TEAM_VIEW"), zhangsan.roles());
    assertTrue(
        snapshot.byUsername("root-ish").isPresent(),
        "byUsername hit (directory-surface entry for the username-to-id reverse lookup)");
    assertEquals(
        3,
        snapshot.list().size(),
        "full listing (active+inactive both enter the snapshot; filtering belongs to the consumer)");
    assertEquals(
        "Bearer " + IAM_TOKEN,
        SEEN_AUTH.get(),
        "directory request carries Authorization: Bearer iam-token (service credential)");
  }

  @Test
  @DisplayName("cache: multiple current() calls within 5min fetch the source only once")
  void cache_withinTtl_singleFetch() {
    MutableClock clock = new MutableClock();
    RemoteUserDirectory directory = directory(propsFor(directoryBaseUrl()), clock);
    int hitsBefore = HITS.get();
    assertTrue(directory.current().isPresent());
    clock.advanceSeconds(60);
    assertTrue(directory.current().isPresent());
    clock.advanceSeconds(60);
    assertTrue(directory.current().isPresent());
    assertEquals(
        hitsBefore + 1,
        HITS.get(),
        "three current() calls within the window should cause only one HTTP call");
  }

  @Test
  @DisplayName("cache expiry: after advancing 6min the snapshot is refetched (fresh snapshot)")
  void cache_expired_refetches() {
    MutableClock clock = new MutableClock();
    RemoteUserDirectory directory = directory(propsFor(directoryBaseUrl()), clock);
    int hitsBefore = HITS.get();
    assertTrue(directory.current().isPresent());
    clock.advanceSeconds(6 * 60);
    assertTrue(directory.current().isPresent());
    assertEquals(
        hitsBefore + 2, HITS.get(), "after the 5min TTL the source should be fetched again");
  }

  @Test
  @DisplayName("force refresh: currentFresh(stale) refetches even within the 5min TTL")
  void currentFresh_withinTtl_refetches() {
    MutableClock clock = new MutableClock();
    RemoteUserDirectory directory = directory(propsFor(directoryBaseUrl()), clock);
    DirectorySnapshot stale = directory.current().orElseThrow();
    int hitsBefore = HITS.get();

    assertTrue(directory.currentFresh(stale).isPresent());

    assertEquals(
        hitsBefore + 1,
        HITS.get(),
        "currentFresh must bypass the fresh cache and issue exactly one HTTP request");
  }

  @Test
  @DisplayName(
      "force refresh: the same stale snapshot reuses the cache refreshed by an earlier caller")
  void currentFresh_sameStaleSnapshot_reusesRefreshedCache() {
    RemoteUserDirectory directory = directory(propsFor(directoryBaseUrl()), new MutableClock());
    DirectorySnapshot stale = directory.current().orElseThrow();
    behavior = Behavior.NEW_USER;
    try {
      DirectorySnapshot refreshed = directory.currentFresh(stale).orElseThrow();
      int hitsAfterRefresh = HITS.get();
      DirectorySnapshot second = directory.currentFresh(stale).orElseThrow();

      assertSame(
          refreshed, second, "a later caller holding the same stale snapshot reuses the new cache");
      assertEquals(
          hitsAfterRefresh, HITS.get(), "no duplicate HTTP request for the same stale snapshot");
    } finally {
      behavior = Behavior.OK;
    }
  }

  @Test
  @DisplayName(
      "failures are not cached: every call retries after a non-200 (the next call may get a recovered snapshot)")
  void failure_notCached_retriesNextCall() {
    MutableClock clock = new MutableClock();
    RemoteUserDirectory directory = directory(propsFor(directoryBaseUrl()), clock);
    behavior = Behavior.ERROR_500;
    try {
      assertTrue(
          directory.current().isEmpty(), "500 -> Optional.empty (warn logged, not propagated)");
      int hitsAfterFailure = HITS.get();
      assertTrue(
          directory.current().isEmpty(),
          "failure not cached -- the next call retries (still 500, fails again)");
      assertEquals(
          hitsAfterFailure + 1,
          HITS.get(),
          "failure results do not land in the snapshot: the second call should issue HTTP again");
    } finally {
      behavior = Behavior.OK;
    }
    assertTrue(directory.current().isPresent(), "after recovery the next call gets a snapshot");
  }

  @Test
  @DisplayName(
      "malformed JSON (200 with a bad body) -> Optional.empty (parse failure treated as a refresh failure, no 500 escapes)")
  void malformedJson_returnsEmpty() {
    MutableClock clock = new MutableClock();
    RemoteUserDirectory directory = directory(propsFor(directoryBaseUrl()), clock);
    behavior = Behavior.MALFORMED;
    try {
      assertTrue(directory.current().isEmpty(), "200 + non-JSON body -> empty");
    } finally {
      behavior = Behavior.OK;
    }
  }

  @Test
  @DisplayName(
      "directory entry without id -> Optional.empty (invalid directory response, not a later mapping NPE)")
  void missingDirectoryUserId_returnsEmpty() {
    RemoteUserDirectory directory = directory(propsFor(directoryBaseUrl()), new MutableClock());
    behavior = Behavior.MISSING_ID;
    try {
      assertTrue(
          directory.current().isEmpty(),
          "a directory entry without an id cannot be mapped safely -- reject the whole snapshot");
    } finally {
      behavior = Behavior.OK;
    }
  }

  @Test
  @DisplayName("JSON null directory -> Optional.empty (invalid response shape, no NPE escapes)")
  void nullDirectory_returnsEmpty() {
    RemoteUserDirectory directory = directory(propsFor(directoryBaseUrl()), new MutableClock());
    behavior = Behavior.NULL_DIRECTORY;
    try {
      assertTrue(directory.current().isEmpty(), "200 + JSON null is not a user directory");
    } finally {
      behavior = Behavior.OK;
    }
  }

  @Test
  @DisplayName(
      "invalid iam-base-url URL -> construction-time fail-fast (InternalErrorException with the"
          + " key name -- not deferred to the first request)")
  void malformedBaseUrl_failsFastAtConstruction() {
    assertThrows(
        InternalErrorException.class,
        () -> directory(propsFor("not a url ://"), new MutableClock()),
        "a broken URL must be rejected at construction (aligned with the JwksVerifier jwks-url validation precedent)");
  }

  @Test
  @DisplayName(
      "iam-base-url without a scheme (localhost:28080, which URI.create accepts) ->"
          + " construction-time fail-fast; the http:// prefix control passes")
  void schemeLessBaseUrl_failsFastAtConstruction() {
    InternalErrorException ex =
        assertThrows(
            InternalErrorException.class,
            () -> directory(propsFor("localhost:28080"), new MutableClock()),
            "the missing-http:// typo shape (scheme=localhost is not a known protocol) must be"
                + " intercepted at construction -- not deferred to runtime"
                + " HttpRequest.newBuilder throwing IAE and breaking the degradation contract");
    assertTrue(
        ex.getMessage().contains("iam-base-url"), "fail-fast message includes config key guidance");
    assertDoesNotThrow(
        () -> directory(propsFor("http://localhost:28080"), new MutableClock()),
        "control: with the http:// prefix construction passes (no HTTP at construction time -- fetch is lazy)");
  }

  @Test
  @DisplayName(
      "unreachable (connection refused) -> Optional.empty (degradation semantics: handling belongs to the consumer)")
  void unreachable_returnsEmpty() {
    RemoteUserDirectory directory =
        directory(propsFor("http://127.0.0.1:1"), new MutableClock());
    assertTrue(directory.current().isEmpty(), "connection refused -> empty (no exception escapes)");
  }

  @Test
  @DisplayName(
      "single flight: two callers hit an expired cache -- the one queued on the lock reuses the"
          + " snapshot the winner fetched, one HTTP request in total")
  void concurrentExpiredCallers_singleFetch() throws Exception {
    MutableClock clock = new MutableClock();
    RemoteUserDirectory directory = directory(propsFor(directoryBaseUrl()), clock);
    assertTrue(directory.current().isPresent(), "warm the cache");
    clock.advanceSeconds(6 * 60);

    handlerEntered = new CountDownLatch(1);
    releaseHandler = new CountDownLatch(1);
    behavior = Behavior.HOLD;
    FutureTask<Optional<DirectorySnapshot>> winner = new FutureTask<>(directory::current);
    FutureTask<Optional<DirectorySnapshot>> queued = new FutureTask<>(directory::current);
    Thread winnerThread = new Thread(winner, "directory-winner");
    Thread queuedThread = new Thread(queued, "directory-queued");
    try {
      winnerThread.start();
      assertTrue(handlerEntered.await(5, TimeUnit.SECONDS), "winner did not reach the HTTP call");
      int hitsWhileHeld = HITS.get();

      queuedThread.start();
      awaitBlockedInCurrent(queuedThread);
      assertEquals(
          hitsWhileHeld,
          HITS.get(),
          "a caller queued on the lock must not issue its own HTTP request");

      releaseHandler.countDown();
      Optional<DirectorySnapshot> winnerSnapshot = winner.get(5, TimeUnit.SECONDS);
      Optional<DirectorySnapshot> queuedSnapshot = queued.get(5, TimeUnit.SECONDS);

      assertTrue(winnerSnapshot.isPresent(), "the winner gets the freshly fetched snapshot");
      assertTrue(queuedSnapshot.isPresent());
      assertSame(
          winnerSnapshot.orElseThrow(),
          queuedSnapshot.orElseThrow(),
          "the queued caller returns the snapshot the winner fetched (double-check inside the lock)");
      assertEquals(hitsWhileHeld, HITS.get(), "two expired callers, one HTTP request");
    } finally {
      releaseHandler.countDown();
      behavior = Behavior.OK;
      try {
        joinThread(winnerThread);
      } finally {
        joinThread(queuedThread);
      }
    }
  }

  @Test
  @DisplayName(
      "interrupted fetch -> Optional.empty (no exception escapes), interrupt flag restored, nothing cached")
  void interruptedFetch_returnsEmptyAndRestoresInterruptFlag() throws Exception {
    RemoteUserDirectory directory = directory(propsFor(directoryBaseUrl()), new MutableClock());
    handlerEntered = new CountDownLatch(1);
    releaseHandler = new CountDownLatch(1);
    behavior = Behavior.HOLD;
    AtomicReference<Optional<DirectorySnapshot>> outcome = new AtomicReference<>();
    AtomicBoolean interruptFlagAfterCall = new AtomicBoolean();
    FutureTask<Void> caller =
        new FutureTask<>(
            () -> {
              outcome.set(directory.current());
              interruptFlagAfterCall.set(Thread.currentThread().isInterrupted());
              return null;
            });
    Thread callerThread = new Thread(caller, "directory-interrupted-caller");
    try {
      callerThread.start();
      assertTrue(handlerEntered.await(5, TimeUnit.SECONDS), "caller did not reach the HTTP call");
      callerThread.interrupt();
      caller.get(5, TimeUnit.SECONDS);
    } finally {
      releaseHandler.countDown();
      behavior = Behavior.OK;
      joinThread(callerThread);
    }

    assertTrue(
        outcome.get().isEmpty(), "a fetch interrupted midway is a failed fetch: Optional.empty");
    assertTrue(
        interruptFlagAfterCall.get(),
        "the interrupt flag is restored for the caller (the catch block re-sets it)");
    int hitsBeforeRetry = HITS.get();
    DirectorySnapshot recovered = directory.current().orElseThrow();
    assertEquals(
        hitsBeforeRetry + 1,
        HITS.get(),
        "the interrupted fetch cached nothing -- the next call must issue a new HTTP request");
    assertEquals(
        3, recovered.list().size(), "the recovered snapshot is the real directory, not empty");
  }

  @Test
  @DisplayName(
      "non-200 with an oversized body -> Optional.empty and the warn log carries only a truncated"
          + " snippet of it")
  void oversizedFailureBody_logsTruncatedSnippet() {
    Logger logger = (Logger) LoggerFactory.getLogger(RemoteUserDirectory.class);
    ListAppender<ILoggingEvent> appender = new ListAppender<>();
    appender.start();
    logger.addAppender(appender);
    try {
      RemoteUserDirectory directory = directory(propsFor(directoryBaseUrl()), new MutableClock());
      behavior = Behavior.ERROR_500_OVERSIZED_BODY;
      try {
        assertTrue(directory.current().isEmpty(), "500 + oversized body -> empty");
      } finally {
        behavior = Behavior.OK;
      }

      String warnMessage =
          appender.list.stream()
              .filter(event -> event.getLevel() == Level.WARN)
              .map(ILoggingEvent::getFormattedMessage)
              .filter(message -> message.contains("directory fetch returned non-200"))
              .findFirst()
              .orElseThrow(() -> new AssertionError("expected the non-200 warn log"));
      assertTrue(warnMessage.contains("status=500"), "the warn log names the status");
      assertTrue(
          warnMessage.contains("x".repeat(200) + "...(truncated)"),
          "the body is cut at the snippet limit and marked as truncated");
      assertFalse(
          warnMessage.contains(OVERSIZED_BODY_TAIL),
          "the part of the body beyond the limit is not logged");
    } finally {
      logger.detachAppender(appender);
      appender.stop();
    }
  }

  private static void joinThread(Thread thread) throws InterruptedException {
    thread.join(TimeUnit.SECONDS.toMillis(5));
    if (thread.isAlive()) {
      thread.interrupt();
      thread.join(TimeUnit.SECONDS.toMillis(5));
    }
    assertFalse(thread.isAlive(), "test thread did not exit: " + thread.getName());
  }

  private static void awaitBlockedInCurrent(Thread thread) throws InterruptedException {
    long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
    String lastStack = "thread never entered BLOCKED state";
    while (System.nanoTime() < deadline) {
      if (thread.getState() == Thread.State.BLOCKED) {
        lastStack = stackTrace(thread);
        if (lastStack.contains(RemoteUserDirectory.class.getName() + ".current")) {
          return;
        }
      }
      Thread.sleep(10);
    }
    fail("thread did not block in RemoteUserDirectory.current: " + lastStack);
  }

  private static String stackTrace(Thread thread) {
    StringBuilder result = new StringBuilder();
    for (StackTraceElement frame : thread.getStackTrace()) {
      result.append(frame).append('\n');
    }
    return result.toString();
  }

  @Test
  @DisplayName(
      "directory AGENT mapping requires exact user id, not shared IAM_TEAM_VIEW permission")
  void kailashRoleOf_agentRequiresExactId() {
    AuthProperties props = propsFor(directoryBaseUrl());
    RemoteUserDirectory unlisted = directory(props, new MutableClock());
    DirectoryUser user = unlisted.current().orElseThrow().byUsername("zhangsan").orElseThrow();
    assertEquals(UserRole.USER, unlisted.kailashRoleOf(user));

    props.getExternal().setAgentUsers(List.of("u-zhang"));
    RemoteUserDirectory listed = directory(props, new MutableClock());
    assertEquals(
        UserRole.AGENT,
        listed.kailashRoleOf(listed.current().orElseThrow().byUsername("zhangsan").orElseThrow()));
  }

  @Test
  @DisplayName(
      "role mapping: root-roles hit -> ROOT; no hit/empty roles -> USER (same predicate as the token side)")
  void kailashRoleOf_mapsByRootRoles() {
    RemoteUserDirectory directory = directory(propsFor(directoryBaseUrl()), new MutableClock());
    DirectorySnapshot snapshot = directory.current().orElseThrow();
    assertEquals(
        UserRole.ROOT, directory.kailashRoleOf(snapshot.byUsername("root-ish").orElseThrow()));
    assertEquals(
        UserRole.USER, directory.kailashRoleOf(snapshot.byUsername("zhangsan").orElseThrow()));
    assertEquals(
        UserRole.AGENT, directory.kailashRoleOf(snapshot.byUsername("agent-role").orElseThrow()));
  }
}
