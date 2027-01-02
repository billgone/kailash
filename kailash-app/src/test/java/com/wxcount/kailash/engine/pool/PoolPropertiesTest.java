/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.pool;

import com.wxcount.common.exception.InternalErrorException;
import java.time.Duration;
import java.util.List;
import java.util.function.Consumer;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PoolPropertiesTest {

  @Test
  void claimLeaseIsDerivedFromRecycleTimeout() {
    PoolProperties properties = new PoolProperties();
    assertThat(properties.getWorker().getClaimLease()).isEqualTo(Duration.ofSeconds(660));

    properties.getOperationTimeouts().setPoolRecycle(Duration.ofSeconds(900));
    assertThat(properties.getWorker().getClaimLease()).isEqualTo(Duration.ofSeconds(960));
    assertThatCode(properties::validate).doesNotThrowAnyException();
  }

  @Test
  void validateRejectsNonPositiveRecycleTimeout() {
    PoolProperties properties = new PoolProperties();
    properties.getOperationTimeouts().setPoolRecycle(Duration.ZERO);

    assertThatThrownBy(properties::validate)
        .isInstanceOf(InternalErrorException.class)
        .hasMessageContaining("kailash.pool.operation-timeouts.pool-recycle");
  }

  @Test
  void validateRejectsInvalidWorkerAndWarningDurations() {
    List<Consumer<PoolProperties>> invalid =
        List.of(
            properties -> properties.getWorker().setParallelism(0),
            properties -> properties.getWorker().setScanInterval(Duration.ZERO),
            properties -> properties.getWorker().setBackoffMax(Duration.ofSeconds(-1)),
            properties -> properties.setUnrecoverableAfter(Duration.ZERO),
            properties -> properties.setOldestWaitWarn(Duration.ofSeconds(-1)));
    for (Consumer<PoolProperties> configure : invalid) {
      PoolProperties properties = new PoolProperties();
      configure.accept(properties);
      assertThatThrownBy(properties::validate).isInstanceOf(InternalErrorException.class);
    }
  }
}
