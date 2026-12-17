/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.redispinned;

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

class RedisPinnedConnectionTest {

  @Test
  void urls_redisWithoutDbSegment_andRedisAuth() {
    RedisPinnedConnection connection = new RedisPinnedConnection("redis", "db.example", 16380, 5);
    Map<String, String> urls =
        connection.deriveUrls(new SlotCredentials("slot-abc", "p@ss word", null));

    assertEquals(List.of("redis", "redisAuth"), List.copyOf(urls.keySet()));
    assertEquals("redis://db.example:16380", urls.get("redis"));
    assertFalse(urls.get("redis").contains("/5"), "pinned 的 redis 键不带 db 段: " + urls.get("redis"));
    assertEquals("redis://slot-abc:p%40ss%20word@db.example:16380", urls.get("redisAuth"));

    assertEquals(5, connection.db());
  }

  @Test
  void urls_nullCredentials_noAuthKeys() {
    RedisPinnedConnection connection = new RedisPinnedConnection("redis", "db.example", 16380, 5);
    Map<String, String> urls = connection.deriveUrls(null);
    assertEquals(List.of("redis"), List.copyOf(urls.keySet()));
    assertEquals("redis://db.example:16380", urls.get("redis"));
  }

  @Test
  void categoryAndJsonTypeName_match() {
    RedisPinnedConnection connection = new RedisPinnedConnection("redis", "db.example", 16380, 5);
    assertEquals("redis-pinned", connection.category());
    assertEquals("redis-pinned", connection.getClass().getAnnotation(JsonTypeName.class).value());
  }

  @Test
  void jsonRoundTrip_toConcreteSubclass() {
    ObjectMapper mapper =
        new ObjectMapper().rebuild().registerSubtypes(RedisPinnedConnection.class).build();
    RedisPinnedConnection connection = new RedisPinnedConnection("redis", "db.example", 16380, 5);
    ResourceConnection back =
        mapper.readValue(mapper.writeValueAsString(connection), ResourceConnection.class);
    assertInstanceOf(RedisPinnedConnection.class, back);
    assertEquals(connection, back);
    assertEquals(5, ((RedisPinnedConnection) back).db());
  }

  @Test
  void equalsAndHashCode_valueSemantics() {
    RedisPinnedConnection base = new RedisPinnedConnection("redis", "db.example", 16380, 5);
    assertEquals(base, new RedisPinnedConnection("redis", "db.example", 16380, 5));
    assertEquals(base.hashCode(), base.hashCode());
    assertNotEquals(base, new RedisPinnedConnection("redis", "db.example", 16380, 6));
  }

  @Test
  void specModule_connectionType_andUrlsOfDelegate() {
    RedisPinnedSpecModule module = new RedisPinnedSpecModule();
    assertEquals(RedisPinnedConnection.class, module.connectionType());
    RedisPinnedConnection connection = new RedisPinnedConnection("redis", "db.example", 16380, 5);
    SlotCredentials credentials = new SlotCredentials("slot-abc", "pw", null);
    assertEquals(connection.deriveUrls(credentials), module.urlsOf(connection, credentials));
  }
}
