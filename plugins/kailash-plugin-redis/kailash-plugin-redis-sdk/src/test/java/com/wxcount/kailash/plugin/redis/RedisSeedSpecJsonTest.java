/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.redis;

import com.wxcount.kailash.sdk.dto.SeedSpec;
import java.util.List;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.ObjectMapper;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RedisSeedSpecJsonTest {

  private final ObjectMapper mapper =
      new ObjectMapper().rebuild().registerSubtypes(RedisSeedSpec.class).build();

  @Test
  void redisCategoryDispatchesToRedisSeedSpec() throws Exception {
    String json =
        """
        {"category":"redis","entries":[{"key":"test:key","value":"dGVzdA==","ttlSeconds":60}]}
        """;
    SeedSpec spec = mapper.readValue(json, SeedSpec.class);
    assertInstanceOf(RedisSeedSpec.class, spec);
    assertEquals("redis", spec.category());
    assertEquals(1, ((RedisSeedSpec) spec).entries().size());
    assertEquals("test:key", ((RedisSeedSpec) spec).entries().get(0).key());
  }

  @Test
  void redisSeedSpec_nullEntriesDefaultsToEmpty() {
    RedisSeedSpec spec = new RedisSeedSpec(null);
    assertTrue(spec.entries().isEmpty());
  }

  @Test
  void redisRoundTrip_preservesTypeDiscriminator() throws Exception {
    RedisSeedSpec.SeedEntry entry = new RedisSeedSpec.SeedEntry("key", "value".getBytes(), 60L);
    RedisSeedSpec original = new RedisSeedSpec(List.of(entry));
    String json = mapper.writeValueAsString(original);
    SeedSpec roundTrip = mapper.readValue(json, SeedSpec.class);
    assertInstanceOf(RedisSeedSpec.class, roundTrip);
    assertEquals("redis", roundTrip.category());
  }
}
