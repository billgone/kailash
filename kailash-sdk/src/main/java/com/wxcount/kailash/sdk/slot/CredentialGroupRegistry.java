/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.sdk.slot;

import com.wxcount.common.exception.BadRequestException;
import com.wxcount.kailash.sdk.dto.SlotCredentials;
import com.wxcount.kailash.sdk.error.SlotErrorCode;
import com.wxcount.kailash.sdk.slot.CredentialGroupStore.GroupCredentials;
import com.wxcount.kailash.sdk.validation.WeakPasswordBlacklist;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.function.Supplier;
import lombok.extern.slf4j.Slf4j;

/**
 * Credential group state registry (design 2026-08-28 §3.2; persistence rework 2026-09-01 §4.2;
 * instance pool extension 2026-09-03; tenant namespace + hardening 2026-12-02 security audit H6) —
 * isolates the key space by {@code (category, instanceName, tenantId, username)} and manages
 * "username → credentials + in-group slot count".
 *
 * <p>Per-instance instances: one registry instance per (category, instance); each operation carries
 * {@code tenantId} ({@code null} = platform / ROOT scope) — the group ledger is keyed in four
 * dimensions, so a same-name group of another tenant is invisible here and both cross-tenant group
 * takeover and the password-mismatch probing oracle are eliminated. One residual boundary lives
 * below this ledger: the underlying physical instance's user table is globally unique per instance
 * (no tenant dimension), so on a shared physical instance (e.g. a PROVIDER-pool instance) a
 * same-name request from another tenant is rejected with 400 by the driver's instance-level
 * existence check (anti-overwrite of the existing account; an instance-level username-occupancy
 * signal, never a password signal).
 *
 * <p>Hardening (H6):
 *
 * <ul>
 *   <li>New-group creation with consumer-requested credentials rejects passwords on {@link
 *       WeakPasswordBlacklist} with 400 {@code SPEC_FIELD_INVALID} (warn-logged without the
 *       password).
 *   <li>Repeated password mismatches on the same {@code (tenantId, category, instanceName,
 *       username)} trigger a 5-failure / 5-minute lockout stored in a class-level map; while locked
 *       the registry throws the exact same 400 message as a password mismatch so no extra probing
 *       signal is exposed. Lockout engagement and lock-period rejections are warn-logged (security
 *       observability; identity fields only, never the password).
 * </ul>
 */
@Slf4j
public final class CredentialGroupRegistry {

  /** Maximum password-mismatch failures allowed within {@link #FAILURE_WINDOW} before lockout. */
  static final int FAILURE_LIMIT = 5;

  /** Sliding window and lockout duration for credential-group join failures. */
  static final Duration FAILURE_WINDOW = Duration.ofMinutes(5);

  /** Map size threshold triggering opportunistic sweep of expired failure buckets. */
  private static final int FAILURE_SWEEP_THRESHOLD = 10_000;

  /**
   * Failure-ledger key: the full four-dimensional group identity (record {@code equals}/{@code
   * hashCode} handle {@code null tenantId} natively — no string concatenation, no null-vs-empty
   * collision).
   */
  private record FailureKey(
      String tenantId, String category, String instanceName, String username) {}

  /**
   * Class-level failure ledger keyed by {@link FailureKey} so lockout holds across registry
   * instances sharing the same JVM. All reads, prunes and writes of a bucket run inside {@link
   * ConcurrentMap#compute} — i.e. under the map's per-key bin lock — so a concurrent full-map sweep
   * can never decouple a bucket from a writer (read-judge-remove-write is atomic per key).
   */
  private static final ConcurrentMap<FailureKey, Deque<Instant>> JOIN_FAILURES =
      new ConcurrentHashMap<>();

  private final String category;
  private final String instanceName;
  private final CredentialGroupStore store;
  private final Clock clock;

  /**
   * @param category the category (key-space isolation dimension)
   * @param instanceName the instance name (key-space isolation dimension)
   * @param store the group state access implementation (InMemoryCredentialGroupStore for driver
   *     UTs; engine's JPA implementation for production wiring)
   */
  public CredentialGroupRegistry(String category, String instanceName, CredentialGroupStore store) {
    this(category, instanceName, store, Clock.systemUTC());
  }

  /** Package-private constructor allowing deterministic clock injection in unit tests. */
  CredentialGroupRegistry(
      String category, String instanceName, CredentialGroupStore store, Clock clock) {
    this.category = category;
    this.instanceName = instanceName;
    this.store = store;
    this.clock = clock;
  }

