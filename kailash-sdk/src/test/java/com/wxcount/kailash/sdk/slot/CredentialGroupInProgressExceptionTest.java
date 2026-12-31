/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.sdk.slot;

import com.wxcount.common.exception.ConflictException;
import com.wxcount.kailash.sdk.error.SlotErrorCode;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class CredentialGroupInProgressExceptionTest {

  @Test
  void carriesTransitionalCodeAndIdentifiersWithoutPassword() {
    CredentialGroupInProgressException failure =
        new CredentialGroupInProgressException(17L, "slot-1");

    assertThat(failure).isInstanceOf(ConflictException.class);
    assertThat(failure.getErrorCode()).isEqualTo(SlotErrorCode.SLOT_TRANSITIONAL);
    assertThat(failure.getCredentialGroupId()).isEqualTo(17L);
    assertThat(failure.getSlotId()).isEqualTo("slot-1");
    assertThat(failure.getMessage())
        .isEqualTo("credential group 17 is creating or releasing, slot slot-1; retry later")
        .doesNotContain("secret-password");
  }

  @Test
  void wireReconstructionPreservesMessageWithoutParsingIdentifiers() {
    CredentialGroupInProgressException failure =
        new CredentialGroupInProgressException(
            SlotErrorCode.SLOT_TRANSITIONAL, "remote creating or releasing");

    assertThat(failure.getErrorCode()).isEqualTo(SlotErrorCode.SLOT_TRANSITIONAL);
    assertThat(failure.getMessage()).isEqualTo("remote creating or releasing");
    assertThat(failure.getCredentialGroupId()).isEqualTo(-1);
    assertThat(failure.getSlotId()).isNull();
  }
}
