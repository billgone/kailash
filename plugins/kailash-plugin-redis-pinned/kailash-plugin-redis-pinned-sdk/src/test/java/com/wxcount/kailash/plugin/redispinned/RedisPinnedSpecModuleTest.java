/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.redispinned;

import com.wxcount.kailash.sdk.dto.SeedPayload;
import com.wxcount.kailash.sdk.dto.SeedSpec;
import com.wxcount.kailash.sdk.dto.SlotSpec;
import java.util.List;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RedisPinnedSpecModuleTest {

  private final RedisPinnedSpecModule module = new RedisPinnedSpecModule();

  @Test
  void slotSpecType_isRedisPinnedSlotSpec() {
    assertEquals(RedisPinnedSlotSpec.class, module.slotSpecType());
    assertTrue(SlotSpec.class.isAssignableFrom(module.slotSpecType()));
  }

  @Test
  void resourceSlotCount_isSixteen() {
    assertThat(new RedisPinnedSpecModule().resourceSlotCount()).isEqualTo(16);
  }

  @Test
  void seedSpecType_isRedisPinnedSeedSpec() {
    assertEquals(RedisPinnedSeedSpec.class, module.seedSpecType());
    assertTrue(SeedSpec.class.isAssignableFrom(module.seedSpecType()));
  }

  @Test
  void payloadType_isRedisPinnedSeedPayload() {
    assertEquals(RedisPinnedSeedPayload.class, module.payloadType());
  }

  @Test
  void seedPayload_jsonRoundTrip_usesRedisPinnedDiscriminator() {
    JsonMapper mapper = JsonMapper.builder().registerSubtypes(module.payloadType()).build();
    RedisPinnedSeedPayload payload =
        new RedisPinnedSeedPayload(
            List.of(new RedisPinnedSeedSpec.SeedEntry("k", new byte[] {1}, null)));

    String json = mapper.writeValueAsString(payload);
    SeedPayload restored = mapper.readValue(json, SeedPayload.class);

    assertThat(json).contains("\"category\":\"redis-pinned\"");
    assertThat(restored).isInstanceOf(RedisPinnedSeedPayload.class);
  }

  @Test
  void description_nonBlank() {
    assertFalse(module.description().isBlank());
  }

  @Test
  void usage_nonBlank() {
    assertFalse(module.usage().isBlank());
  }

  @Test
  void toShellSpec_pinnedSpec_hasNoSuffixNoToggles() {
    RedisPinnedSlotSpec spec = new RedisPinnedSlotSpec(new RedisPinnedSeedSpec(List.of()));
    assertThat(module.toShellSpec(spec).suffix()).isNull();
    assertThat(module.toShellSpec(spec).createSchemaPrivilege()).isNull();
    assertThat(module.toShellSpec(spec).proxyPort()).isNull();
  }

  @Test
  void toSeedPayload_emptySeed_isNull() {
    assertThat(module.toSeedPayload(new RedisPinnedSlotSpec(new RedisPinnedSeedSpec(List.of()))))
        .isNull();
  }

  @Test
  void toSeedPayload_nonEmptySeed_carriesEntries() {
    RedisPinnedSeedSpec.SeedEntry entry =
        new RedisPinnedSeedSpec.SeedEntry("k", "v".getBytes(), null);
    SeedPayload payload =
        module.toSeedPayload(new RedisPinnedSlotSpec(new RedisPinnedSeedSpec(List.of(entry))));
    assertThat(payload).isInstanceOf(RedisPinnedSeedPayload.class);
    assertThat(((RedisPinnedSeedPayload) payload).entries()).hasSize(1);
  }

  @Test
  void toSeedPayload_twoArg_takesRequestBodyContent() {

    RedisPinnedSlotSpec persisted = new RedisPinnedSlotSpec(null);
    assertThat(module.toSeedPayload(persisted, new RedisPinnedSeedSpec(List.of()))).isNull();
  }
}
