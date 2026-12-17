/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.sdk.dto;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SlotViewTest {

  private final ObjectMapper mapper =
      JsonMapper.builder().registerSubtypes(SdkTestConnection.class).build();

  private static final Instant EXPIRES = Instant.parse("2026-09-10T14:00:00Z");
  private static final Instant CREATED = Instant.parse("2026-09-10T10:00:00Z");

  private SlotView fullView() {
    Map<String, String> urls = new LinkedHashMap<>();
    urls.put("jdbc", "jdbc:postgresql://h:5432/db");
    urls.put("jdbcAuth", "jdbc:postgresql://h:5432/db?user=ku&password=pw");
    urls.put("libpq", "postgresql://h:5432/db");
    return new SlotView(
        "slot-1",
        "postgresql",
        "kg_ab12",
        new SdkTestConnection("postgresql", "h", 5432, "db"),
        urls,
        new SlotCredentials("ku", "pw", null),
        SlotStatus.PROVISIONED,
        EXPIRES,
        null,
        null,
        null,
        "alice",
        "Alice",
        "tangka-it",
        "run-42",
        CREATED);
  }

  @Test
  void recordComponents() {
    SlotView v = fullView();
    assertEquals("slot-1", v.slotId());
    assertEquals("postgresql", v.category());
    assertEquals("kg_ab12", v.resourceName());
    assertEquals("postgresql", v.connection().scheme());
    assertEquals("h", v.connection().host());
    assertEquals("ku", v.credentials().username());
    assertEquals(SlotStatus.PROVISIONED, v.status());
    assertEquals(EXPIRES, v.expiresAt());
    assertEquals("alice", v.ownerUsername());
    assertEquals("Alice", v.ownerNickName());
    assertEquals("tangka-it", v.callerApp());
    assertEquals("run-42", v.callerRun());
    assertEquals(CREATED, v.createdAt());
    assertEquals(List.of("jdbc", "jdbcAuth", "libpq"), List.copyOf(v.urls().keySet()));
    assertThrows(UnsupportedOperationException.class, () -> v.urls().put("x", "y"));
  }

  @Test
  void serializationRoundTrip() throws Exception {
    SlotView original = fullView();
    String json = mapper.writeValueAsString(original);
    SlotView back = mapper.readValue(json, SlotView.class);
    assertEquals(original.slotId(), back.slotId());
    assertEquals(original.category(), back.category());
    assertEquals(original.resourceName(), back.resourceName());
    assertEquals(SdkTestConnection.class, back.connection().getClass());
    assertEquals("db", ((SdkTestConnection) back.connection()).database());
    assertEquals(original.credentials().username(), back.credentials().username());
    assertEquals(original.status(), back.status());
    assertEquals(original.expiresAt(), back.expiresAt());
    assertEquals(original.ownerUsername(), back.ownerUsername());
    assertEquals(original.ownerNickName(), back.ownerNickName());
    assertEquals(original.callerApp(), back.callerApp());
    assertEquals(original.callerRun(), back.callerRun());
    assertEquals(original.createdAt(), back.createdAt());

    assertEquals(List.copyOf(original.urls().keySet()), List.copyOf(back.urls().keySet()));
    assertEquals(original.urls(), back.urls());
  }

  @Test
  @DisplayName("toString 脱敏：Auth 键的 query user/password 值替换 ***，无密键原样")
  void toStringMasksAuthKeys() {
    SlotView v = fullView();
    String text = v.toString();
    assertFalse(text.contains("pw"), "SlotView.toString 泄漏 urls 带密值: " + text);
    assertTrue(text.contains("user=***&password=***"));

    assertTrue(text.contains("jdbc:postgresql://h:5432/db,"));
    assertTrue(text.contains("libpq=postgresql://h:5432/db"));
  }

  @Test
  void nullOwnerFields_displayAsDash() {
    SlotView v =
        new SlotView(
            "s2",
            "redis",
            "db0",
            null,
            null,
            null,
            SlotStatus.ALLOCATED,
            null,
            null,
            null,
            null,
            null,
            null,
            null,
            null,
            CREATED);
    assertNull(v.ownerUsername());
    assertNull(v.ownerNickName());
    assertNull(v.callerApp());
    assertNull(v.callerRun());
    assertNull(v.credentials());
    assertNull(v.expiresAt());
    assertNull(v.connection());
    assertNull(v.urls());
  }

  @Test
  void equality_sameValues() {
    SlotView a = fullView();
    SlotView b = fullView();
    assertEquals(a, b);
    assertEquals(a.hashCode(), b.hashCode());
  }
}
