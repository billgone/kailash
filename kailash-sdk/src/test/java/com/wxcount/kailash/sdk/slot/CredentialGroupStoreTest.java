/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.sdk.slot;

import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;

class CredentialGroupStoreTest {

  private static final class DefaultsOnlyStore implements CredentialGroupStore {
    @Override
    public Optional<GroupCredentials> find(
        String category, String instanceName, String tenantId, String username) {
      return Optional.empty();
    }

    @Override
    public void create(
        String category, String instanceName, String tenantId, String username, String password) {}

    @Override
    public void increment(String category, String instanceName, String tenantId, String username) {}

    @Override
    public boolean decrementAndRemoveIfZero(
        String category, String instanceName, String tenantId, String username) {
      return false;
    }

    @Override
    public void delete(String category, String instanceName, String tenantId, String username) {}

    @Override
    public Set<String> list(String category, String instanceName) {
      return Set.of();
    }

    @Override
    public Set<String> findInstanceNames(String category, String tenantId, String username) {
      return Set.of();
    }
  }

  private final CredentialGroupStore store = new DefaultsOnlyStore();

  @Test
  @DisplayName("default saveGroupHex is a no-op (third-party store unaware of hex)")
  void defaultSaveGroupHex_isNoOp() {
    assertThatCode(() -> store.saveGroupHex("cat", "inst-1", "tenant-a", "user1", "aaaabbbb"))
        .doesNotThrowAnyException();
    assertThat(store.findGroupHex("cat", "inst-1", "tenant-a", "user1")).isNull();
  }

  @Test
  @DisplayName("default findGroupHex returns null (not an error - driver keeps its ISE path)")
  void defaultFindGroupHex_returnsNull() {
    assertThat(store.findGroupHex("cat", "inst-1", "tenant-a", "user1")).isNull();
    assertThat(store.findGroupHex("nonexistent-category", "nonexistent-instance", null, "nobody"))
        .isNull();
  }
}
