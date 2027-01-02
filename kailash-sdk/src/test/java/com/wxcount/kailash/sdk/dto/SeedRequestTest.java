/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.sdk.dto;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class SeedRequestTest {

  @Test
  void logContextConstructor_carriesIdsAndLegacyConstructorDefaultsThemToNull() {
    SeedRequest request =
        new SeedRequest(
            "slot-1", "res", null, null, null, null, "pool-1", 1L, 2L, "req-1", "op-1", "agent-1");
    SeedRequest legacy = new SeedRequest("slot-1", "res", null, null, null);

    assertThat(request.requestId()).isEqualTo("req-1");
    assertThat(request.operationId()).isEqualTo("op-1");
    assertThat(request.agentId()).isEqualTo("agent-1");
    assertThat(legacy.requestId()).isNull();
    assertThat(legacy.operationId()).isNull();
    assertThat(legacy.agentId()).isNull();
  }
}
