/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.es;

import com.wxcount.kailash.plugin.es.driver.EsSnapshotBundle;
import com.wxcount.kailash.plugin.es.driver.EsSnapshotCodec;
import com.wxcount.kailash.plugin.es.driver.EsSnapshotDoc;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import tools.jackson.core.JacksonException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class EsSnapshotCodecTest {

  @Test
  void roundtrip_typical() {

    Map<String, Object> rich = new HashMap<>();
    rich.put("title", "titre-café");
    rich.put("chunk_index", 3);
    rich.put("flag", true);
    rich.put("missing", null);
    rich.put("tags", List.of("a", "b", "café"));
    rich.put("nested", Map.of("depth", 2, "score", -7));
    Map<String, Object> plain = Map.of("content", "hello", "chunk_index", 0);

    tools.jackson.databind.JsonNode indexConfig =
        new tools.jackson.databind.ObjectMapper()
            .readTree("{\"settings\":{\"number_of_shards\":1},\"mappings\":{}}");
    EsSnapshotBundle bundle =
        new EsSnapshotBundle(
            "slot-1",
            indexConfig,
            List.of(new EsSnapshotDoc("doc-1", rich), new EsSnapshotDoc("doc-2", plain)));

    EsSnapshotBundle back = EsSnapshotCodec.decode(EsSnapshotCodec.encode(bundle));

    assertThat(back).isEqualTo(bundle);
    assertThat(back.slotId()).isEqualTo("slot-1");
    assertThat(back.indexConfig()).isEqualTo(indexConfig);
    assertThat(back.docs()).hasSize(2);
    assertThat(back.docs().get(0).id()).isEqualTo("doc-1");
    assertThat(back.docs().get(0).source())
        .containsEntry("title", "titre-café")
        .containsEntry("chunk_index", 3)
        .containsEntry("flag", true)
        .containsEntry("missing", null)
        .containsEntry("tags", List.of("a", "b", "café"))
        .containsEntry("nested", Map.of("depth", 2, "score", -7));
    assertThat(back.docs().get(1).id()).isEqualTo("doc-2");
    assertThat(back.docs().get(1).source()).isEqualTo(plain);
  }

  @Test
  void roundtrip_zeroDocs() {
    EsSnapshotBundle bundle = new EsSnapshotBundle("slot-2", null, List.of());
    EsSnapshotBundle back = EsSnapshotCodec.decode(EsSnapshotCodec.encode(bundle));
    assertThat(back).isEqualTo(bundle);
    assertThat(back.indexConfig()).isNull();
    assertThat(back.docs()).isNotNull().isEmpty();
  }

  @Test
  void roundtrip_emptySourceMap() {
    EsSnapshotBundle bundle =
        new EsSnapshotBundle("slot-3", null, List.of(new EsSnapshotDoc("doc-empty", Map.of())));
    EsSnapshotBundle back = EsSnapshotCodec.decode(EsSnapshotCodec.encode(bundle));
    assertThat(back.docs()).hasSize(1);
    assertThat(back.docs().get(0).id()).isEqualTo("doc-empty");
    assertThat(back.docs().get(0).source()).isNotNull().isEmpty();
  }

  @Test
  void decode_garbagePayload_failFast() {
    assertThatThrownBy(() -> EsSnapshotCodec.decode(new byte[] {1, 2, 3}))
        .isInstanceOf(JacksonException.class);
  }
}
