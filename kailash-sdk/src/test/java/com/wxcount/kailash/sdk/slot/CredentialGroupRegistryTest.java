/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.sdk.slot;

import com.wxcount.common.exception.BadRequestException;
import com.wxcount.common.exception.SystemException;
import com.wxcount.kailash.sdk.dto.SlotCredentials;
import com.wxcount.kailash.sdk.slot.CredentialGroupRegistry.GroupMembership;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedDeque;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BiFunction;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class CredentialGroupRegistryTest {

  private static final String TENANT_A = "tenant-a";
  private static final String TENANT_B = "tenant-b";

  private final CredentialGroupRegistry registry =
      new CredentialGroupRegistry("test-cat", "inst-1", new InMemoryCredentialGroupStore());

  @BeforeEach
  void clearFailures() {
    CredentialGroupRegistry.clearJoinFailuresForTest();
  }

  @Test
  @DisplayName("requested=null: call newGroupCredentials to derive a new group")
  void join_nullRequests_newGroup() {
    AtomicInteger calls = new AtomicInteger();
    GroupMembership m =
        registry.joinGroup(
            null,
            () -> {
              calls.incrementAndGet();
              return new SlotCredentials("ku_abcd1234", "sk1", null);
            },
            TENANT_A);
    assertThat(m.newGroup()).isTrue();
    assertThat(m.username()).isEqualTo("ku_abcd1234");
    assertThat(calls.get()).isEqualTo(1);
  }

  @Test
  @DisplayName(
      "reuse group for same username: matching password -> reuse; mismatch -> BadRequestException")
  void join_sameUsername_passwordCheck() {
    registry.joinGroup(
        new SlotCredentials("ku_1", "pw1-strong", null),
        () -> new SlotCredentials("ku_1", "pw1-strong", null),
        TENANT_A);

    GroupMembership m =
        registry.joinGroup(
            new SlotCredentials("ku_1", "pw1-strong", null),
            () -> {
              throw new IllegalStateException("generator should not be called");
            },
            TENANT_A);
    assertThat(m.newGroup()).isFalse();

    assertThatThrownBy(
            () ->
                registry.joinGroup(
                    new SlotCredentials("ku_1", "other-wrong", null), () -> null, TENANT_A))
        .isInstanceOf(BadRequestException.class);
  }

  @Test
  @DisplayName(
      "requested carries username but group does not exist: create group with requested credentials")
  void join_requestedNewGroup() {
    GroupMembership m =
        registry.joinGroup(
            new SlotCredentials("e2e-group", "pw-strong-1", null),
            () -> new SlotCredentials("gen", "gen", null),
            TENANT_A);
    assertThat(m.newGroup()).isTrue();
    assertThat(m.username()).isEqualTo("e2e-group");
    assertThat(m.password()).isEqualTo("pw-strong-1");
  }

  @Test
  @DisplayName(
      "leaveGroup: returns true and removes group when count reaches zero; returns false otherwise")
  void leave_counting() {
    registry.joinGroup(null, () -> new SlotCredentials("ku_1", "pw-strong-1", null), TENANT_A);
    registry.confirmJoin("ku_1", TENANT_A);
    registry.joinGroup(new SlotCredentials("ku_1", "pw-strong-1", null), () -> null, TENANT_A);
    registry.confirmJoin("ku_1", TENANT_A);
    assertThat(registry.leaveGroup("ku_1", TENANT_A)).isFalse();
    assertThat(registry.leaveGroup("ku_1", TENANT_A)).isTrue();

    GroupMembership m =
        registry.joinGroup(new SlotCredentials("ku_1", "pw-strong-1", null), () -> null, TENANT_A);
    assertThat(m.newGroup()).isTrue();
  }

  @Test
  @DisplayName("leaveGroup unknown group: SystemException (dirty state not silenced)")
  void leave_unknownGroup_fails() {
    assertThatThrownBy(() -> registry.leaveGroup("nobody", TENANT_A))
        .isInstanceOf(SystemException.class);
  }

  @Test
  @DisplayName(
      "requested with null username (valid token form): joinGroup guard rejects with"
          + " must-carry-username+password")
  void join_incompleteRequest_fails() {

    assertThatThrownBy(
            () ->
                registry.joinGroup(
                    new SlotCredentials(null, "pw-strong-1", "tok-123"), () -> null, TENANT_A))
        .isInstanceOf(BadRequestException.class)
        .hasMessageStartingWith("requestedCredentials must carry username+password");
  }

  @Test
  @DisplayName(
      "requested with null password (valid token form): same joinGroup guard, other half branch")
  void join_incompleteRequest_passwordNull_fails() {
    assertThatThrownBy(
            () ->
                registry.joinGroup(
                    new SlotCredentials("ku_1", null, "tok-123"), () -> null, TENANT_A))
        .isInstanceOf(BadRequestException.class)
        .hasMessageStartingWith("requestedCredentials must carry username+password");
  }

  @Test
  @DisplayName(
      "abandonGroup: after rollback of a failed new group, re-joining the same name does not report already-exists")
  void abandon_afterNewGroup_allowsRejoin() {
    registry.joinGroup(null, () -> new SlotCredentials("ku_x", "pw-strong-1", null), TENANT_A);
    registry.abandonGroup("ku_x", TENANT_A);
    GroupMembership m =
        registry.joinGroup(new SlotCredentials("ku_x", "pw-strong-1", null), () -> null, TENANT_A);
    assertThat(m.newGroup()).isTrue();
  }

  @Test
  @DisplayName("debugGroups: snapshot of group usernames (create grows it, abandon shrinks it)")
  void debugGroups_snapshot() {
    assertThat(registry.debugGroups()).isEmpty();
    registry.joinGroup(null, () -> new SlotCredentials("ku_a", "pw-strong-1", null), TENANT_A);
    registry.joinGroup(null, () -> new SlotCredentials("ku_b", "pw-strong-1", null), TENANT_A);

    registry.joinGroup(new SlotCredentials("ku_a", "pw-strong-1", null), () -> null, TENANT_A);
    assertThat(registry.debugGroups()).containsExactlyInAnyOrder("ku_a", "ku_b");
    registry.abandonGroup("ku_a", TENANT_A);
    assertThat(registry.debugGroups()).containsExactly("ku_b");
  }

  @Test
  @DisplayName(
      "same store shared by two categories: key spaces isolated (same username is a different group)")
  void category_isolation() {
    InMemoryCredentialGroupStore sharedStore = new InMemoryCredentialGroupStore();
    CredentialGroupRegistry catA = new CredentialGroupRegistry("cat-a", "inst-1", sharedStore);
    CredentialGroupRegistry catB = new CredentialGroupRegistry("cat-b", "inst-1", sharedStore);
    catA.joinGroup(new SlotCredentials("ku_shared", "pw-strong-a", null), () -> null, TENANT_A);

    GroupMembership m =
        catB.joinGroup(new SlotCredentials("ku_shared", "pw-strong-b", null), () -> null, TENANT_A);
    assertThat(m.newGroup()).isTrue();
    assertThat(m.password()).isEqualTo("pw-strong-b");
    assertThat(catA.debugGroups()).containsExactly("ku_shared");
    assertThat(catB.debugGroups()).containsExactly("ku_shared");
  }

  @Test
  @DisplayName(
      "instance dimension: same username on two instances are distinct groups; findInstanceNames"
          + " reports both within same tenant")
  void instance_isolation_and_findInstanceNames() {
    InMemoryCredentialGroupStore sharedStore = new InMemoryCredentialGroupStore();
    CredentialGroupRegistry instA = new CredentialGroupRegistry("cat-i", "inst-a", sharedStore);
    CredentialGroupRegistry instB = new CredentialGroupRegistry("cat-i", "inst-b", sharedStore);
    instA.joinGroup(new SlotCredentials("ku_x", "pw-strong-a", null), () -> null, TENANT_A);

    GroupMembership m =
        instB.joinGroup(new SlotCredentials("ku_x", "pw-strong-b", null), () -> null, TENANT_A);
    assertThat(m.newGroup()).isTrue();
    assertThat(m.password()).isEqualTo("pw-strong-b");
    assertThat(instA.debugGroups()).containsExactly("ku_x");
    assertThat(instB.debugGroups()).containsExactly("ku_x");

    assertThat(sharedStore.findInstanceNames("cat-i", TENANT_A, "ku_x"))
        .containsExactlyInAnyOrder("inst-a", "inst-b");
    assertThat(sharedStore.findInstanceNames("cat-i", TENANT_B, "ku_x")).isEmpty();
    assertThat(sharedStore.findInstanceNames("cat-i", TENANT_A, "ku-none")).isEmpty();
    assertThat(sharedStore.findInstanceNames("cat-none", TENANT_A, "ku_x")).isEmpty();
  }

  @Test
  @DisplayName(
      "tenant isolation (H6): same username on same instance across tenants creates independent groups with zero oracle")
  void tenantIsolation_sameInstanceSameNameInvisibleAcrossTenants() {
    GroupMembership mA =
        registry.joinGroup(
            new SlotCredentials("team-group", "strong-pass-A!", null), () -> null, TENANT_A);
    registry.confirmJoin("team-group", TENANT_A);
    assertThat(mA.newGroup()).isTrue();

    GroupMembership mB =
        registry.joinGroup(
            new SlotCredentials("team-group", "strong-pass-B!", null), () -> null, TENANT_B);
    registry.confirmJoin("team-group", TENANT_B);
    assertThat(mB.newGroup()).isTrue();
    assertThat(mB.password()).isEqualTo("strong-pass-B!");

    GroupMembership mRoot =
        registry.joinGroup(
            new SlotCredentials("team-group", "strong-pass-R!", null), () -> null, null);
    registry.confirmJoin("team-group", null);
    assertThat(mRoot.newGroup()).isTrue();

    GroupMembership mAReuse =
        registry.joinGroup(
            new SlotCredentials("team-group", "strong-pass-A!", null), () -> null, TENANT_A);
    assertThat(mAReuse.newGroup()).isFalse();

    assertThat(registry.leaveGroup("team-group", TENANT_B)).isTrue();
    assertThat(registry.leaveGroup("team-group", TENANT_A)).isTrue();
    assertThat(registry.leaveGroup("team-group", null)).isTrue();
  }

  @Test
  @DisplayName(
      "join failure lockout (H6): 5 mismatches lock for 5 minutes with verbatim mismatch message; expires after window")
  void joinFailureLockout_fiveFailuresLockThenUnlockAfterWindow() {
    MutableClock clock = new MutableClock(Instant.parse("2026-12-02T00:00:00Z"));
    CredentialGroupRegistry clocked =
        new CredentialGroupRegistry(
            "test-cat", "inst-lock", new InMemoryCredentialGroupStore(), clock);
    clocked.joinGroup(
        new SlotCredentials("locked-group", "Str0ngSecret!99", null), () -> null, TENANT_A);
    clocked.confirmJoin("locked-group", TENANT_A);

    String expectedMsg =
        "credential group locked-group already exists and password does not match (slots in the"
            + " same group must share the same credentials)";
    for (int i = 0; i < 5; i++) {
      String wrongPassword = "wrong-attempt-" + i;
      assertThatThrownBy(
              () ->
                  clocked.joinGroup(
                      new SlotCredentials("locked-group", wrongPassword, null),
                      () -> null,
                      TENANT_A))
          .isInstanceOf(BadRequestException.class)
          .hasMessage(expectedMsg);
    }

    assertThatThrownBy(
            () ->
                clocked.joinGroup(
                    new SlotCredentials("locked-group", "Str0ngSecret!99", null),
                    () -> null,
                    TENANT_A))
        .isInstanceOf(BadRequestException.class)
        .hasMessage(expectedMsg);

    GroupMembership otherTenant =
        clocked.joinGroup(
            new SlotCredentials("locked-group", "OtherStr0ng!99", null), () -> null, TENANT_B);
    assertThat(otherTenant.newGroup()).isTrue();

    clock.advance(Duration.ofMinutes(5).plusSeconds(1));
    GroupMembership unlocked =
        clocked.joinGroup(
            new SlotCredentials("locked-group", "Str0ngSecret!99", null), () -> null, TENANT_A);
    assertThat(unlocked.newGroup()).isFalse();
  }

  @Test
  @DisplayName(
      "below-limit failures then a correct join clear the failure ledger (4 wrong + right →"
          + " another 4 wrong does not lock)")
  void joinFailureLedger_clearedBySuccessfulJoinBelowLimit() {
    MutableClock clock = new MutableClock(Instant.parse("2026-12-02T00:00:00Z"));
    CredentialGroupRegistry clocked =
        new CredentialGroupRegistry(
            "test-cat", "inst-reset", new InMemoryCredentialGroupStore(), clock);
    clocked.joinGroup(
        new SlotCredentials("reset-group", "Str0ngSecret!99", null), () -> null, TENANT_A);
    clocked.confirmJoin("reset-group", TENANT_A);

    for (int i = 0; i < 4; i++) {
      assertThatThrownBy(
              () ->
                  clocked.joinGroup(
                      new SlotCredentials("reset-group", "wrong-attempt", null),
                      () -> null,
                      TENANT_A))
          .isInstanceOf(BadRequestException.class);
    }

    GroupMembership success =
        clocked.joinGroup(
            new SlotCredentials("reset-group", "Str0ngSecret!99", null), () -> null, TENANT_A);
    assertThat(success.newGroup()).isFalse();

    for (int i = 0; i < 4; i++) {
      assertThatThrownBy(
              () ->
                  clocked.joinGroup(
                      new SlotCredentials("reset-group", "wrong-again", null),
                      () -> null,
                      TENANT_A))
          .isInstanceOf(BadRequestException.class);
    }
    GroupMembership stillUsable =
        clocked.joinGroup(
            new SlotCredentials("reset-group", "Str0ngSecret!99", null), () -> null, TENANT_A);
    assertThat(stillUsable.newGroup()).isFalse();
  }

  @Test
  @DisplayName(
      "weak password blacklist (H6): creating a group with a top-100 weak password throws 400")
  void join_weakPasswordOnNewGroup_rejected400() {
    assertThatThrownBy(
            () ->
                registry.joinGroup(
                    new SlotCredentials("weak-grp", "password", null), () -> null, TENANT_A))
        .isInstanceOf(BadRequestException.class)
        .hasMessage(
            "requestedCredentials.password is too common (top-100 weak-password blacklist)");

    assertThatThrownBy(
            () ->
                registry.joinGroup(
                    new SlotCredentials("weak-grp", "12345678", null), () -> null, TENANT_A))
        .isInstanceOf(BadRequestException.class)
        .hasMessage(
            "requestedCredentials.password is too common (top-100 weak-password blacklist)");

    assertThatThrownBy(
            () ->
                registry.joinGroup(
                    new SlotCredentials("weak-grp", "PASSWORD", null), () -> null, TENANT_A))
        .isInstanceOf(BadRequestException.class)
        .hasMessage(
            "requestedCredentials.password is too common (top-100 weak-password blacklist)");
  }

  private static final class MutableClock extends Clock {
    private final AtomicReference<Instant> current;

    MutableClock(Instant initial) {
      this.current = new AtomicReference<>(initial);
    }

    void advance(Duration delta) {
      current.updateAndGet(t -> t.plus(delta));
    }

    @Override
    public ZoneId getZone() {
      return ZoneOffset.UTC;
    }

    @Override
    public Clock withZone(ZoneId zone) {
      return this;
    }

    @Override
    public Instant instant() {
      return current.get();
    }
  }

  @Test
  @SuppressWarnings("unchecked")
  void sweepIfBloated_purgesExpiredKeysOnceLedgerExceedsThreshold() throws Exception {

    ConcurrentHashMap<Object, Deque<Instant>> failures = joinFailuresMap();
    Instant expired = Instant.now().minus(Duration.ofMinutes(6));
    for (int i = 0; i < 10_001; i++) {
      failures.put(
          failureKey("t" + i, "test-cat", "inst-1", "u" + i),
          new ConcurrentLinkedDeque<>(List.of(expired)));
    }

    registry.joinGroup(
        new SlotCredentials("sweep-group", "right-pass", null), () -> null, TENANT_A);

    assertThatThrownBy(
            () ->
                registry.joinGroup(
                    new SlotCredentials("sweep-group", "wrong-pass", null), () -> null, TENANT_A))
        .isInstanceOf(BadRequestException.class);

    assertThat(failures.size()).isEqualTo(1);
  }

  @Test
  @SuppressWarnings("unchecked")
  void sweepIfBloated_keepsFreshBucketsWhilePurgingExpiredOnes() throws Exception {

    ConcurrentHashMap<Object, Deque<Instant>> failures = joinFailuresMap();
    Instant now = Instant.now();
    Instant expired = now.minus(Duration.ofMinutes(6));
    for (int i = 0; i < 10_099; i++) {
      failures.put(
          failureKey("t" + i, "test-cat", "inst-1", "u" + i),
          new ConcurrentLinkedDeque<>(List.of(expired)));
    }
    Deque<Instant> freshDeque = new ConcurrentLinkedDeque<>(List.of(now));
    Object freshKey = failureKey(TENANT_A, "test-cat", "inst-1", "fresh-user");
    failures.put(freshKey, freshDeque);

    invokeSweepIfBloated(now);

    assertThat(failures.size()).isEqualTo(1);
    assertThat(failures).containsKey(freshKey);
    assertThat(freshDeque).isNotEmpty();
  }

  @Test
  void sweepFailureBuckets_concurrentDeleteBeforeCompute_isDeterministic() {

    Instant now = Instant.parse("2026-12-03T00:00:00Z");
    Instant expired = now.minus(Duration.ofMinutes(6));
    Deque<Instant> freshDeque = new ConcurrentLinkedDeque<>(List.of(now));
    AtomicInteger nullVisits = new AtomicInteger();
    ConcurrentHashMap<String, Deque<Instant>> failures =
        new ConcurrentHashMap<>() {
          @Override
          public Deque<Instant> compute(
              String key,
              BiFunction<? super String, ? super Deque<Instant>, ? extends Deque<Instant>>
                  remapping) {
            if ("removed-before-compute".equals(key)) {
              remove(key);
            }
            return super.compute(
                key,
                (k, deque) -> {
                  if (deque == null) {
                    nullVisits.incrementAndGet();
                  }
                  return remapping.apply(k, deque);
                });
          }
        };
    failures.put("expired", new ConcurrentLinkedDeque<>(List.of(expired)));
    failures.put("removed-before-compute", new ConcurrentLinkedDeque<>(List.of(now)));
    failures.put("fresh", freshDeque);

    CredentialGroupRegistry.sweepFailureBuckets(failures, now.minus(Duration.ofMinutes(5)));

    assertThat(nullVisits).hasValue(1);
    assertThat(failures).containsOnlyKeys("fresh");
    assertThat(failures.get("fresh")).isSameAs(freshDeque);
    assertThat(freshDeque).containsExactly(now);
  }

  @Test
  void sweepFailureBuckets_prunesExpiredAndKeepsFreshBuckets() {
    Instant now = Instant.parse("2026-12-03T00:00:00Z");
    Instant expired = now.minus(Duration.ofMinutes(6));
    Deque<Instant> freshDeque = new ConcurrentLinkedDeque<>(List.of(expired, now));
    ConcurrentHashMap<String, Deque<Instant>> failures = new ConcurrentHashMap<>();
    failures.put("expired", new ConcurrentLinkedDeque<>(List.of(expired)));
    failures.put("mixed", freshDeque);

    CredentialGroupRegistry.sweepFailureBuckets(failures, now.minus(Duration.ofMinutes(5)));

    assertThat(failures).containsOnlyKeys("mixed");
    assertThat(failures.get("mixed")).isSameAs(freshDeque);
    assertThat(freshDeque).containsExactly(now);
  }

  @Test
  @SuppressWarnings("unchecked")
  void sweepIfBloated_concurrentWithJoinLedgerUpdates_noUnexpectedFailure() throws Exception {

    int hammerKeys = 4;
    int fillerKeys = 10_000;
    int sweeps = 2_000;
    ConcurrentHashMap<Object, Deque<Instant>> failures = joinFailuresMap();
    InMemoryCredentialGroupStore sharedStore = new InMemoryCredentialGroupStore();
    CredentialGroupRegistry[] registries = new CredentialGroupRegistry[4];
    for (int t = 0; t < registries.length; t++) {
      registries[t] = new CredentialGroupRegistry("test-cat", "inst-1", sharedStore);
    }

    for (int i = 0; i < hammerKeys; i++) {
      String username = "u" + i;
      String password = "Right-Pw-" + i;
      registries[0].joinGroup(null, () -> new SlotCredentials(username, password, null), TENANT_A);
    }

    Object probeFillerKey = failureKey("f-probe", "test-cat", "inst-1", "u-filler");
    for (int i = 0; i < fillerKeys; i++) {
      failures.put(
          failureKey("f" + i, "test-cat", "inst-1", "u" + i),
          new ConcurrentLinkedDeque<>(List.of(Instant.now())));
    }
    failures.put(probeFillerKey, new ConcurrentLinkedDeque<>(List.of(Instant.now())));

    AtomicInteger reused = new AtomicInteger();
    AtomicInteger mismatches = new AtomicInteger();
    AtomicBoolean stop = new AtomicBoolean(false);
    ExecutorService pool = Executors.newFixedThreadPool(registries.length);
    List<Future<?>> hammers = new ArrayList<>();
    for (int t = 0; t < registries.length; t++) {
      CredentialGroupRegistry hammerRegistry = registries[t];

      int keyIndex = t;
      hammers.add(
          pool.submit(
              () -> {
                while (!stop.get()) {
                  int i = keyIndex;
                  String username = "u" + i;
                  hammerRegistry.joinGroup(
                      new SlotCredentials(username, "Right-Pw-" + i, null), () -> null, TENANT_A);
                  reused.incrementAndGet();
                  try {
                    hammerRegistry.joinGroup(
                        new SlotCredentials(username, "Wrong-Pw-" + i, null), () -> null, TENANT_A);
                    throw new IllegalStateException("wrong password must be rejected");
                  } catch (BadRequestException expected) {
                    mismatches.incrementAndGet();
                  }
                }
                return null;
              }));
    }

    try {
      for (int s = 0; s < sweeps && !stop.get(); s++) {
        invokeSweepIfBloated(Instant.now());
      }
    } finally {
      stop.set(true);
    }
    pool.shutdown();
    assertThat(pool.awaitTermination(30, TimeUnit.SECONDS)).isTrue();
    for (Future<?> hammer : hammers) {
      hammer.get(10, TimeUnit.SECONDS);
    }
    assertThat(reused.get()).isGreaterThan(0);
    assertThat(mismatches.get()).isGreaterThan(0);

    assertThat(failures).containsKey(probeFillerKey);
    assertThat(failures.size()).isLessThanOrEqualTo(fillerKeys + 4 * hammerKeys);
  }

  @SuppressWarnings("unchecked")
  private static ConcurrentHashMap<Object, Deque<Instant>> joinFailuresMap() throws Exception {
    Field field = CredentialGroupRegistry.class.getDeclaredField("JOIN_FAILURES");
    field.setAccessible(true);
    return (ConcurrentHashMap<Object, Deque<Instant>>) field.get(null);
  }

  private static Object failureKey(
      String tenantId, String category, String instanceName, String username) throws Exception {
    Class<?> keyClass =
        Class.forName("com.wxcount.kailash.sdk.slot.CredentialGroupRegistry$FailureKey");
    Constructor<?> ctor =
        keyClass.getDeclaredConstructor(String.class, String.class, String.class, String.class);
    ctor.setAccessible(true);
    return ctor.newInstance(tenantId, category, instanceName, username);
  }

  private static void invokeSweepIfBloated(Instant now) throws Exception {
    Method method =
        CredentialGroupRegistry.class.getDeclaredMethod("sweepIfBloated", Instant.class);
    method.setAccessible(true);
    method.invoke(null, now);
  }
}