  /**
   * Join result: group credentials plus whether the group is newly created (for new groups the
   * caller must actually run CREATE USER/ROLE against the infrastructure).
   */
  public record GroupMembership(String username, String password, boolean newGroup) {}

  /**
   * Joins (or creates) a credential group scoped to {@code tenantId}.
   *
   * @param requested the requested credentials ({@code null} = derive a new group);
   *     username+password must both be present
   * @param newGroupCredentials generator for the derived new-group credentials (invoked only when
   *     requested is {@code null})
   * @param tenantId the slot's tenant identifier ({@code null} = platform / ROOT scope)
   * @return the group credentials plus the newGroup flag
   * @throws BadRequestException same username with a different password (or locked out after
   *     repeated failures), weak password on new group creation, or requested missing
   *     username/password
   */

  @SuppressWarnings("PMD.AvoidSynchronizedStatement")
  public GroupMembership joinGroup(
      SlotCredentials requested, Supplier<SlotCredentials> newGroupCredentials, String tenantId) {
    synchronized (this) {
      if (requested == null) {
        SlotCredentials generated = newGroupCredentials.get();
        store.create(category, instanceName, tenantId, generated.username(), generated.password());
        return new GroupMembership(generated.username(), generated.password(), true);
      }
      if (requested.username() == null || requested.password() == null) {
        throw new BadRequestException(
            SlotErrorCode.SPEC_FIELD_INVALID,
            "requestedCredentials must carry username+password, got: " + requested);
      }
      Instant now = clock.instant();
      FailureKey failureKey =
          new FailureKey(tenantId, category, instanceName, requested.username());
      if (isLocked(failureKey, now)) {
        log.warn(
            "[credential-group] join rejected during failure lockout: tenant={}, category={},"
                + " instance={}, username={}",
            tenantId,
            category,
            instanceName,
            requested.username());
        throw passwordMismatch(requested.username());
      }
      Optional<GroupCredentials> existing =
          store.find(category, instanceName, tenantId, requested.username());
      if (existing.isPresent()) {
        if (!constantTimeEquals(existing.get().password(), requested.password())) {
          recordFailure(failureKey, now);
          throw passwordMismatch(requested.username());
        }
        JOIN_FAILURES.remove(failureKey);
        return new GroupMembership(existing.get().username(), existing.get().password(), false);
      }
      if (WeakPasswordBlacklist.isWeak(requested.password())) {
        log.warn(
            "[credential-group] new group rejected: password on top-100 weak-password blacklist,"
                + " tenant={}, category={}, instance={}, username={}",
            tenantId,
            category,
            instanceName,
            requested.username());
        throw new BadRequestException(
            SlotErrorCode.SPEC_FIELD_INVALID,
            "requestedCredentials.password is too common (top-100 weak-password blacklist)");
      }
      store.create(category, instanceName, tenantId, requested.username(), requested.password());
      return new GroupMembership(requested.username(), requested.password(), true);
    }
  }

  /**
   * Leaves the group (decrements the in-group count by one).
   *
   * @param username the group username
   * @param tenantId the slot's tenant identifier ({@code null} = platform / ROOT scope)
   * @return true = the group reached zero and was removed (the caller runs DROP USER/ROLE +
   *     cleanup); false = the group still has slots
   * @throws com.wxcount.common.exception.SystemException the username has no group in this tenant
   *     scope (dirty state — fail-fast)
   */

  @SuppressWarnings("PMD.AvoidSynchronizedStatement")
  public boolean leaveGroup(String username, String tenantId) {
    synchronized (this) {
      return store.decrementAndRemoveIfZero(category, instanceName, tenantId, username);
    }
  }

  /**
   * Increments the in-group count by one (the driver calls this after all infrastructure operations
   * succeed).
   *
   * @param username the group username
   * @param tenantId the slot's tenant identifier ({@code null} = platform / ROOT scope)
   * @throws com.wxcount.common.exception.SystemException the username has no group (thrown by the
   *     store)
   */

  @SuppressWarnings("PMD.AvoidSynchronizedStatement")
  public void confirmJoin(String username, String tenantId) {
    synchronized (this) {
      store.increment(category, instanceName, tenantId, username);
    }
  }

  /**
   * Abandons the group (only for rolling back a failed new-group creation — removes directly
   * without checking the count).
   *
   * @param username the group username
   * @param tenantId the slot's tenant identifier ({@code null} = platform / ROOT scope)
   */

  @SuppressWarnings("PMD.AvoidSynchronizedStatement")
  public void abandonGroup(String username, String tenantId) {
    synchronized (this) {
      store.delete(category, instanceName, tenantId, username);
    }
  }

