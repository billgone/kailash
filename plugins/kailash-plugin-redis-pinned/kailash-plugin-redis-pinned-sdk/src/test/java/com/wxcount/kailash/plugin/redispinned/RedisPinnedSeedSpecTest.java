/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.redispinned;

import com.wxcount.common.exception.BadRequestException;
import java.util.List;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RedisPinnedSeedSpecTest {

  @Test
  void nullEntries_shouldNormalizeToEmpty() {
    assertTrue(new RedisPinnedSeedSpec(null).entries().isEmpty());
  }

  @Test
  void isEmpty_reflectsEntries() {
    assertTrue(new RedisPinnedSeedSpec(null).isEmpty());
    assertTrue(new RedisPinnedSeedSpec(List.of()).isEmpty());
    RedisPinnedSeedSpec.SeedEntry entry =
        new RedisPinnedSeedSpec.SeedEntry("k", "v".getBytes(), null);
    assertFalse(new RedisPinnedSeedSpec(List.of(entry)).isEmpty());
    assertEquals(1, new RedisPinnedSeedSpec(List.of(entry)).seedEntryCount());
  }

  @Test
  void validEntries_shouldStore() {
    RedisPinnedSeedSpec.SeedEntry entry =
        new RedisPinnedSeedSpec.SeedEntry("key", "value".getBytes(), 60L);
    RedisPinnedSeedSpec spec = new RedisPinnedSeedSpec(List.of(entry));
    assertEquals(1, spec.entries().size());
    assertEquals("key", spec.entries().get(0).key());
  }

  @Test
  void nullKey_shouldThrow() {
    BadRequestException ex =
        assertThrows(
            BadRequestException.class,
            () -> new RedisPinnedSeedSpec.SeedEntry(null, "value".getBytes(), null));
    assertTrue(ex.getMessage().contains("key must not be blank"));
  }

  @Test
  void emptyKey_shouldThrow() {
    BadRequestException ex =
        assertThrows(
            BadRequestException.class,
            () -> new RedisPinnedSeedSpec.SeedEntry("", "value".getBytes(), null));
    assertTrue(ex.getMessage().contains("key must not be blank"));
  }

  @Test
  void nullValue_shouldThrow() {
    BadRequestException ex =
        assertThrows(
            BadRequestException.class, () -> new RedisPinnedSeedSpec.SeedEntry("key", null, null));
    assertTrue(ex.getMessage().contains("value must not be null"));
  }

  @Test
  void nullTtl_shouldBeAllowed() {
    assertNull(new RedisPinnedSeedSpec.SeedEntry("key", "value".getBytes(), null).ttlSeconds());
  }
}
