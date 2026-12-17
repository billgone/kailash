/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.es;

import com.wxcount.common.exception.BadRequestException;
import com.wxcount.kailash.sdk.dto.SlotSpec;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;

class EsSlotSpecJsonTest {

  private final ObjectMapper mapper =
      new ObjectMapper().rebuild().registerSubtypes(EsSlotSpec.class, EsSeedSpec.class).build();

  @Test
  void deserialize_indexConfigAsJsonNode() throws Exception {
    String json =
        """
        {
          "category":"elasticsearch",
          "indexSuffix":"tenant_demo_knowledge",
          "indexConfig":{"settings":{"number_of_shards":3},"mappings":{"properties":{"content":{"type":"keyword"}}}},
          "seed":{"seedDocs":[{"content":"hello"}]}
        }
        """;
    SlotSpec spec = mapper.readValue(json, SlotSpec.class);
    assertInstanceOf(EsSlotSpec.class, spec);
    EsSlotSpec es = (EsSlotSpec) spec;
    assertEquals("tenant_demo_knowledge", es.indexSuffix());
    JsonNode cfg = es.indexConfig();
    assertNotNull(cfg);
    assertEquals(3, cfg.get("settings").get("number_of_shards").asInt());
    assertEquals(
        "keyword", cfg.get("mappings").get("properties").get("content").get("type").asText());
  }

  @Test
  void deserialize_seedNestedAsEsSeedSpec_noCategory_form() throws Exception {

    String json =
        """
        {
          "category":"elasticsearch",
          "indexSuffix":"tenant_demo_kb",
          "indexConfig":{},
          "seed":{"seedDocs":[{"content":"a"},{"content":"b"}]}
        }
        """;
    EsSlotSpec es = (EsSlotSpec) mapper.readValue(json, SlotSpec.class);
    assertNotNull(es.seed());
    assertEquals(2, es.seed().seedDocs().size());
    assertEquals("a", es.seed().seedDocs().get(0).get("content"));
  }

  @Test
  void deserialize_seedNestedAsEsSeedSpec_withCategory_form() throws Exception {

    String json =
        """
        {
          "category":"elasticsearch",
          "indexSuffix":"tenant_demo_kb",
          "indexConfig":{},
          "seed":{"category":"elasticsearch","seedDocs":[{"content":"c"}]}
        }
        """;
    EsSlotSpec es = (EsSlotSpec) mapper.readValue(json, SlotSpec.class);
    assertNotNull(es.seed());
    assertEquals(1, es.seed().seedDocs().size());
    assertEquals("c", es.seed().seedDocs().get(0).get("content"));
  }

  @Test
  void deserialize_nullSeedDefaultsToEmpty() throws Exception {
    String json =
        """
        {
          "category":"elasticsearch",
          "indexSuffix":"tenant_demo_kb",
          "indexConfig":{}
        }
        """;
    EsSlotSpec es = (EsSlotSpec) mapper.readValue(json, SlotSpec.class);
    assertEquals(List.of(), es.seed().seedDocs());
  }

  @Test
  void serialize_roundTripPreservesIndexConfigAndSeed() throws Exception {
    EsSeedSpec seed = new EsSeedSpec(List.of(Map.of("k", "v")));
    EsSlotSpec original =
        new EsSlotSpec(
            "tenant_demo_kb", mapper.readTree("{\"settings\":{\"number_of_shards\":2}}"), seed);
    String json = mapper.writeValueAsString(original);
    EsSlotSpec roundTrip = (EsSlotSpec) mapper.readValue(json, SlotSpec.class);
    assertEquals("tenant_demo_kb", roundTrip.indexSuffix());
    assertEquals(2, roundTrip.indexConfig().get("settings").get("number_of_shards").asInt());
    assertEquals(1, roundTrip.seed().seedDocs().size());
  }

  @Test
  void categoryIsElasticsearch() {
    EsSlotSpec spec = new EsSlotSpec("idx", mapper.createObjectNode(), new EsSeedSpec(List.of()));
    assertEquals("elasticsearch", spec.category());
  }

