/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.sdk.slot;

import com.wxcount.common.error.SystemErrorCode;
import com.wxcount.common.exception.SystemException;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Collectors;

/**
 * In-memory implementation of {@link CredentialGroupStore} — structure {@code category →
 * (instanceName → (scopedKey(tenantId, username) → group state))} (four-dimensional key space
 * {@code (category, instanceName, tenantId, username)}, 2026-12-02 security audit H6).
 *
 * <p>Concurrency semantics: synchronized protection is guaranteed by the outer {@link
 * CredentialGroupRegistry} (called single-threaded per instance), so this implementation relies on
 * ConcurrentHashMap + atomic counters and adds no locking of its own. Positioning: handed to driver
 * UTs and standalone agents via explicit {@code new} (the only legitimate source for engine
 * production wiring is engine's JPA implementation, no-fallback).
 */
public final class InMemoryCredentialGroupStore implements CredentialGroupStore {

  /** Sentinel key segment representing {@code tenantId == null} (platform / ROOT scope). */
  private static final String PLATFORM_TENANT_SENTINEL = "\0";

  /** Group state: credentials, owning tenant id, plus the in-group slot count. */
  private record GroupState(
      String username, String password, String tenantId, AtomicInteger count) {}

  /**
   * The group state record is immutable except for the AtomicInteger — snapshot semantics suffice
   * (count reads happen inside the registry lock).
   */
  @SuppressWarnings("PMD.ImmutableRecord")
  private final Map<String, Map<String, Map<String, GroupState>>> groups =
      new ConcurrentHashMap<>();

  /**
   * Group hex table (i6, 2026-10-12 security ledger batch 5; four-dimensional key space aligned
   * with the JPA implementation's {@code group_hex} column) — keys encode {@code
   * category/instance/tenantId/username}.
   */
  private final Map<String, String> groupHexes = new ConcurrentHashMap<>();

  @Override
  public Optional<GroupCredentials> find(
      String category, String instanceName, String tenantId, String username) {
    GroupState state = stateOf(category, instanceName, tenantId, username);
    return state == null
        ? Optional.empty()
        : Optional.of(new GroupCredentials(state.username(), state.password(), state.tenantId()));
  }

  @Override
  public void create(
      String category, String instanceName, String tenantId, String username, String password) {
    String key = scopedKey(tenantId, username);
    GroupState existing =
        byInstance(category, instanceName)
            .putIfAbsent(key, new GroupState(username, password, tenantId, new AtomicInteger(0)));
    if (existing != null) {
      throw new SystemException(
          SystemErrorCode.ILLEGAL_STATE,
          "credential group already exists: "
              + category
              + "/"
              + instanceName
              + "/"
              + tenantLabel(tenantId)
              + "/"
              + username);
    }
  }

  @Override
  public void increment(String category, String instanceName, String tenantId, String username) {
    requiredState(category, instanceName, tenantId, username).count().incrementAndGet();
  }

  @Override
  public boolean decrementAndRemoveIfZero(
      String category, String instanceName, String tenantId, String username) {
    Map<String, GroupState> byInstance = instanceMapOf(category, instanceName);
    String key = scopedKey(tenantId, username);
    GroupState state = byInstance == null ? null : byInstance.get(key);
    if (state == null) {
      throw missingGroup(category, instanceName, tenantId, username);
    }
    boolean removed = state.count().decrementAndGet() <= 0 && byInstance.remove(key) != null;
    if (removed) {
      groupHexes.remove(hexKey(category, instanceName, tenantId, username));
    }
    return removed;
  }

  @Override
  public void delete(String category, String instanceName, String tenantId, String username) {
    Map<String, GroupState> byInstance = instanceMapOf(category, instanceName);
    if (byInstance != null) {
      byInstance.remove(scopedKey(tenantId, username));
      groupHexes.remove(hexKey(category, instanceName, tenantId, username));
    }
  }

  @Override
  public Set<String> list(String category, String instanceName) {
    Map<String, GroupState> byInstance = instanceMapOf(category, instanceName);
    if (byInstance == null) {
      return Set.of();
    }
    return byInstance.values().stream()
        .map(GroupState::username)
        .collect(Collectors.toUnmodifiableSet());
  }

  @Override
  public Set<String> findInstanceNames(String category, String tenantId, String username) {
    Map<String, Map<String, GroupState>> byCategory = groups.get(category);
    if (byCategory == null) {
      return Set.of();
    }
    String key = scopedKey(tenantId, username);
    return byCategory.entrySet().stream()
        .filter(entry -> entry.getValue().containsKey(key))
        .map(Map.Entry::getKey)
        .collect(Collectors.toUnmodifiableSet());
  }

  /**
   * Persists the group hex (i6; fails fast on a missing group to match {@link #increment}; same-key
   * calls overwrite, last write wins).
   */
  @Override
  public void saveGroupHex(
      String category, String instanceName, String tenantId, String username, String hex) {
    requiredState(category, instanceName, tenantId, username);
    groupHexes.put(hexKey(category, instanceName, tenantId, username), hex);
  }

  /**
   * Reads the group hex: missing group, or no hex persisted after creation → {@code null} (matches
   * the JPA implementation's column NULL semantics; null is not an error).
   */
  @Override
  public String findGroupHex(
      String category, String instanceName, String tenantId, String username) {
    return groupHexes.get(hexKey(category, instanceName, tenantId, username));
  }

  private static String scopedKey(String tenantId, String username) {
    String tenantPart = tenantId == null ? PLATFORM_TENANT_SENTINEL : "t:" + tenantId;
    return tenantPart + "\0" + username;
  }

  private static String hexKey(
      String category, String instanceName, String tenantId, String username) {
    return category + "\0" + instanceName + "\0" + scopedKey(tenantId, username);
  }

  private static String tenantLabel(String tenantId) {
    return tenantId == null ? "<platform>" : tenantId;
  }

  private Map<String, GroupState> byInstance(String category, String instanceName) {
    return groups
        .computeIfAbsent(category, key -> new ConcurrentHashMap<>())
        .computeIfAbsent(instanceName, key -> new ConcurrentHashMap<>());
  }

  private Map<String, GroupState> instanceMapOf(String category, String instanceName) {
    Map<String, Map<String, GroupState>> byCategory = groups.get(category);
    return byCategory == null ? null : byCategory.get(instanceName);
  }

  private GroupState stateOf(
      String category, String instanceName, String tenantId, String username) {
    Map<String, GroupState> byInstance = instanceMapOf(category, instanceName);
    return byInstance == null ? null : byInstance.get(scopedKey(tenantId, username));
  }

  private GroupState requiredState(
      String category, String instanceName, String tenantId, String username) {
    GroupState state = stateOf(category, instanceName, tenantId, username);
    if (state == null) {
      throw missingGroup(category, instanceName, tenantId, username);
    }
    return state;
  }

  private SystemException missingGroup(
      String category, String instanceName, String tenantId, String username) {
    return new SystemException(
        SystemErrorCode.ILLEGAL_STATE,
        "credential group does not exist: "
            + category
            + "/"
            + instanceName
            + "/"
            + tenantLabel(tenantId)
            + "/"
            + username
            + " (inconsistent state, please investigate)");
  }
}
