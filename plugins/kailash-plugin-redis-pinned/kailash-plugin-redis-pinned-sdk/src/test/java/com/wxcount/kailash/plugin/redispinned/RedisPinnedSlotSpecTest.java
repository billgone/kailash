/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.redispinned;

import com.wxcount.kailash.sdk.dto.SlotSpec;
import java.util.List;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.ObjectMapper;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

class RedisPinnedSlotSpecTest {

  private final ObjectMapper mapper =
      new ObjectMapper()
          .rebuild()
          .registerSubtypes(RedisPinnedSlotSpec.class, RedisPinnedSeedSpec.class)
          .build();

  @Test
  void nullSeeds_shouldBeAllowed() {
    assertNull(new RedisPinnedSlotSpec(null).seed());
  }

  @Test
  void validSeeds_shouldStore() {
    assertNotNull(new RedisPinnedSlotSpec(new RedisPinnedSeedSpec(List.of())).seed());
  }

  @Test
  void category_shouldReturnRedisPinned() {
    assertEquals("redis-pinned", new RedisPinnedSlotSpec(null).category());
  }

  @Test
  void resourceName_isPinnedDbPlaceholder() {

    assertEquals("redis-pinned-db-slot-7", new RedisPinnedSlotSpec(null).resourceName("slot-7"));
  }

  @Test
  void deserialize_withSeeds() throws Exception {
    String json =
        """
            {
              "category":"redis-pinned",
              "seed":{"entries":[{"key":"test:key","value":"dGVzdA==","ttlSeconds":60}]}
            }
            """;
    SlotSpec spec = mapper.readValue(json, SlotSpec.class);
    assertInstanceOf(RedisPinnedSlotSpec.class, spec);
    RedisPinnedSlotSpec pinned = (RedisPinnedSlotSpec) spec;
    assertNotNull(pinned.seed());
    assertEquals(1, pinned.seed().entries().size());
    assertEquals("test:key", pinned.seed().entries().get(0).key());
  }

  @Test
  void deserialize_withoutSeeds() throws Exception {
    String json =
        """
            {
              "category":"redis-pinned"
            }
            """;
    SlotSpec spec = mapper.readValue(json, SlotSpec.class);
    assertInstanceOf(RedisPinnedSlotSpec.class, spec);
    assertNull(((RedisPinnedSlotSpec) spec).seed());
  }

  @Test
  void serialize_roundTripPreservesSeeds() throws Exception {
    RedisPinnedSeedSpec.SeedEntry entry =
        new RedisPinnedSeedSpec.SeedEntry("key", "value".getBytes(), 60L);
    RedisPinnedSlotSpec original = new RedisPinnedSlotSpec(new RedisPinnedSeedSpec(List.of(entry)));
    String json = mapper.writeValueAsString(original);
    RedisPinnedSlotSpec roundTrip = (RedisPinnedSlotSpec) mapper.readValue(json, SlotSpec.class);
    assertEquals("redis-pinned", roundTrip.category());
    assertNotNull(roundTrip.seed());
    assertEquals(1, roundTrip.seed().entries().size());
    assertEquals("key", roundTrip.seed().entries().get(0).key());
  }
}
