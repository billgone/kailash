/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.sdk.dto;

import com.fasterxml.jackson.annotation.JsonTypeName;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

import static org.assertj.core.api.Assertions.assertThat;

class PoolSpecJsonTest {

  @JsonTypeName("pool-json-test")
  public static class TestSlotSpec extends SlotSpec {
    @Override
    public String category() {
      return "pool-json-test";
    }

    @Override
    public String resourceName(String slotId) {
      return slotId;
    }
  }

  private final JsonMapper mapper =
      JsonMapper.builder().registerSubtypes(TestSlotSpec.class).build();

  @Test
  void slotSpecPoolPreservesAllTriStateCombinations() throws Exception {
    TestSlotSpec spec = new TestSlotSpec();
    spec.setPool(new PoolSpec(true, null));
    spec.setTimeoutSeconds(60);
    spec.setCallerApp("it");
    spec.setCallerRun("run-1");

    String json = mapper.writeValueAsString(spec);
    TestSlotSpec restored = mapper.readValue(json, TestSlotSpec.class);
    assertThat(restored.pool()).isEqualTo(new PoolSpec(true, null));

    spec.setPool(new PoolSpec(false, true));
    restored = mapper.readValue(mapper.writeValueAsString(spec), TestSlotSpec.class);
    assertThat(restored.pool()).isEqualTo(new PoolSpec(false, true));

    spec.setPool(null);
    restored = mapper.readValue(mapper.writeValueAsString(spec), TestSlotSpec.class);
    assertThat(restored.pool()).isNull();
  }

  @Test
  void missingPoolDeserializesAsNull() throws Exception {
    TestSlotSpec spec =
        mapper.readValue(
            "{\"category\":\"pool-json-test\",\"timeoutSeconds\":60,\"callerApp\":\"it\",\"callerRun\":\"run-1\"}",
            TestSlotSpec.class);
    assertThat(spec.pool()).isNull();
  }
}
