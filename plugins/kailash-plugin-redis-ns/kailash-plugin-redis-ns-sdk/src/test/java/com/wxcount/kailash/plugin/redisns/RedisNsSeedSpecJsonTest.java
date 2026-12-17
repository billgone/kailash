/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.redisns;

import com.wxcount.common.exception.BadRequestException;
import com.wxcount.kailash.sdk.dto.SeedSpec;
import java.util.List;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.ObjectMapper;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RedisNsSeedSpecJsonTest {

  private final ObjectMapper mapper =
      new ObjectMapper().rebuild().registerSubtypes(RedisNsSeedSpec.class).build();

  @Test
  void redisNsCategoryDispatchesToRedisNsSeedSpec() throws Exception {
    String json =
        """
        {"category":"redis-ns","entries":[{"key":"test:key","value":"dGVzdA==","ttlSeconds":60}]}
        """;
    SeedSpec spec = mapper.readValue(json, SeedSpec.class);
    assertInstanceOf(RedisNsSeedSpec.class, spec);
    assertEquals("redis-ns", spec.category());
    assertEquals(1, ((RedisNsSeedSpec) spec).entries().size());
    assertEquals("test:key", ((RedisNsSeedSpec) spec).entries().get(0).key());
  }

  @Test
  void nullEntriesDefaultsToEmpty() {
    RedisNsSeedSpec spec = new RedisNsSeedSpec(null);
    assertTrue(spec.entries().isEmpty());
    assertTrue(spec.isEmpty());
  }

  @Test
  void roundTrip_preservesTypeDiscriminator() throws Exception {
    RedisNsSeedSpec.SeedEntry entry = new RedisNsSeedSpec.SeedEntry("key", "value".getBytes(), 60L);
    RedisNsSeedSpec original = new RedisNsSeedSpec(List.of(entry));
    assertEquals(1, original.seedEntryCount());
    String json = mapper.writeValueAsString(original);
    SeedSpec roundTrip = mapper.readValue(json, SeedSpec.class);
    assertInstanceOf(RedisNsSeedSpec.class, roundTrip);
    assertEquals("redis-ns", roundTrip.category());
  }

  @Test
  void blankKeyOrNullValue_rejected() {
    assertThrows(
        BadRequestException.class, () -> new RedisNsSeedSpec.SeedEntry(null, "v".getBytes(), null));
    assertThrows(BadRequestException.class, () -> new RedisNsSeedSpec.SeedEntry("k", null, null));
  }
}
