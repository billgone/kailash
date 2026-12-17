/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.sdk.dto;

import java.util.List;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.ObjectMapper;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CategoryInfoTest {

  private final ObjectMapper mapper = new ObjectMapper();

  @Test
  void recordComponents() {
    CategoryInfo info =
        new CategoryInfo(
            "elasticsearch",
            "com.wxcount.kailash.plugin.es.EsSlotSpec",
            List.of("8.*", "7.*"),
            "0.1.20",
            true,
            3,
            2,
            30,
            15L);
    assertEquals("elasticsearch", info.category());
    assertEquals("com.wxcount.kailash.plugin.es.EsSlotSpec", info.specType());
    assertEquals(List.of("8.*", "7.*"), info.supportedVersions());
    assertEquals("0.1.20", info.sdkVersion());
    assertTrue(info.enabled());
    assertEquals(3, info.instanceCount());
    assertEquals(2, info.healthyCount());
    assertEquals(30, info.totalCapacity());
    assertEquals(15L, info.totalUsed());
  }

  @Test
  void serializationRoundTrip() throws Exception {
    CategoryInfo original =
        new CategoryInfo(
            "redis",
            "com.wxcount.kailash.plugin.redis.RedisSlotSpec",
            List.of(),
            null,
            false,
            1,
            1,
            16,
            4L);
    String json = mapper.writeValueAsString(original);
    CategoryInfo back = mapper.readValue(json, CategoryInfo.class);
    assertEquals(original.category(), back.category());
    assertEquals(original.specType(), back.specType());
    assertEquals(original.supportedVersions(), back.supportedVersions());
    assertNull(back.sdkVersion());
    assertFalse(back.enabled());
    assertEquals(original.instanceCount(), back.instanceCount());
    assertEquals(original.healthyCount(), back.healthyCount());
    assertEquals(original.totalCapacity(), back.totalCapacity());
    assertEquals(original.totalUsed(), back.totalUsed());
  }

  @Test
  void equality_sameValues() {
    CategoryInfo a =
        new CategoryInfo("pg", "com.x.PgSlotSpec", List.of("16"), "1.0", true, 2, 2, 10, 5L);
    CategoryInfo b =
        new CategoryInfo("pg", "com.x.PgSlotSpec", List.of("16"), "1.0", true, 2, 2, 10, 5L);
    assertEquals(a, b);
    assertEquals(a.hashCode(), b.hashCode());
  }
}
