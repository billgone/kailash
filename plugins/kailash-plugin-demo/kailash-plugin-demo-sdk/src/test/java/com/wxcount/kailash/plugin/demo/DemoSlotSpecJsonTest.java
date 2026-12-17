/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.demo;

import com.wxcount.kailash.sdk.dto.SlotSpec;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.ObjectMapper;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DemoSlotSpecJsonTest {

  private final ObjectMapper mapper =
      new ObjectMapper().rebuild().registerSubtypes(DemoSlotSpec.class, DemoSeedSpec.class).build();

  @Test
  @DisplayName("seed without category discriminator still deserializes (defaultImpl=DemoSeedSpec)")
  void deserialize_seedWithoutCategory_fallsBackToDemoSeedSpec() throws Exception {
    String json =
        """
            {
              "category":"demo",
              "label":"x",
              "seed":{"entries":["a","b"]}
            }
            """;
    SlotSpec spec = mapper.readValue(json, SlotSpec.class);
    assertInstanceOf(DemoSlotSpec.class, spec);
    DemoSlotSpec demo = (DemoSlotSpec) spec;
    assertEquals(List.of("a", "b"), demo.seed().entries());
  }

  @Test
  @DisplayName(
      "round-trip: serialization writes the discriminator, deserialization restores entries")
  void serialize_roundTripPreservesSeed() throws Exception {
    DemoSlotSpec original = new DemoSlotSpec("x", new DemoSeedSpec(List.of("a")));
    String json = mapper.writeValueAsString(original);
    assertTrue(
        json.contains("\"category\":\"demo\""),
        "spec-level discriminator should be written: " + json);
    DemoSlotSpec roundTrip = (DemoSlotSpec) mapper.readValue(json, SlotSpec.class);
    assertEquals("demo", roundTrip.category());
    assertEquals(List.of("a"), roundTrip.seed().entries());
  }
}
