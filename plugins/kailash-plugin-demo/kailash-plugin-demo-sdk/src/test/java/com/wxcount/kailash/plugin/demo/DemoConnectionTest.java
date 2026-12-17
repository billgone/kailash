/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.demo;

import com.fasterxml.jackson.annotation.JsonTypeName;
import com.wxcount.kailash.sdk.dto.ResourceConnection;
import java.util.Map;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.ObjectMapper;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DemoConnectionTest {

  @Test
  void urls_emptyMap_andBaseFieldsAllNull() {
    DemoConnection connection = new DemoConnection();
    assertTrue(connection.deriveUrls(null).isEmpty());
    assertEquals(Map.of(), connection.deriveUrls(null));
    assertNull(connection.scheme());
    assertNull(connection.host());
    assertNull(connection.port());
  }

  @Test
  void categoryAndJsonTypeName_match() {
    DemoConnection connection = new DemoConnection();
    assertEquals("demo", connection.category());
    assertEquals("demo", connection.getClass().getAnnotation(JsonTypeName.class).value());
  }

  @Test
  void jsonRoundTrip_toConcreteSubclass() {
    ObjectMapper mapper =
        new ObjectMapper().rebuild().registerSubtypes(DemoConnection.class).build();
    DemoConnection connection = new DemoConnection();
    ResourceConnection back =
        mapper.readValue(mapper.writeValueAsString(connection), ResourceConnection.class);
    assertInstanceOf(DemoConnection.class, back);
    assertEquals(connection, back);
    assertNull(back.scheme());
  }

  @Test
  void equalsAndHashCode_valueSemantics() {
    DemoConnection base = new DemoConnection();
    assertEquals(base, new DemoConnection());
    assertEquals(base.hashCode(), base.hashCode());
    assertEquals(base, base);
  }

  @Test
  void specModule_connectionType_andUrlsOfDelegate() {
    DemoSpecModule module = new DemoSpecModule();
    assertEquals(DemoConnection.class, module.connectionType());
    assertEquals(Map.of(), module.urlsOf(new DemoConnection(), null));
  }
}
