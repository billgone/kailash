/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.redis;

import com.wxcount.kailash.sdk.dto.ShellSpec;
import java.nio.charset.StandardCharsets;
import java.util.List;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class RedisSpecTranslatorTest {

  @Test
  void shellParams_noSuffix_togglesNull() {
    RedisSlotSpec spec = new RedisSlotSpec(new RedisSeedSpec(List.of()));
    ShellSpec shell = RedisSpecTranslator.toShellSpec(spec);
    assertThat(shell.suffix()).isNull();
    assertThat(shell.createSchemaPrivilege()).isNull();
    assertThat(shell.precreateResource()).isNull();
  }

  @Test
  void seedPayload_carriesEntries() {
    var entry = new RedisSeedSpec.SeedEntry("k", "v".getBytes(StandardCharsets.UTF_8), 60L);
    RedisSlotSpec spec = new RedisSlotSpec(new RedisSeedSpec(List.of(entry)));
    RedisSeedPayload payload = RedisSpecTranslator.toSeedPayload(spec);
    assertThat(payload).isNotNull();
    assertThat(payload.entries()).containsExactly(entry);
  }

  @Test
  void seedPayload_emptyEntries_returnsNull() {
    RedisSlotSpec spec = new RedisSlotSpec(new RedisSeedSpec(List.of()));
    assertThat(RedisSpecTranslator.toSeedPayload(spec)).isNull();
  }
}
