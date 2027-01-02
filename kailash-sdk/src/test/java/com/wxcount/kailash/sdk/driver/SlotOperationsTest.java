/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.sdk.driver;

import com.wxcount.common.exception.InternalErrorException;
import java.util.List;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.CALLS_REAL_METHODS;
import static org.mockito.Mockito.mock;

class SlotOperationsTest {

  @Test
  void defaultReconcileWithoutInstanceFailsFastWithUnknownCategory() {
    SlotOperations operations = mock(SlotOperations.class, CALLS_REAL_METHODS);

    assertThatThrownBy(() -> operations.reconcile(null, List.of()))
        .isInstanceOf(InternalErrorException.class)
        .hasMessageContaining("<unknown>")
        .hasMessageContaining("does not support reconcile");
  }
}
