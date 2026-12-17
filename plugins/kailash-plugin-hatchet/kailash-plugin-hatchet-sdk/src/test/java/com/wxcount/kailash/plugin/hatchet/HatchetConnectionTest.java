/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.hatchet;

import com.fasterxml.jackson.annotation.JsonTypeName;
import com.wxcount.kailash.sdk.dto.ResourceConnection;
import com.wxcount.kailash.sdk.dto.SlotCredentials;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.ObjectMapper;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class HatchetConnectionTest {

  @Test
  void urls_bareGrpcAddress_evenWithTokenCredentials() {
    HatchetConnection connection =
        new HatchetConnection(null, "db.example", 17077, "http://db.example:18888");
    Map<String, String> urls = connection.deriveUrls(new SlotCredentials(null, null, "jwt-token"));

    assertEquals(List.of("grpc"), List.copyOf(urls.keySet()));
    assertEquals("db.example:17077", urls.get("grpc"));
    assertFalse(String.valueOf(urls).contains("jwt-token"));

    assertNull(connection.scheme());
    assertEquals("http://db.example:18888", connection.managementUrl());
  }

  @Test
  void urls_nullCredentials_same() {
    HatchetConnection connection = new HatchetConnection(null, "db.example", 17077, null);
    assertEquals(Map.of("grpc", "db.example:17077"), connection.deriveUrls(null));
  }

  @Test
  void categoryAndJsonTypeName_match() {
    HatchetConnection connection = new HatchetConnection(null, "db.example", 17077, null);
    assertEquals("hatchet", connection.category());
    assertEquals("hatchet", connection.getClass().getAnnotation(JsonTypeName.class).value());
  }

  @Test
  void jsonRoundTrip_toConcreteSubclass() {
    ObjectMapper mapper =
        new ObjectMapper().rebuild().registerSubtypes(HatchetConnection.class).build();
    HatchetConnection connection =
        new HatchetConnection(null, "db.example", 17077, "http://db.example:18888");
    ResourceConnection back =
        mapper.readValue(mapper.writeValueAsString(connection), ResourceConnection.class);
    assertInstanceOf(HatchetConnection.class, back);
    assertEquals(connection, back);
    assertNull(back.scheme());
    assertEquals("http://db.example:18888", ((HatchetConnection) back).managementUrl());
  }

  @Test
  void equalsAndHashCode_valueSemantics() {
    HatchetConnection base = new HatchetConnection(null, "db.example", 17077, null);
    assertEquals(base, new HatchetConnection(null, "db.example", 17077, null));
    assertEquals(base.hashCode(), base.hashCode());
    assertNotEquals(base, new HatchetConnection(null, "db.example", 17077, "http://m"));
    assertNotEquals(base, new HatchetConnection(null, "db.example", 17078, null));
  }

  @Test
  void specModule_connectionType_andUrlsOfDelegate() {
    HatchetSpecModule module = new HatchetSpecModule();
    assertEquals(HatchetConnection.class, module.connectionType());
    HatchetConnection connection = new HatchetConnection(null, "db.example", 17077, null);
    assertEquals(
        connection.deriveUrls(new SlotCredentials(null, null, "jwt")),
        module.urlsOf(connection, new SlotCredentials(null, null, "jwt")));
  }
}
