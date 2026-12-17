/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.minio;

import com.wxcount.kailash.sdk.dto.SeedPayload;
import com.wxcount.kailash.sdk.dto.SeedSpec;
import com.wxcount.kailash.sdk.dto.SlotSpec;
import java.util.List;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class MinioSpecModuleTest {

  private final MinioSpecModule module = new MinioSpecModule();

  @Test
  void slotSpecType_isMinioSlotSpec() {
    assertThat(module.slotSpecType()).isEqualTo(MinioSlotSpec.class);
    assertThat(SlotSpec.class.isAssignableFrom(module.slotSpecType())).isTrue();
  }

  @Test
  void seedSpecType_isMinioSeedSpec() {
    assertThat(module.seedSpecType()).isEqualTo(MinioSeedSpec.class);
    assertThat(SeedSpec.class.isAssignableFrom(module.seedSpecType())).isTrue();
  }

  @Test
  void requiresBareHttpEndpoint_isTrue() {
    assertThat(module.requiresBareHttpEndpoint()).isTrue();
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
    MinioSlotSpec spec = new MinioSlotSpec("logs-bucket", new MinioSeedSpec(List.of()));
    org.assertj.core.api.Assertions.assertThat(new MinioSpecModule().toShellSpec(spec).suffix())
        .isEqualTo("logs-bucket");
  }

  @Test
  void module_toSeedPayload_delegatesToTranslator() {
    MinioSlotSpec spec = new MinioSlotSpec("logs-bucket", new MinioSeedSpec(List.of()));

    org.assertj.core.api.Assertions.assertThat(new MinioSpecModule().toSeedPayload(spec)).isNull();
  }

  @Test
  void module_toSeedPayload_twoArg_delegatesToTranslator() {
    MinioSlotSpec persisted = new MinioSlotSpec("logs-bucket", new MinioSeedSpec(List.of()));

    org.assertj.core.api.Assertions.assertThat(
            new MinioSpecModule().toSeedPayload(persisted, new MinioSeedSpec(List.of())))
        .isNull();
  }

  @Test
  void payloadType_isMinioSeedPayload() {

    assertThat(module.payloadType()).isEqualTo(MinioSeedPayload.class);
    assertThat(SeedPayload.class.isAssignableFrom(module.payloadType())).isTrue();
  }
}
