/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */

package com.wxcount.kailash.plugin.es.driver;

import com.wxcount.common.exception.InternalErrorException;
import com.wxcount.kailash.sdk.error.SlotErrorCode;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class EsIndicesGroupHexTest {

  @Test
  void groupHexOf_nonNamespacePrefix_throws() {
    assertThatThrownBy(() -> EsIndices.groupHexOf("not-a-namespace"))
        .isInstanceOf(InternalErrorException.class)
        .hasMessageContaining("does not carry group namespace");
  }

  @Test
  void groupHexOf_emptyHex_throws() {
    assertThatThrownBy(() -> EsIndices.groupHexOf("kg-"))
        .isInstanceOf(InternalErrorException.class)
        .hasMessageContaining("empty group hex");
  }

  @Test
  void groupHexOf_legalForms_roundTrip() {
    assertThat(EsIndices.groupHexOf("kg-abc12345-it_x")).isEqualTo("abc12345");
    assertThat(EsIndices.groupHexOf("kg-abc12345-")).isEqualTo("abc12345");
  }

  @Test
  void groupHexOf_throwsCarryDeprovisionFailedCode() {
    assertThatThrownBy(() -> EsIndices.groupHexOf(null))
        .isInstanceOf(InternalErrorException.class)
        .satisfies(
            e ->
                assertThat(((InternalErrorException) e).getErrorCode())
                    .isEqualTo(SlotErrorCode.DEPROVISION_FAILED));
  }
}
