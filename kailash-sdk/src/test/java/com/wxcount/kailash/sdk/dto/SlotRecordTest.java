/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.sdk.dto;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

class SlotRecordTest {

  @Test
  void slot_recordComponents_resourceNameReplacesIndexName() {
    Slot slot =
        new Slot(
            "s1",
            "elasticsearch",
            "tenant_demo_kb",
            null,
            null,
            new SlotCredentials("elastic", "s3cret", null),
            SlotStatus.PROVISIONED,
            null,
            null,
            null,
            null,
            null);
    assertEquals("s1", slot.slotId());
    assertEquals("elasticsearch", slot.category());
    assertEquals("tenant_demo_kb", slot.resourceName());
    assertEquals("elastic", slot.credentials().username());
    assertEquals(SlotStatus.PROVISIONED, slot.status());
    assertNull(slot.connection());
    assertNull(slot.urls());
  }

  @Test
  void slot_resourceNameForPostgresqlSchema() {
    Slot slot =
        new Slot(
            "s2",
            "postgresql",
            "tenant_demo_kb",
            new SdkTestConnection("postgresql", "localhost", 5432, "app"),
            null,
            new SlotCredentials("app", "pw", null),
            SlotStatus.PROVISIONED,
            null,
            null,
            null,
            null,
            null);
    assertEquals("tenant_demo_kb", slot.resourceName());
    assertEquals("postgresql", slot.category());
    assertEquals("app", slot.credentials().username());
    assertEquals("postgresql", slot.connection().scheme());
    assertEquals(5432, slot.connection().port());
  }

  @Test
  @org.junit.jupiter.api.DisplayName("urls 契约：保序不可变（List.copyOf 顺序 == 插入顺序；put 被拒）")
  void urls_orderedAndImmutable() {
    Map<String, String> urls = new LinkedHashMap<>();
    urls.put("jdbc", "jdbc:postgresql://h:5432/db");
    urls.put("jdbcAuth", "jdbc:postgresql://h:5432/db?user=ku&password=pw");
    urls.put("libpq", "postgresql://h:5432/db");
    Slot slot =
        new Slot(
            "s3",
            "postgresql",
            "kg_a1b2c3d4",
            new SdkTestConnection("postgresql", "h", 5432, "db"),
            urls,
            new SlotCredentials("ku", "pw", null),
            SlotStatus.PROVISIONED,
            null,
            null,
            null,
            null,
            null);
    assertEquals(List.of("jdbc", "jdbcAuth", "libpq"), List.copyOf(slot.urls().keySet()));
    assertThrows(
        UnsupportedOperationException.class, () -> slot.urls().put("x", "y"), "urls 必须不可变");

    urls.put("late", "mutated");
    assertFalse(slot.urls().containsKey("late"));
  }

  @Test
  void slot_nullConnectionAndUrls_forLegacyOrFixtureShapes() {
    Slot slot =
        new Slot(
            "s4",
            "postgresql",
            "tenant_demo_kb",
            null,
            null,
            new SlotCredentials("app", "pw", null),
            SlotStatus.PROVISIONED,
            null,
            null,
            null,
            null,
            null);
    assertNull(slot.connection());
    assertNull(slot.urls());
  }
}
