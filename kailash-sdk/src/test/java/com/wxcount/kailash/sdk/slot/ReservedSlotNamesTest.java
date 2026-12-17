/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.sdk.slot;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;

class ReservedSlotNamesTest {

  @ParameterizedTest
  @ValueSource(
      strings = {
        "root",
        "ROOT",
        "Admin",
        "elastic",
        "POSTGRES",
        "kailash",
        "kailash_ops",
        "KAILASH_OPS",
        "tangka",
        "default",
        "DEFAULT",
        "ku_anything",
        "KU_0000ABCD",
        "kr_role1",
        "kg-x",
        "KG-1234abcd",
        "ku-minio",
        "kp-policy",
        "kg_schema"
      })
  @DisplayName("exact reserved names (case-insensitive) and full reserved prefixes are rejected")
  void isReserved_matchesExactNamesAndFullPrefixes(String username) {
    assertThat(ReservedSlotNames.isReserved(username)).isTrue();
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "alice",
        "kuang",
        "kramer",
        "kgb",
        "team-group",
        "root_app",
        "admin1",
        "my_tangka"
      })
  @DisplayName("normal usernames and partial prefix lookalikes like kuang are allowed")
  void isReserved_allowsNonReservedAndPartialPrefixLookalikes(String username) {
    assertThat(ReservedSlotNames.isReserved(username)).isFalse();
  }

  @Test
  @DisplayName("null and blank inputs return false")
  void isReserved_nullOrBlankReturnsFalse() {
    assertThat(ReservedSlotNames.isReserved(null)).isFalse();
    assertThat(ReservedSlotNames.isReserved("")).isFalse();
    assertThat(ReservedSlotNames.isReserved("   ")).isFalse();
  }
}
