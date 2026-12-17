/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.es;

import com.wxcount.kailash.sdk.dto.SeedSpec;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.ObjectMapper;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;

class EsSeedSpecJsonTest {

  private final ObjectMapper mapper =
      new ObjectMapper().rebuild().registerSubtypes(EsSeedSpec.class).build();

  @Test
  void elasticsearchCategoryDispatchesToEsSeedSpec() throws Exception {
    String json =
        """
        {"category":"elasticsearch","seedDocs":[{"content":"hello"}]}
        """;
    SeedSpec spec = mapper.readValue(json, SeedSpec.class);
    assertInstanceOf(EsSeedSpec.class, spec);
    assertEquals("elasticsearch", spec.category());
    assertEquals(1, ((EsSeedSpec) spec).seedDocs().size());
  }

  @Test
  void esSeedSpec_nullSeedDocsDefaultsToEmpty() {
    EsSeedSpec spec = new EsSeedSpec(null);
    assertEquals(List.of(), spec.seedDocs());
  }

  @Test
  void roundTrip_preservesTypeDiscriminator() throws Exception {
    EsSeedSpec original = new EsSeedSpec(List.of(Map.of("k", "v")));
    assertEquals(1, original.seedEntryCount());
    String json = mapper.writeValueAsString(original);
    SeedSpec roundTrip = mapper.readValue(json, SeedSpec.class);
    assertInstanceOf(EsSeedSpec.class, roundTrip);
    assertEquals("elasticsearch", roundTrip.category());
  }
}
