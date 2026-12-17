/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.redis;

import com.wxcount.kailash.sdk.dto.SeedPayload;
import com.wxcount.kailash.sdk.dto.SeedSpec;
import com.wxcount.kailash.sdk.dto.SlotSpec;
import java.util.List;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RedisSpecModuleTest {

  private final RedisSpecModule module = new RedisSpecModule();

  @Test
  void slotSpecType_isRedisSlotSpec() {
    assertEquals(RedisSlotSpec.class, module.slotSpecType());
    assertTrue(SlotSpec.class.isAssignableFrom(module.slotSpecType()));
  }

  @Test
  void seedSpecType_isRedisSeedSpec() {
    assertEquals(RedisSeedSpec.class, module.seedSpecType());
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
    RedisSlotSpec spec = new RedisSlotSpec(new RedisSeedSpec(List.of()));
    org.assertj.core.api.Assertions.assertThat(new RedisSpecModule().toShellSpec(spec).suffix())
        .isEqualTo(null);
  }

  @Test
  void module_toSeedPayload_delegatesToTranslator() {
    RedisSlotSpec spec = new RedisSlotSpec(new RedisSeedSpec(List.of()));

    org.assertj.core.api.Assertions.assertThat(new RedisSpecModule().toSeedPayload(spec)).isNull();
  }

  @Test
  void module_toSeedPayload_twoArg_delegatesToTranslator() {
    RedisSlotSpec persisted = new RedisSlotSpec(new RedisSeedSpec(List.of()));

    org.assertj.core.api.Assertions.assertThat(
            new RedisSpecModule().toSeedPayload(persisted, new RedisSeedSpec(List.of())))
        .isNull();
  }

  @Test
  void payloadType_isRedisSeedPayload() {

    assertEquals(RedisSeedPayload.class, module.payloadType());
    assertTrue(SeedPayload.class.isAssignableFrom(module.payloadType()));
  }

  @Test
  void resourceSlotCount_isProtocolFixedDbCount() {

    assertEquals(16, module.resourceSlotCount());
  }
}
