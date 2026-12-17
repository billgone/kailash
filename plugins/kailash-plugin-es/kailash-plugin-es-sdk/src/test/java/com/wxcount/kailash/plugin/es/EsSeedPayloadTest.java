/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.es;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.ObjectMapper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class EsSeedPayloadTest {

  private static final ObjectMapper MAPPER = new ObjectMapper();

  @Test
  @DisplayName("null templates normalized to empty list; other components passed through")
  void nullTemplates_normalizedToEmptyList() {
    var indexConfig = MAPPER.readTree("{\"settings\":{}}");

    EsSeedPayload payload = new EsSeedPayload(indexConfig, null, null);

    assertThat(payload.indexConfig()).isEqualTo(indexConfig);
    assertThat(payload.seedDocs()).isNull();
    assertThat(payload.templates()).isEmpty();

    assertThat(payload.templates()).isNotNull();
  }

  @Test
  @DisplayName("non-null templates defensively copied and immutable")
  void nonNullTemplates_defensivelyCopiedAndImmutable() {
    List<EsTemplateDeclaration> mutable = new ArrayList<>();
    mutable.add(new EsTemplateDeclaration("kb", "{\"index_patterns\":[\"kg-*\"]}"));
    var indexConfig = MAPPER.readTree("{\"mappings\":{}}");
    List<Map<String, Object>> docs = List.of(Map.of("k", "v"));

    EsSeedPayload payload = new EsSeedPayload(indexConfig, docs, mutable);
    mutable.add(new EsTemplateDeclaration("late", "{\"index_patterns\":[\"kg-*\"]}"));

    assertThat(payload.templates()).containsExactly(mutable.get(0));
    assertThat(payload.indexConfig()).isEqualTo(indexConfig);
    assertThat(payload.seedDocs()).containsExactly(Map.of("k", "v"));
    assertThatThrownBy(() -> payload.templates().add(new EsTemplateDeclaration("x", "{}")))
        .isInstanceOf(UnsupportedOperationException.class);
  }

  @Test
  @DisplayName("empty templates list stays empty")
  void emptyTemplates_staysEmpty() {
    EsSeedPayload payload = new EsSeedPayload(null, List.of(), List.of());

    assertThat(payload.templates()).isEmpty();
  }
}
