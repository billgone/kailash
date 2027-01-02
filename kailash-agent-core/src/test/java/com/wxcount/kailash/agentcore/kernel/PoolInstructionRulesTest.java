/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.agentcore.kernel;

import com.wxcount.common.exception.BadRequestException;
import com.wxcount.kailash.sdk.dto.SeedRequest;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PoolInstructionRulesTest {

  @Test
  void pooledProvisionRequiresBothGenerationAndAttempt() {
    assertThatThrownBy(() -> PoolInstructionRules.validate(seed(null, null)))
        .isInstanceOf(BadRequestException.class)
        .hasMessageContaining("required");
    assertThatThrownBy(() -> PoolInstructionRules.validate(seed(1L, null)))
        .isInstanceOf(BadRequestException.class)
        .hasMessageContaining("required");
    assertThatThrownBy(() -> PoolInstructionRules.validate(seed(null, 1L)))
        .isInstanceOf(BadRequestException.class)
        .hasMessageContaining("required");
    assertThatCode(() -> PoolInstructionRules.validate(seed(1L, 1L))).doesNotThrowAnyException();
  }

  private static SeedRequest seed(Long generation, Long attempt) {
    return new SeedRequest(
        "pool-1", "schema", null, null, null, null, "pool-1", generation, attempt);
  }
}
