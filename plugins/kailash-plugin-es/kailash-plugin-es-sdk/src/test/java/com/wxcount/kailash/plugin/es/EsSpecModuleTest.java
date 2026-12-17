/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.es;

import com.wxcount.kailash.sdk.dto.SlotSpec;
import java.util.List;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class EsSpecModuleTest {

  private final EsSpecModule module = new EsSpecModule();

  @Test
  void slotSpecType_isEsSlotSpec() {
    assertThat(module.slotSpecType()).isEqualTo(EsSlotSpec.class);
    assertThat(SlotSpec.class.isAssignableFrom(module.slotSpecType())).isTrue();
  }

  @Test
  void seedSpecType_isEsSeedSpec() {
    assertThat(module.seedSpecType()).isEqualTo(EsSeedSpec.class);
  }

  @Test
  void description_nonBlank() {
    assertThat(module.description()).isNotBlank();
    assertThat(module.description()).contains("Elasticsearch");
  }

  @Test
  void usage_nonBlank() {
    assertThat(module.usage()).isNotBlank();
  }

  @Test
  void module_toShellSpec_delegatesToTranslator() {
    EsSlotSpec spec = new EsSlotSpec("logs", null, new EsSeedSpec(List.of()), null);
    org.assertj.core.api.Assertions.assertThat(new EsSpecModule().toShellSpec(spec).suffix())
        .isEqualTo("logs");
  }

  @Test
  void module_toSeedPayload_delegatesToTranslator() {
    var config = new tools.jackson.databind.ObjectMapper().readTree("{\"mappings\":{}}");
    EsSlotSpec spec = new EsSlotSpec("logs", config, new EsSeedSpec(List.of()), null);
    org.assertj.core.api.Assertions.assertThat(new EsSpecModule().toSeedPayload(spec))
        .isInstanceOf(EsSeedPayload.class);
  }

  @Test
  void module_toSeedPayload_twoArg_delegatesToTranslator() {
    EsSlotSpec persisted = new EsSlotSpec("logs", null, new EsSeedSpec(List.of()), null);

    org.assertj.core.api.Assertions.assertThat(
            new EsSpecModule().toSeedPayload(persisted, new EsSeedSpec(List.of())))
        .isNull();
  }

  @Test
  void payloadType_isEsSeedPayload() {

    org.assertj.core.api.Assertions.assertThat(module.payloadType()).isEqualTo(EsSeedPayload.class);
    org.assertj.core.api.Assertions.assertThat(
            com.wxcount.kailash.sdk.dto.SeedPayload.class.isAssignableFrom(module.payloadType()))
        .isTrue();
  }
}
