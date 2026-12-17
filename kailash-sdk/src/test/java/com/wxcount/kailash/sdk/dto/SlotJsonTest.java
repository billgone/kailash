/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.sdk.dto;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SlotJsonTest {

  private final ObjectMapper mapper =
      JsonMapper.builder().registerSubtypes(SdkTestConnection.class).build();

  @Test
  @DisplayName(
      "legacy JSON without connection/urls/instance fields deserializes with all null (old-payload compat)")
  void deserializesLegacyJsonWithoutNewFields() throws Exception {
    String json =
        "{\"slotId\":\"slot-1\",\"category\":\"demo\",\"resourceName\":\"r\","
            + "\"credentials\":null,\"status\":\"ALLOCATED\","
            + "\"expiresAt\":\"2026-09-01T00:00:00Z\"}";
    Slot slot = mapper.readValue(json, Slot.class);
    assertNull(slot.connection());
    assertNull(slot.urls());
    assertNull(slot.instance());

    assertNull(slot.tenantId());
    assertNull(slot.site());
    assertNull(slot.provider());
  }

  @Test
  @DisplayName("slot with polymorphic connection + urls round-trips (category dispatch on read)")
  void serializesConnectionAndUrlsRoundTrip() throws Exception {
    java.util.Map<String, String> urls = new java.util.LinkedHashMap<>();
    urls.put("redis", "redis://h:6379/3");
    urls.put("redisAuth", "redis://ku:pw@h:6379/3");
    Slot slot =
        new Slot(
            "slot-2",
            "sdk-test",
            "kg_ab12",
            new SdkTestConnection("redis", "h", 6379, "3"),
            urls,
            new SlotCredentials("ku", "pw", null),
            SlotStatus.PROVISIONED,
            java.time.Instant.parse("2027-01-01T12:15:00Z"),
            null,
            null,
            null,
            null);

    Slot back = mapper.readValue(mapper.writeValueAsString(slot), Slot.class);
    assertEquals(SdkTestConnection.class, back.connection().getClass());
    assertEquals("sdk-test", back.connection().category());
    assertEquals("redis", back.connection().scheme());
    assertEquals(6379, back.connection().port());
    assertTrue(back.urls().containsKey("redis"));
    assertTrue(back.urls().containsKey("redisAuth"));
  }

  @Test
  @DisplayName(
      "instance descriptor round-trip (snapshot semantics carried on wire, unchanged by the redesign)")
  void serializesInstanceDescriptorRoundTrip() throws Exception {
    InstanceDescriptor instance =
        new InstanceDescriptor(
            "pg-1",
            "postgresql",
            "18",
            "jdbc:postgresql://db:5432/kailash",
            null,
            true,
            3,
            1,
            null);
    Slot slot =
        new Slot(
            "slot-2",
            "postgresql",
            "kg_ab12",
            null,
            null,
            new SlotCredentials("kg_ab12", "pw", null),
            SlotStatus.PROVISIONED,
            null,
            null,
            null,
            null,
            instance);

    Slot back = mapper.readValue(mapper.writeValueAsString(slot), Slot.class);
    assertEquals("pg-1", back.instance().name());
    assertEquals("postgresql", back.instance().category());
    assertEquals("18", back.instance().version());
    assertTrue(back.instance().healthy());
    assertEquals(3, back.instance().activeSlots());
    assertNull(back.instance().managementUrl());
    assertNull(back.instance().agentId());
  }
}
