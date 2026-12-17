/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.pg;

import com.wxcount.kailash.sdk.dto.GaugeFieldDoc;
import com.wxcount.kailash.sdk.dto.SeedPayload;
import com.wxcount.kailash.sdk.dto.SeedSpec;
import com.wxcount.kailash.sdk.dto.SlotSpec;
import java.util.List;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PgSpecModuleTest {

  private final PgSpecModule module = new PgSpecModule();

  @Test
  void slotSpecType_isPgSlotSpec() {
    assertEquals(PgSlotSpec.class, module.slotSpecType());
    assertTrue(SlotSpec.class.isAssignableFrom(module.slotSpecType()));
  }

  @Test
  void seedSpecType_isPgSeedSpec() {
    assertEquals(PgSeedSpec.class, module.seedSpecType());
    assertTrue(SeedSpec.class.isAssignableFrom(module.seedSpecType()));
  }

  @Test
  void description_nonBlank() {
    org.junit.jupiter.api.Assertions.assertFalse(module.description().isBlank());
  }

  @Test
  void usage_nonBlank() {
    org.junit.jupiter.api.Assertions.assertFalse(module.usage().isBlank());
  }

  @Test
  void usage_describesConnectionAndUrls() {
    String usage = module.usage();
    assertTrue(usage.contains("connection = structured fields"), usage);
    assertTrue(usage.contains("urls = ready-made connection strings"), usage);
    assertFalse(usage.contains("endpoint ="), usage);
  }

  @Test
  void usage_documentsSearchPathInjection() {
    String usage = module.usage();
    assertTrue(usage.contains("search_path"), usage);
    assertTrue(usage.contains("asyncpg"), usage);
  }

  @Test
  void module_toShellSpec_delegatesToTranslator() {
    PgSlotSpec spec = new PgSlotSpec("logs", new PgSeedSpec(List.of()), null);
    org.assertj.core.api.Assertions.assertThat(new PgSpecModule().toShellSpec(spec).suffix())
        .isEqualTo("logs");
  }

  @Test
  void module_toSeedPayload_delegatesToTranslator() {
    PgSlotSpec spec = new PgSlotSpec("logs", new PgSeedSpec(List.of()), null);

    org.assertj.core.api.Assertions.assertThat(new PgSpecModule().toSeedPayload(spec)).isNull();
  }

  @Test
  void module_toSeedPayload_twoArg_delegatesToTranslator() {
    PgSlotSpec persisted = new PgSlotSpec("logs", new PgSeedSpec(List.of()), null);

    org.assertj.core.api.Assertions.assertThat(
            new PgSpecModule().toSeedPayload(persisted, new PgSeedSpec(List.of())))
        .isNull();
  }

  @Test
  void payloadType_isPgSeedPayload() {

    assertEquals(PgSeedPayload.class, module.payloadType());
    assertTrue(SeedPayload.class.isAssignableFrom(module.payloadType()));
  }

  @Test
  void gaugeFields_documentsConnectionWatermarkKeys() {

    List<GaugeFieldDoc> fields = module.gaugeFields();
    assertEquals(2, fields.size());
    assertEquals("connections", fields.get(0).name());
    assertTrue(
        fields.get(0).description().contains("pg_stat_activity"), fields.get(0).description());
    assertEquals("connections_limit", fields.get(1).name());
    assertTrue(
        fields.get(1).description().contains("max_connections"), fields.get(1).description());
  }
}
