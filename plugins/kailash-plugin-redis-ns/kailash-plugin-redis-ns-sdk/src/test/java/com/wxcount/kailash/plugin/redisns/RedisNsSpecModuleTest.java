/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.redisns;

import com.wxcount.kailash.sdk.dto.SeedPayload;
import com.wxcount.kailash.sdk.dto.SeedSpec;
import com.wxcount.kailash.sdk.dto.ShellSpec;
import com.wxcount.kailash.sdk.dto.SlotSpec;
import java.util.List;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RedisNsSpecModuleTest {

  private final RedisNsSpecModule module = new RedisNsSpecModule();

  @Test
  void slotSpecType_isRedisNsSlotSpec() {
    assertEquals(RedisNsSlotSpec.class, module.slotSpecType());
    assertTrue(SlotSpec.class.isAssignableFrom(module.slotSpecType()));
  }

  @Test
  void seedSpecType_isRedisNsSeedSpec() {
    assertEquals(RedisNsSeedSpec.class, module.seedSpecType());
    assertTrue(SeedSpec.class.isAssignableFrom(module.seedSpecType()));
  }

  @Test
  void payloadType_isRedisNsSeedPayload() {
    assertEquals(RedisNsSeedPayload.class, module.payloadType());
  }

  @Test
  void seedPayload_jsonRoundTrip_usesRedisNsDiscriminator() {
    JsonMapper mapper = JsonMapper.builder().registerSubtypes(module.payloadType()).build();
    RedisNsSeedPayload payload =
        new RedisNsSeedPayload(List.of(new RedisNsSeedSpec.SeedEntry("k", new byte[] {1}, null)));

    String json = mapper.writeValueAsString(payload);
    SeedPayload restored = mapper.readValue(json, SeedPayload.class);

    assertThat(json).contains("\"category\":\"redis-ns\"");
    assertThat(restored).isInstanceOf(RedisNsSeedPayload.class);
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
  void toShellSpec_passesThroughBaseFields() {
    RedisNsSlotSpec spec = new RedisNsSlotSpec(new RedisNsSeedSpec(List.of()));
    spec.setRequestedCredentials(new com.wxcount.kailash.sdk.dto.SlotCredentials("u1", "p1", null));

    ShellSpec shell = module.toShellSpec(spec);

    assertThat(shell.suffix()).isNull();
    assertThat(shell.precreateResource()).isNull();
    assertThat(shell.requestedCredentials()).isNotNull();
    assertThat(shell.version()).isNull();
    assertThat(shell.createSchemaPrivilege()).isNull();
    assertThat(shell.proxyPort()).isNull();
  }

  @Test
  void toSeedPayload_emptySeed_isNull() {
    RedisNsSlotSpec spec = new RedisNsSlotSpec(new RedisNsSeedSpec(List.of()));
    assertThat(module.toSeedPayload(spec)).isNull();
  }

  @Test
  void toSeedPayload_nullSeed_isNull() {
    RedisNsSlotSpec spec = new RedisNsSlotSpec(null);
    assertThat(module.toSeedPayload(spec)).isNull();
  }

  @Test
  void toSeedPayload_nonEmptySeed_buildsPayload() {
    RedisNsSeedSpec.SeedEntry entry = new RedisNsSeedSpec.SeedEntry("k1", "v1".getBytes(), null);
    RedisNsSlotSpec spec = new RedisNsSlotSpec(new RedisNsSeedSpec(List.of(entry)));

    Object payload = module.toSeedPayload(spec);

    assertInstanceOf(RedisNsSeedPayload.class, payload);
    assertThat(((RedisNsSeedPayload) payload).entries()).hasSize(1);
  }

  @Test
  void toSeedPayload_twoArg_takesRequestBody() {
    RedisNsSlotSpec persisted = new RedisNsSlotSpec(null);
    RedisNsSeedSpec emptyRequest = new RedisNsSeedSpec(List.of());
    assertThat(module.toSeedPayload(persisted, emptyRequest)).isNull();
  }
}
