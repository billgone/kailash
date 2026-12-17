/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.minio;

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

class MinioConnectionTest {

  @Test
  void urls_httpOnly_evenWithCredentials() {
    MinioConnection connection = new MinioConnection("http", "db.example", 19000);
    Map<String, String> urls =
        connection.deriveUrls(new SlotCredentials("ak-x", "sk-secret", null));
    assertEquals(List.of("http"), List.copyOf(urls.keySet()));
    assertEquals("http://db.example:19000", urls.get("http"));
  }

  @Test
  void urls_nullCredentials_same() {
    MinioConnection connection = new MinioConnection("http", "db.example", 19000);
    assertEquals(Map.of("http", "http://db.example:19000"), connection.deriveUrls(null));
  }

  @Test
  void categoryAndJsonTypeName_match() {
    MinioConnection connection = new MinioConnection("http", "db.example", 19000);
    assertEquals("minio", connection.category());
    assertEquals("minio", connection.getClass().getAnnotation(JsonTypeName.class).value());
  }

  @Test
  void jsonRoundTrip_toConcreteSubclass() {
    ObjectMapper mapper =
        new ObjectMapper().rebuild().registerSubtypes(MinioConnection.class).build();
    MinioConnection connection = new MinioConnection("http", "db.example", 19000);
    ResourceConnection back =
        mapper.readValue(mapper.writeValueAsString(connection), ResourceConnection.class);
    assertInstanceOf(MinioConnection.class, back);
    assertEquals(connection, back);
    assertEquals(19000, back.port());
  }

  @Test
  void equalsAndHashCode_valueSemantics() {
    MinioConnection base = new MinioConnection("http", "db.example", 19000);
    assertEquals(base, new MinioConnection("http", "db.example", 19000));
    assertEquals(base.hashCode(), base.hashCode());
    assertNotEquals(base, new MinioConnection("http", "other.example", 19000));
    assertTrue(base.equals(new MinioConnection("http", "db.example", 19000)));
  }

  @Test
  void specModule_connectionType_andUrlsOfDelegate() {
    MinioSpecModule module = new MinioSpecModule();
    assertEquals(MinioConnection.class, module.connectionType());
    MinioConnection connection = new MinioConnection("http", "db.example", 19000);
    assertEquals(
        connection.deriveUrls(new SlotCredentials("ak-x", "sk-secret", null)),
        module.urlsOf(connection, new SlotCredentials("ak-x", "sk-secret", null)));
  }
}
