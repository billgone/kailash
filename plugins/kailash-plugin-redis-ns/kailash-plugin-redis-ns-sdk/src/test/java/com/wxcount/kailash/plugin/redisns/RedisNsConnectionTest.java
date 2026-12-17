/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.redisns;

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

class RedisNsConnectionTest {

  @Test
  void urls_redisWithoutDbSegment_andRedisAuth() {
    RedisNsConnection connection = new RedisNsConnection("redis", "db.example", 16379);
    Map<String, String> urls =
        connection.deriveUrls(new SlotCredentials("slot-abc", "p@ss word", null));

    assertEquals(List.of("redis", "redisAuth"), List.copyOf(urls.keySet()));
    assertEquals("redis://db.example:16379", urls.get("redis"));
    assertFalse(urls.get("redis").endsWith("/"), "redis-ns 的 redis 键不带 db 段: " + urls.get("redis"));
    assertEquals("redis://slot-abc:p%40ss%20word@db.example:16379", urls.get("redisAuth"));
  }

  @Test
  void urls_nullCredentials_noAuthKeys() {
    RedisNsConnection connection = new RedisNsConnection("redis", "db.example", 16379);
    Map<String, String> urls = connection.deriveUrls(null);
    assertEquals(List.of("redis"), List.copyOf(urls.keySet()));
    assertEquals("redis://db.example:16379", urls.get("redis"));
  }

  @Test
  void categoryAndJsonTypeName_match() {
    RedisNsConnection connection = new RedisNsConnection("redis", "db.example", 16379);
    assertEquals("redis-ns", connection.category());
    assertEquals("redis-ns", connection.getClass().getAnnotation(JsonTypeName.class).value());
  }

  @Test
  void jsonRoundTrip_toConcreteSubclass() {
    ObjectMapper mapper =
        new ObjectMapper().rebuild().registerSubtypes(RedisNsConnection.class).build();
    RedisNsConnection connection = new RedisNsConnection("redis", "db.example", 16379);
    ResourceConnection back =
        mapper.readValue(mapper.writeValueAsString(connection), ResourceConnection.class);
    assertInstanceOf(RedisNsConnection.class, back);
    assertEquals(connection, back);
  }

  @Test
  void equalsAndHashCode_valueSemantics() {
    RedisNsConnection base = new RedisNsConnection("redis", "db.example", 16379);
    assertEquals(base, new RedisNsConnection("redis", "db.example", 16379));
    assertEquals(base.hashCode(), base.hashCode());
    assertNotEquals(base, new RedisNsConnection("redis", "db.example", 16380));
  }

  @Test
  void specModule_connectionType_andUrlsOfDelegate() {
    RedisNsSpecModule module = new RedisNsSpecModule();
    assertEquals(RedisNsConnection.class, module.connectionType());
    RedisNsConnection connection = new RedisNsConnection("redis", "db.example", 16379);
    SlotCredentials credentials = new SlotCredentials("slot-abc", "pw", null);
    assertEquals(connection.deriveUrls(credentials), module.urlsOf(connection, credentials));
  }
}
