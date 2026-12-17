/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.sdk.dto;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class SlotDtoTest {

  private final ObjectMapper mapper =
      JsonMapper.builder().registerSubtypes(SdkTestConnection.class).build();

  @Test
  void slot_recordComponents() {
    Slot slot =
        new Slot(
            "s1",
            "elasticsearch",
            "tenant_demo_knowledge",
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
    assertEquals("tenant_demo_knowledge", slot.resourceName());
    assertEquals("elastic", slot.credentials().username());
    assertEquals(SlotStatus.PROVISIONED, slot.status());
  }

  @Test
  void slot_withCredentials_serializationRoundTrip() throws Exception {
    Slot slot =
        new Slot(
            "id1",
            "hatchet",
            "707d0855-x",
            null,
            null,
            new SlotCredentials(null, null, "eyJabc"),
            SlotStatus.PROVISIONED,
            null,
            null,
            null,
            null,
            null);
    String json = mapper.writeValueAsString(slot);
    Slot back = mapper.readValue(json, Slot.class);
    assertEquals("eyJabc", back.credentials().token());
  }

  @Test
  void slot_withConnectionAndUrls_serializationRoundTrip() throws Exception {

    Map<String, String> urls = new LinkedHashMap<>();
    urls.put("jdbc", "jdbc:postgresql://h:5432/db?options=o");
    urls.put("jdbcAuth", "jdbc:postgresql://h:5432/db?user=ku&password=pw");
    urls.put("libpq", "postgresql://h:5432/db?options=o");
    Slot slot =
        new Slot(
            "id-pg",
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
    String json = mapper.writeValueAsString(slot);
    Slot back = mapper.readValue(json, Slot.class);

    assertEquals(SdkTestConnection.class, back.connection().getClass());
    assertEquals("postgresql", back.connection().scheme());
    assertEquals("h", back.connection().host());
    assertEquals(5432, back.connection().port());
    assertEquals("db", ((SdkTestConnection) back.connection()).database());

    assertEquals(List.of("jdbc", "jdbcAuth", "libpq"), List.copyOf(back.urls().keySet()));
    assertEquals(urls, back.urls());
  }

  @Test
  void slot_jsonMissingConnectionAndUrls_deserializesToNull() throws Exception {

    String json =
        """
        {"slotId":"id-old","category":"hatchet","resourceName":"707d0855-x",\
        "credentials":{"username":null,"password":null,"token":"eyJabc"},\
        "status":"ALLOCATED"}
        """;
    Slot back = mapper.readValue(json, Slot.class);
    assertNull(back.connection());
    assertNull(back.urls());
    assertEquals("hatchet", back.category());
  }

  @Test
  void snapshot_recordComponents() {
    Snapshot snapshot =
        new Snapshot(
            "snap1",
            "s1",
            java.time.Instant.parse("2026-08-05T00:00:00Z"),
            true,
            42L,
            "redis",
            "agent-bob",
            "tenant-a");
    assertEquals("snap1", snapshot.snapshotId());
    assertEquals("s1", snapshot.slotId());
    assertEquals("2026-08-05T00:00:00Z", snapshot.createdAt().toString());

    assertEquals(42L, snapshot.sizeBytes());
    assertEquals("redis", snapshot.category());
    assertEquals("agent-bob", snapshot.agentId());
    assertEquals("tenant-a", snapshot.tenantId());
  }
}
