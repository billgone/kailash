/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.sdk.driver;

import com.wxcount.common.exception.SystemException;
import com.wxcount.kailash.sdk.dto.PoolAction;
import com.wxcount.kailash.sdk.dto.ShellRequest;
import com.wxcount.kailash.sdk.test.harness.InMemoryContractDriver;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class SlotDriverDefaultMethodTest {

  @Test
  void performsInlineSeedProvision_defaultFalse() {
    assertThat(new InMemoryContractDriver(true, true).performsInlineSeedProvision()).isFalse();
  }

  @Test
  void deprovisionPool_defaultRejectsRecycleAndDiscard() {
    InMemoryContractDriver driver = new InMemoryContractDriver(true, true);
    for (PoolAction action : new PoolAction[] {PoolAction.RECYCLE, PoolAction.DISCARD}) {
      ShellRequest request =
          new ShellRequest(
              "pool-1",
              null,
              null,
              null,
              null,
              null,
              null,
              null,
              action,
              "pool-1",
              1L,
              1L,
              action == PoolAction.RECYCLE ? "next_schema" : null,
              action == PoolAction.RECYCLE ? "next_role" : null,
              action == PoolAction.RECYCLE ? "secret" : null);
      assertThatThrownBy(() -> driver.deprovisionPool(request))
          .isInstanceOf(SystemException.class)
          .hasMessageContaining(action.name());
    }
  }
}
