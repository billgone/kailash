/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.redis;

import com.wxcount.common.exception.BadRequestException;
import java.util.List;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assertions.assertEquals;

class RedisSeedSpecTest {

  @Test
  void nullEntries_shouldNormalizeToEmpty() {
    RedisSeedSpec spec = new RedisSeedSpec(null);
    assertTrue(spec.entries().isEmpty());
  }

  @Test
  void isEmpty_reflectsEntries() {
    assertTrue(new RedisSeedSpec(null).isEmpty());
    assertTrue(new RedisSeedSpec(List.of()).isEmpty());
    RedisSeedSpec.SeedEntry entry = new RedisSeedSpec.SeedEntry("k", "v".getBytes(), null);
    assertFalse(new RedisSeedSpec(List.of(entry)).isEmpty());
    assertEquals(1, new RedisSeedSpec(List.of(entry)).seedEntryCount());
  }

  @Test
  void validEntries_shouldStore() {
    RedisSeedSpec.SeedEntry entry = new RedisSeedSpec.SeedEntry("key", "value".getBytes(), 60L);
    RedisSeedSpec spec = new RedisSeedSpec(List.of(entry));
    assertEquals(1, spec.entries().size());
    assertEquals("key", spec.entries().get(0).key());
  }

  @Test
  void nullKey_shouldThrow() {
    BadRequestException ex =
        assertThrows(
            BadRequestException.class,
            () -> new RedisSeedSpec.SeedEntry(null, "value".getBytes(), null));
    assertTrue(ex.getMessage().contains("key must not be blank"));
  }

  @Test
  void emptyKey_shouldThrow() {
    BadRequestException ex =
        assertThrows(
            BadRequestException.class,
            () -> new RedisSeedSpec.SeedEntry("", "value".getBytes(), null));
    assertTrue(ex.getMessage().contains("key must not be blank"));
  }

  @Test
  void nullValue_shouldThrow() {
    BadRequestException ex =
        assertThrows(
            BadRequestException.class, () -> new RedisSeedSpec.SeedEntry("key", null, null));
    assertTrue(ex.getMessage().contains("value must not be null"));
  }

  @Test
  void nullTtl_shouldBeAllowed() {
    RedisSeedSpec.SeedEntry entry = new RedisSeedSpec.SeedEntry("key", "value".getBytes(), null);
    assertNull(entry.ttlSeconds());
  }
}
