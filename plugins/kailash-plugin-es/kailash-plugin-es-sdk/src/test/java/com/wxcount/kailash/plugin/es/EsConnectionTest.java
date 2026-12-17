/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.es;

import com.fasterxml.jackson.annotation.JsonTypeName;
import com.wxcount.kailash.sdk.dto.ResourceConnection;
import com.wxcount.kailash.sdk.dto.SlotCredentials;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.ObjectMapper;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class EsConnectionTest {

  @Test
  void urls_httpOnly_evenWithCredentials() {
    EsConnection connection = new EsConnection("http", "db.example", 19200);
    Map<String, String> urls =
        connection.deriveUrls(new SlotCredentials("ku_x", "p@ss word", null));
    assertEquals(List.of("http"), List.copyOf(urls.keySet()));
    assertEquals("http://db.example:19200", urls.get("http"));
  }

  @Test
  void urls_nullCredentials_same() {
    EsConnection connection = new EsConnection("http", "db.example", 19200);
    assertEquals(Map.of("http", "http://db.example:19200"), connection.deriveUrls(null));
  }

  @Test
  void categoryAndJsonTypeName_match() {
    EsConnection connection = new EsConnection("http", "db.example", 19200);
    assertEquals("elasticsearch", connection.category());
    assertEquals("elasticsearch", connection.getClass().getAnnotation(JsonTypeName.class).value());
  }

  @Test
  void jsonRoundTrip_toConcreteSubclass() {
    ObjectMapper mapper = new ObjectMapper().rebuild().registerSubtypes(EsConnection.class).build();
    EsConnection connection = new EsConnection("http", "db.example", 19200);
    ResourceConnection back =
        mapper.readValue(mapper.writeValueAsString(connection), ResourceConnection.class);
    assertInstanceOf(EsConnection.class, back);
    assertEquals(connection, back);
    assertEquals(19200, back.port());
  }

  @Test
  void equalsAndHashCode_valueSemantics() {
    EsConnection base = new EsConnection("http", "db.example", 19200);
    assertEquals(base, new EsConnection("http", "db.example", 19200));
    assertEquals(base.hashCode(), base.hashCode());
    assertNotEquals(base, new EsConnection("http", "db.example", 19201));
    assertTrue(base.equals(new EsConnection("http", "db.example", 19200)));
  }

  @Test
  void specModule_connectionType_andUrlsOfDelegate() {
    EsSpecModule module = new EsSpecModule();
    assertEquals(EsConnection.class, module.connectionType());
    EsConnection connection = new EsConnection("http", "db.example", 19200);
    assertEquals(
        connection.deriveUrls(new SlotCredentials("ku_x", "pw", null)),
        module.urlsOf(connection, new SlotCredentials("ku_x", "pw", null)));
  }
}
