/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.redis;

import com.wxcount.kailash.sdk.dto.SlotSpec;
import java.util.List;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.ObjectMapper;

import static org.junit.jupiter.api.Assertions.*;

class RedisSlotSpecTest {

  private final ObjectMapper mapper =
      new ObjectMapper()
          .rebuild()
          .registerSubtypes(RedisSlotSpec.class, RedisSeedSpec.class)
          .build();

  @Test
  void nullSeeds_shouldBeAllowed() {
    RedisSlotSpec spec = new RedisSlotSpec(null);
    assertNull(spec.seed());
  }

  @Test
  void validSeeds_shouldStore() {
    RedisSeedSpec seeds = new RedisSeedSpec(List.of());
    RedisSlotSpec spec = new RedisSlotSpec(seeds);
    assertNotNull(spec.seed());
  }

  @Test
  void category_shouldReturnRedis() {
    RedisSlotSpec spec = new RedisSlotSpec(null);
    assertEquals("redis", spec.category());
  }

  @Test
  void resourceName_isDbIndexPlaceholder() {

    RedisSlotSpec spec = new RedisSlotSpec(null);
    assertEquals("redis-db-slot-7", spec.resourceName("slot-7"));
  }

  @Test
  void deserialize_withSeeds() throws Exception {
    String json =
        """
            {
              "category":"redis",
              "seed":{"entries":[{"key":"test:key","value":"dGVzdA==","ttlSeconds":60}]}
            }
            """;
    SlotSpec spec = mapper.readValue(json, SlotSpec.class);
    assertInstanceOf(RedisSlotSpec.class, spec);
    RedisSlotSpec redis = (RedisSlotSpec) spec;
    assertNotNull(redis.seed());
    assertEquals(1, redis.seed().entries().size());
    assertEquals("test:key", redis.seed().entries().get(0).key());
  }

  @Test
  void deserialize_withoutSeeds() throws Exception {
    String json =
        """
            {
              "category":"redis"
            }
            """;
    SlotSpec spec = mapper.readValue(json, SlotSpec.class);
    assertInstanceOf(RedisSlotSpec.class, spec);
    RedisSlotSpec redis = (RedisSlotSpec) spec;
    assertNull(redis.seed());
  }

  @Test
  void serialize_roundTripPreservesSeeds() throws Exception {
    RedisSeedSpec.SeedEntry entry = new RedisSeedSpec.SeedEntry("key", "value".getBytes(), 60L);
    RedisSeedSpec seeds = new RedisSeedSpec(List.of(entry));
    RedisSlotSpec original = new RedisSlotSpec(seeds);
    String json = mapper.writeValueAsString(original);
    RedisSlotSpec roundTrip = (RedisSlotSpec) mapper.readValue(json, SlotSpec.class);
    assertEquals("redis", roundTrip.category());
    assertNotNull(roundTrip.seed());
    assertEquals(1, roundTrip.seed().entries().size());
    assertEquals("key", roundTrip.seed().entries().get(0).key());
  }
}
