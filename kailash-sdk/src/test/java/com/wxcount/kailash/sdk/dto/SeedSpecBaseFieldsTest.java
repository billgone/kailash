/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.sdk.dto;

import com.fasterxml.jackson.annotation.JsonTypeName;
import com.wxcount.common.exception.InternalErrorException;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SeedSpecBaseFieldsTest {

  @JsonTypeName("test")
  static final class TestSeedSpec extends SeedSpec {
    @Override
    public int seedEntryCount() {
      return 0;
    }

    @Override
    public String category() {
      return "test";
    }

    @Override
    public boolean isEmpty() {
      return false;
    }
  }

  static final class LegacySeedSpec extends SeedSpec {
    @Override
    public String category() {
      return "legacy";
    }

    @Override
    public boolean isEmpty() {
      return false;
    }
  }

  private static JsonMapper mapper() {
    return JsonMapper.builder().registerSubtypes(TestSeedSpec.class).build();
  }

  @Test
  void seed_roundTrip() {
    String json = mapper().writeValueAsString(new TestSeedSpec());
    assertTrue(json.contains("\"category\":\"test\""), json);
    SeedSpec deserialized = mapper().readValue(json, SeedSpec.class);
    assertEquals(TestSeedSpec.class, deserialized.getClass());
    assertEquals("test", deserialized.category());
    assertFalse(deserialized.isEmpty());
  }

  @Test
  void seed_serialization_omitsEmptyKey() {
    String json = mapper().writeValueAsString(new TestSeedSpec());
    assertFalse(json.contains("empty"), json);
  }

  @Test
  void defaultSeedEntryCount_failsFastWithMigrationMessage() {
    SeedEntryCountUnsupportedException ex =
        assertThrows(
            SeedEntryCountUnsupportedException.class, () -> new LegacySeedSpec().seedEntryCount());
    String message = ex.getMessage();
    assertTrue(message.contains("seedEntryCount"), message);
    assertTrue(message.contains("LegacySeedSpec"), message);
    assertTrue(message.contains("legacy"), message);
    assertInstanceOf(InternalErrorException.class, ex);
  }

  @Test
  void defaultSeedEntryLimit_addsNoRestriction() {
    assertEquals(Integer.MAX_VALUE, new LegacySeedSpec().seedEntryLimit());
    assertEquals(Integer.MAX_VALUE, new TestSeedSpec().seedEntryLimit());
  }
}
