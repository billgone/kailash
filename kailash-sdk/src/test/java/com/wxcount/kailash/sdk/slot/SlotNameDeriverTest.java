/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.sdk.slot;

import com.wxcount.common.error.SystemErrorCode;
import com.wxcount.common.exception.BadRequestException;
import com.wxcount.common.exception.SystemException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class SlotNameDeriverTest {

  @Test
  @DisplayName("derive without suffix: returns kg-<8hex>")
  void derive_noSuffix() {
    String name = SlotNameDeriver.derive("slot-1a2b3c4d5e6f7081", null, n -> false);
    assertThat(name).matches("kg-[0-9a-f]{8}");
  }

  @Test
  @DisplayName("derive with suffix: returns kg-<8hex>-<suffix>")
  void derive_withSuffix() {
    String name = SlotNameDeriver.derive("slot-1a2b3c4d5e6f7081", "it_shared", n -> false);
    assertThat(name).matches("kg-[0-9a-f]{8}-it_shared");
  }

  @Test
  @DisplayName(
      "collision advance: advance to the next window when the first candidate already exists")
  void derive_collisionAdvances() {
    String first = SlotNameDeriver.derive("slot-1a2b3c4d5e6f7081", "x", n -> false);

    String second = SlotNameDeriver.derive("slot-1a2b3c4d5e6f7081", "x", n -> n.equals(first));
    assertThat(second).matches("kg-[0-9a-f]{8}-x").isNotEqualTo(first);
  }

  @Test
  @DisplayName("all 4 windows collided: throws SystemException(ILLEGAL_STATE)")
  void derive_allCollided() {
    assertThatThrownBy(() -> SlotNameDeriver.derive("slot-ffffffffffffffff", "x", n -> true))
        .isInstanceOfSatisfying(
            SystemException.class,
            e -> assertThat(e.getErrorCode()).isEqualTo(SystemErrorCode.ILLEGAL_STATE));
  }

  @Test
  @DisplayName("hexOf: extract the 8hex segment from the full name")
  void hexOf_extracts() {
    String name = SlotNameDeriver.derive("slot-1a2b3c4d5e6f7081", "x", n -> false);
    assertThat(SlotNameDeriver.hexOf(name)).matches("[0-9a-f]{8}");
  }

  @Test
  @DisplayName("hexOf: underscore variant (kg_<hex>...) accepted, hex segment extracted")
  void hexOf_underscoreVariant() {
    assertThat(SlotNameDeriver.hexOf("kg_1a2b3c4d_it_shared")).isEqualTo("1a2b3c4d");
  }

  @Test
  @DisplayName("hexOf: wrong prefix throws IllegalArgumentException carrying the actual value")
  void hexOf_wrongPrefix() {
    assertThatThrownBy(() -> SlotNameDeriver.hexOf("xx-1a2b3c4d"))
        .isInstanceOf(BadRequestException.class)
        .hasMessageContaining("xx-1a2b3c4d");
  }

  @Test
  @DisplayName("hexOf: shorter than prefix + 8hex throws IllegalArgumentException")
  void hexOf_tooShort() {
    assertThatThrownBy(() -> SlotNameDeriver.hexOf("kg-1a2b"))
        .isInstanceOf(BadRequestException.class)
        .hasMessageContaining("kg-1a2b");
  }

  @Test
  @DisplayName("hexOf: null input throws IllegalArgumentException")
  void hexOf_null() {
    assertThatThrownBy(() -> SlotNameDeriver.hexOf(null))
        .isInstanceOf(BadRequestException.class)
        .hasMessageContaining("null");
  }

  @Test
  @DisplayName(
      "hex pool shorter than 32 bits: padded with random UUID (derivation still works when slotId has no hex)")
  void derive_hexPoolPadded() {
    String name = SlotNameDeriver.derive("zzz", "x", n -> false);
    assertThat(name).matches("kg-[0-9a-f]{8}-x");
  }
}
