/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.mysql;

import com.wxcount.kailash.sdk.dto.SeedPayload;
import com.wxcount.kailash.sdk.dto.SeedSpec;
import com.wxcount.kailash.sdk.dto.SlotSpec;
import java.util.List;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MysqlSpecModuleTest {

  private final MysqlSpecModule module = new MysqlSpecModule();

  @Test
  void slotSpecType_isMysqlSlotSpec() {
    assertEquals(MysqlSlotSpec.class, module.slotSpecType());
    assertTrue(SlotSpec.class.isAssignableFrom(module.slotSpecType()));
  }

  @Test
  void seedSpecType_isMysqlSeedSpec() {
    assertEquals(MysqlSeedSpec.class, module.seedSpecType());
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
  void module_toShellSpec_delegatesToTranslator() {
    MysqlSlotSpec spec = new MysqlSlotSpec("logsdb", new MysqlSeedSpec(List.of()), null);
    org.assertj.core.api.Assertions.assertThat(new MysqlSpecModule().toShellSpec(spec).suffix())
        .isEqualTo("logsdb");
  }

  @Test
  void module_toSeedPayload_delegatesToTranslator() {
    MysqlSlotSpec spec = new MysqlSlotSpec("logsdb", new MysqlSeedSpec(List.of()), null);

    org.assertj.core.api.Assertions.assertThat(new MysqlSpecModule().toSeedPayload(spec)).isNull();
  }

  @Test
  void module_toSeedPayload_twoArg_delegatesToTranslator() {
    MysqlSlotSpec persisted = new MysqlSlotSpec("logsdb", new MysqlSeedSpec(List.of()), null);

    org.assertj.core.api.Assertions.assertThat(
            new MysqlSpecModule().toSeedPayload(persisted, new MysqlSeedSpec(List.of())))
        .isNull();
  }

  @Test
  void payloadType_isMysqlSeedPayload() {

    assertEquals(MysqlSeedPayload.class, module.payloadType());
    assertTrue(SeedPayload.class.isAssignableFrom(module.payloadType()));
  }
}