  @Test
  void serialize_roundTripPreservesTemplates() throws Exception {
    EsSlotSpec original =
        new EsSlotSpec(
            "tenant_kb",
            null,
            null,
            List.of(
                new EsTemplateDeclaration(
                    "kb",
                    "{\"index_patterns\":[\"kg-*\"],\"template\":{\"settings\":{\"number_of_shards\":1}}}")));
    String json = mapper.writeValueAsString(original);
    assertThat(json).contains("\"templates\":[{\"name\":\"kb\",\"body\":");
    EsSlotSpec roundTrip = (EsSlotSpec) mapper.readValue(json, SlotSpec.class);
    assertEquals(1, roundTrip.templates().size());
    assertEquals("kb", roundTrip.templates().get(0).name());
    assertEquals(
        "{\"index_patterns\":[\"kg-*\"],\"template\":{\"settings\":{\"number_of_shards\":1}}}",
        roundTrip.templates().get(0).body());
  }

  @Test
  void threeArgConstructor_templatesDefaultToNull() throws Exception {
    EsSlotSpec original = new EsSlotSpec("tenant_kb", null, null);
    assertThat(original.templates()).isNull();
    String json =
        """
        {"category":"elasticsearch","indexSuffix":"tenant_kb","indexConfig":{}}
        """;
    EsSlotSpec deserialized = (EsSlotSpec) mapper.readValue(json, SlotSpec.class);
    assertThat(deserialized.templates()).isNull();
  }

  @Test
  void json_templatesExplicitNull_normalizesToJavaNull_nullElementRejected() {
    String explicitNull =
        """
        {"category":"elasticsearch","indexSuffix":"tenant_kb","indexConfig":{},"templates":null}
        """;
    assertThat(((EsSlotSpec) mapper.readValue(explicitNull, SlotSpec.class)).templates()).isNull();

    assertThatThrownBy(
            () ->
                new EsSlotSpec(
                    "tenant_kb", null, null, Arrays.asList((EsTemplateDeclaration) null)))
        .isInstanceOf(BadRequestException.class)
        .hasMessageContaining("null elements");
  }

  @Test
  void json_explicitNullIndexConfigNormalizesToJavaNull() throws Exception {

    String explicitNull =
        """
        {"category":"elasticsearch","indexSuffix":"tenant_kb","indexConfig":null}
        """;
    assertThat(((EsSlotSpec) mapper.readValue(explicitNull, SlotSpec.class)).indexConfig())
        .isNull();

    String absent =
        """
        {"category":"elasticsearch","indexSuffix":"tenant_kb"}
        """;
    assertThat(((EsSlotSpec) mapper.readValue(absent, SlotSpec.class)).indexConfig()).isNull();

    EsSlotSpec roundTrip =
        (EsSlotSpec)
            mapper.readValue(
                mapper.writeValueAsString(new EsSlotSpec("tenant_kb", null, null)), SlotSpec.class);
    assertThat(roundTrip.indexConfig()).isNull();

    String emptyObject =
        """
        {"category":"elasticsearch","indexSuffix":"tenant_kb","indexConfig":{}}
        """;
    assertThat(((EsSlotSpec) mapper.readValue(emptyObject, SlotSpec.class)).indexConfig())
        .isNotNull();
  }

  @Test
  void json_nullSuffixRoundTripPreservesNull() throws Exception {
    String json =
        """
        {"category":"elasticsearch","indexConfig":{}}
        """;
    EsSlotSpec deserialized = (EsSlotSpec) mapper.readValue(json, SlotSpec.class);
    assertThat(deserialized.indexSuffix()).isNull();

    EsSlotSpec roundTrip =
        (EsSlotSpec)
            mapper.readValue(
                mapper.writeValueAsString(new EsSlotSpec(null, null, null)), SlotSpec.class);
    assertThat(roundTrip.indexSuffix()).isNull();
  }
}