  /** Test observation: snapshot of group names. */
  @SuppressWarnings("PMD.AvoidSynchronizedStatement")
  Set<String> debugGroups() {
    synchronized (this) {
      return store.list(category, instanceName);
    }
  }

  /** Package-private test hook to clear the class-level failure ledger between unit tests. */
  static void clearJoinFailuresForTest() {
    JOIN_FAILURES.clear();
  }

  /**
   * Whether the four-dimensional group identity is inside the failure lockout window. All bucket
   * access runs inside {@link ConcurrentMap#compute} (per-key bin lock): expired entries are pruned
   * and an emptied bucket removed atomically — no window where a concurrent sweep can decouple a
   * bucket from this read-judge cycle.
   */
  private static boolean isLocked(FailureKey key, Instant now) {
    sweepIfBloated(now);
    Instant cutoff = now.minus(FAILURE_WINDOW);
    Deque<Instant> timestamps =
        JOIN_FAILURES.compute(
            key,
            (k, deque) -> {
              if (deque == null) {
                return null;
              }
              pruneExpired(deque, cutoff);
              return deque.isEmpty() ? null : deque;
            });
    return timestamps != null && timestamps.size() >= FAILURE_LIMIT;
  }

  /**
   * Records one password-mismatch failure for the four-dimensional group identity (expire-prune +
   * append atomically inside {@link ConcurrentMap#compute}); warn-logs once at the moment the
   * bucket reaches {@link #FAILURE_LIMIT} (lockout engagement — identity fields only, never the
   * password). Called only while not locked, so {@code size == FAILURE_LIMIT} after the append is
   * exactly the not-locked → locked transition.
   */
  private static void recordFailure(FailureKey key, Instant now) {
    Instant cutoff = now.minus(FAILURE_WINDOW);
    Deque<Instant> after =
        JOIN_FAILURES.compute(
            key,
            (k, deque) -> {
              Deque<Instant> timestamps = deque == null ? new ArrayDeque<>() : deque;
              pruneExpired(timestamps, cutoff);
              timestamps.addLast(now);
              return timestamps;
            });
    if (after.size() == FAILURE_LIMIT) {
      log.warn(
          "[credential-group] password-mismatch failure limit reached, join lockout engaged for"
              + " {} minutes: tenant={}, category={}, instance={}, username={}",
          FAILURE_WINDOW.toMinutes(),
          key.tenantId(),
          key.category(),
          key.instanceName(),
          key.username());
    }
    sweepIfBloated(now);
  }

  private static void pruneExpired(Deque<Instant> timestamps, Instant cutoff) {
    while (!timestamps.isEmpty() && timestamps.peekFirst().isBefore(cutoff)) {
      timestamps.pollFirst();
    }
  }

  /**
   * Opportunistic full-map cleanup when the ledger grows past {@link #FAILURE_SWEEP_THRESHOLD}.
   * Prune-and-remove of each bucket also runs inside {@link ConcurrentMap#compute}, so a concurrent
   * {@link #recordFailure}/{@link #isLocked} on the same key serializes with this sweep at the bin
   * lock and its newly written timestamp can never be lost with a decoupled bucket.
   */
  private static void sweepIfBloated(Instant now) {
    if (JOIN_FAILURES.size() <= FAILURE_SWEEP_THRESHOLD) {
      return;
    }
    sweepFailureBuckets(JOIN_FAILURES, now.minus(FAILURE_WINDOW));
  }

  /**
   * Prunes every failure bucket and removes empty buckets inside {@link ConcurrentMap#compute}. A
   * key may have been deleted after the key-set iterator observed it but before compute starts; the
   * null branch leaves that concurrent deletion intact.
   */
  static <K> void sweepFailureBuckets(ConcurrentMap<K, Deque<Instant>> map, Instant cutoff) {
    for (K key : map.keySet()) {
      map.compute(
          key,
          (k, deque) -> {
            if (deque == null) {
              return null;
            }
            pruneExpired(deque, cutoff);
            return deque.isEmpty() ? null : deque;
          });
    }
  }

  private static boolean constantTimeEquals(String expected, String actual) {
    return MessageDigest.isEqual(
        expected.getBytes(StandardCharsets.UTF_8), actual.getBytes(StandardCharsets.UTF_8));
  }

  private static BadRequestException passwordMismatch(String username) {
    return new BadRequestException(
        SlotErrorCode.SPEC_FIELD_INVALID,
        "credential group "
            + username
            + " already exists and password does not match (slots in the same group must share the"
            + " same credentials)");
  }
}
