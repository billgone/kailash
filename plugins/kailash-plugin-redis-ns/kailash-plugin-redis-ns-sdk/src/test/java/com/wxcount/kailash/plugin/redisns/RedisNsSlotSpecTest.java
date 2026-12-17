/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.redisns;

import com.wxcount.kailash.sdk.dto.SlotSpec;
import java.util.List;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.ObjectMapper;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

class RedisNsSlotSpecTest {

  private final ObjectMapper mapper =
      new ObjectMapper()
          .rebuild()
          .registerSubtypes(RedisNsSlotSpec.class, RedisNsSeedSpec.class)
          .build();

  @Test
  void nullSeeds_shouldBeAllowed() {
    RedisNsSlotSpec spec = new RedisNsSlotSpec(null);
    assertNull(spec.seed());
  }

  @Test
  void validSeeds_shouldStore() {
    RedisNsSeedSpec seeds = new RedisNsSeedSpec(List.of());
    RedisNsSlotSpec spec = new RedisNsSlotSpec(seeds);
    assertNotNull(spec.seed());
  }

  @Test
  void category_shouldReturnRedisNs() {
    RedisNsSlotSpec spec = new RedisNsSlotSpec(null);
    assertEquals("redis-ns", spec.category());
  }

  @Test
  void resourceName_isSlotIdItself() {
    RedisNsSlotSpec spec = new RedisNsSlotSpec(null);
    assertEquals("slot-7", spec.resourceName("slot-7"));
  }

  @Test
  void deserialize_withSeeds() throws Exception {
    String json =
        """
            {
              "category":"redis-ns",
              "seed":{"entries":[{"key":"test:key","value":"dGVzdA==","ttlSeconds":60}]}
            }
            """;
    SlotSpec spec = mapper.readValue(json, SlotSpec.class);
    assertInstanceOf(RedisNsSlotSpec.class, spec);
    RedisNsSlotSpec redisNs = (RedisNsSlotSpec) spec;
    assertNotNull(redisNs.seed());
    assertEquals(1, redisNs.seed().entries().size());
    assertEquals("test:key", redisNs.seed().entries().get(0).key());
  }

  @Test
  void deserialize_withoutSeeds() throws Exception {
    String json =
        """
            {
              "category":"redis-ns"
            }
            """;
    SlotSpec spec = mapper.readValue(json, SlotSpec.class);
    assertInstanceOf(RedisNsSlotSpec.class, spec);
    assertNull(((RedisNsSlotSpec) spec).seed());
  }
}
