/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.sdk.slot;

import java.util.Optional;
import java.util.Set;

/**
 * Credential group state access SPI (persistence rework 2026-09-01 §4.1; instance pool extension
 * 2026-09-03; tenant namespace extension 2026-12-02 security audit H6) — the read/write boundary
 * for "(category, instanceName, tenantId, username) → password + in-group slot count".
 *
 * <p>The sdk defines only the contract (zero JPA dependency): engine provides the JPA
 * implementation (the only legitimate source for production wiring, fail-fast when the bean is
 * missing, no-fallback); {@link InMemoryCredentialGroupStore} exists only for driver UTs and
 * agent-side tests. Concurrency semantics: same-category group operations are serialized in-process
 * by {@link CredentialGroupRegistry}'s method-level synchronized; count atomicity is owned by the
 * store implementation (the JPA implementation uses atomic SQL UPDATEs).
 *
 * <p>The key space has four dimensions {@code (category, instanceName, tenantId, username)} —
 * {@code tenantId == null} represents platform/ROOT scope. Two layers of isolation must be read
 * apart: at the group-ledger layer, looking up a group owned by another tenant returns empty, so
 * cross-tenant group takeover and the password-mismatch probing oracle are eliminated entirely. At
 * the physical layer, the underlying instance's user table is globally unique per instance (no
 * tenant dimension) — on a shared physical instance (e.g. a PROVIDER-pool instance) a same-name
 * group request from another tenant is rejected with 400 by the driver's instance-level existence
 * check to prevent overwriting the existing account; that rejection exposes an instance-level
 * username-occupancy signal (never a password signal). {@link #findInstanceNames} serves placement
 * decisions by looking up which instances a group name currently lives on within the caller's
 * tenant scope.
 */
public interface CredentialGroupStore {

  /**
   * Snapshot of the group credentials.
   *
   * @param username group username
   * @param password group password
   * @param tenantId owning tenant id ({@code null} = platform / ROOT scope)
   */
  record GroupCredentials(String username, String password, String tenantId) {}

  /**
   * Looks up the group credentials within the four-dimensional key space.
   *
   * @param category the category (key-space isolation dimension)
   * @param instanceName the instance name (key-space isolation dimension)
   * @param tenantId the tenant identifier ({@code null} = platform / ROOT scope)
   * @param username the group username
   * @return the group credentials snapshot; no group in this tenant scope → empty
   */
  Optional<GroupCredentials> find(
      String category, String instanceName, String tenantId, String username);

  /**
   * Creates a group (the count starts at 0). A unique constraint acts as the backstop for
   * concurrent creation (cannot happen under a single instance + registry synchronized; a conflict
   * is thrown, never swallowed).
   *
   * <p>The conflict exception type depends on the implementation: the JPA implementation throws
   * {@code DataIntegrityViolationException} (classified inside the store by the cause chain on the
   * SQLite side; natively translated by Spring on the MySQL side; explicit duplicate check for
   * {@code tenantId == null} where SQL UNIQUE treats NULLs as distinct); the in-memory
   * implementation throws SystemException(ILLEGAL_STATE) for an existing group.
   *
   * @param category the category
   * @param instanceName the instance name
   * @param tenantId the tenant identifier ({@code null} = platform / ROOT scope)
   * @param username the group username
   * @param password the group password
   */
  void create(
      String category, String instanceName, String tenantId, String username, String password);

  /**
   * Increments the in-group count by one (the driver calls this after all infrastructure operations
   * succeed). Missing group → SystemException(ILLEGAL_STATE) (matching the original confirmJoin
   * semantics: dirty state fails fast instead of staying silent).
   *
   * @param category the category
   * @param instanceName the instance name
   * @param tenantId the tenant identifier ({@code null} = platform / ROOT scope)
   * @param username the group username
   */
  void increment(String category, String instanceName, String tenantId, String username);

  /**
   * Decrements the in-group count by one; when it reaches zero the group is removed and true is
   * returned. Missing group → SystemException(ILLEGAL_STATE) (matching the original leaveGroup
   * semantics: dirty state fails fast instead of staying silent). "Decrement the count + remove the
   * row at zero" completes atomically within a single transaction inside the implementation
   * (decided in kailash/docs/superpowers/specs/2026-09-01-kailash-persistent-repository-design.md
   * D9 — no count=0 residual window).
   *
   * @param category the category
   * @param instanceName the instance name
   * @param tenantId the tenant identifier ({@code null} = platform / ROOT scope)
   * @param username the group username
   * @return true = the group reached zero and was removed (the caller runs DROP USER/ROLE +
   *     cleanup); false = the group still has slots
   */
  boolean decrementAndRemoveIfZero(
      String category, String instanceName, String tenantId, String username);

  /**
   * Removes the group unconditionally (used by abandonGroup rollback — does not check the count;
   * idempotent, no throw when the group does not exist).
   *
   * @param category the category
   * @param instanceName the instance name
   * @param tenantId the tenant identifier ({@code null} = platform / ROOT scope)
   * @param username the group username
   */
  void delete(String category, String instanceName, String tenantId, String username);

  /**
   * Test observation: snapshot of group names under the given (category, instanceName) across all
   * tenants.
   *
   * @param category the category
   * @param instanceName the instance name
   * @return all group usernames under the given (category, instanceName) (none → empty set)
   */
  Set<String> list(String category, String instanceName);

  /**
   * For group-affinity placement: which instances the group name currently exists on within the
   * given tenant scope (normally 0 or 1 — a cross-instance residue after the group row was removed
   * at zero is a dirty-state signal).
   *
   * @param category the category
   * @param tenantId the tenant identifier ({@code null} = platform / ROOT scope)
   * @param username the group username
   * @return the set of instance names where the group lives (none → empty set)
   */
  Set<String> findInstanceNames(String category, String tenantId, String username);

  /**
   * Persists the group hex (i6, 2026-10-12 security ledger batch 5; tenant-scoped 2026-12-02 H6):
   * the group namespace segment of the es/minio drivers — the hex segment in resource names {@code
   * kg-<group hex>-…} and in privilege object names, randomly derived once at group creation and
   * unchanged while the group lives.
   *
   * <p>Default empty implementation keeps the status quo for third-party stores unaware of the hex
   * concept.
   *
   * @param category the category (key-space isolation dimension)
   * @param instanceName the instance name (key-space isolation dimension)
   * @param tenantId the tenant identifier ({@code null} = platform / ROOT scope)
   * @param username the group username
   * @param hex the group hex (8 lowercase hex characters, {@code SlotNameDeriver.HEX_LENGTH})
   */
  default void saveGroupHex(
      String category, String instanceName, String tenantId, String username, String hex) {

  }

  /**
   * Reads back the group hex persisted by {@link #saveGroupHex} (the fallback channel when the
   * driver's in-memory cache misses, i6; tenant-scoped 2026-12-02 H6).
   *
   * @param category the category
   * @param instanceName the instance name
   * @param tenantId the tenant identifier ({@code null} = platform / ROOT scope)
   * @param username the group username
   * @return the group hex; missing group, or a group created before the hex persistence mechanism
   *     shipped (column NULL) → {@code null}
   */
  default String findGroupHex(
      String category, String instanceName, String tenantId, String username) {
    return null;
  }
}
