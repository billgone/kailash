/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.es;

import com.wxcount.kailash.sdk.dto.AcquireRequest;
import com.wxcount.kailash.sdk.dto.SlotSpec;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.ObjectMapper;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;

class EsSlotSpecAcquireRequestTest {

  private final ObjectMapper mapper =
      new ObjectMapper().rebuild().registerSubtypes(EsSlotSpec.class, EsSeedSpec.class).build();

  @Test
  void acquireRequest_recordComponents() {
    EsSlotSpec spec =
        new EsSlotSpec(
            "tenant_demo_knowledge", mapper.createObjectNode(), new EsSeedSpec(List.of()));
    AcquireRequest req = new AcquireRequest(spec);
    assertInstanceOf(EsSlotSpec.class, req.spec());
  }

  @Test
  void esSlotSpec_categoryIsElasticsearch() {
    EsSlotSpec spec =
        new EsSlotSpec(
            "tenant_demo_knowledge",
            mapper.createObjectNode(),
            new EsSeedSpec(List.of(Map.of("content", "hello"))));
    assertEquals("elasticsearch", spec.category());
    assertEquals("tenant_demo_knowledge", spec.indexSuffix());
    assertEquals(1, spec.seed().seedDocs().size());
  }

  @Test
  void slotSpec_oneOfDeserialization() throws Exception {

    String json =
        """
        {"category":"elasticsearch","indexSuffix":"tenant_demo_knowledge","indexConfig":{}}
        """;
    SlotSpec spec = mapper.readValue(json, SlotSpec.class);
    assertInstanceOf(EsSlotSpec.class, spec);
    assertEquals("tenant_demo_knowledge", ((EsSlotSpec) spec).indexSuffix());
    assertEquals("elasticsearch", spec.category());
  }

  @Test
  void slotSpec_oneOfSerializationRoundTrip() throws Exception {
    EsSlotSpec original =
        new EsSlotSpec(
            "tenant_demo_knowledge",
            mapper.readTree("{\"settings\":{\"number_of_shards\":1}}"),
            new EsSeedSpec(List.of(Map.of("k", "v"))));
    String json = mapper.writeValueAsString(original);
    SlotSpec roundTrip = mapper.readValue(json, SlotSpec.class);
    assertInstanceOf(EsSlotSpec.class, roundTrip);
    assertEquals("tenant_demo_knowledge", ((EsSlotSpec) roundTrip).indexSuffix());
    assertEquals(1, ((EsSlotSpec) roundTrip).seed().seedDocs().size());
  }
}
