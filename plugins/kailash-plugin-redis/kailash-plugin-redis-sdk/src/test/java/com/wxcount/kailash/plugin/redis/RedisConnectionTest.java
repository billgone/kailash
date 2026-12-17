/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.redis;

import com.fasterxml.jackson.annotation.JsonTypeName;
import com.wxcount.kailash.sdk.dto.ResourceConnection;
import com.wxcount.kailash.sdk.dto.SlotCredentials;
import io.swagger.v3.oas.annotations.media.Schema;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.ObjectMapper;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RedisConnectionTest {

  @Test
  void urls_redisWithDbSegment_andRedisAuth() {
    RedisConnection connection =
        new RedisConnection("redis", "db.example", 16379, 3, "kg_ab12cd34");
    Map<String, String> urls =
        connection.deriveUrls(new SlotCredentials("slot-abc", "p@ss word", null));

    assertEquals(List.of("redis", "redisAuth"), List.copyOf(urls.keySet()));
    assertEquals("redis://db.example:16379/3", urls.get("redis"));
    assertEquals("redis://slot-abc:p%40ss%20word@db.example:16379/3", urls.get("redisAuth"));

    assertEquals("kg_ab12cd34", connection.channelPrefix());
  }

  @Test
  void urls_tokenAndNullCredentials_noAuthKeys() {
    RedisConnection connection = new RedisConnection("redis", "db.example", 16379, 3, null);
    Map<String, String> byToken = connection.deriveUrls(new SlotCredentials(null, null, "jwt"));
    assertEquals(List.of("redis"), List.copyOf(byToken.keySet()));
    Map<String, String> byNull = connection.deriveUrls(null);
    assertEquals(List.of("redis"), List.copyOf(byNull.keySet()));
    assertEquals("redis://db.example:16379/3", byNull.get("redis"));
    assertFalse(String.valueOf(byToken).contains("jwt"));
  }

  @Test
  void categoryAndJsonTypeName_match() {
    RedisConnection connection = new RedisConnection("redis", "db.example", 16379, 3, null);
    assertEquals("redis", connection.category());
    assertEquals("redis", connection.getClass().getAnnotation(JsonTypeName.class).value());
    assertEquals(3, connection.db());
  }

  @Test
  void jsonRoundTrip_toConcreteSubclass() {
    ObjectMapper mapper =
        new ObjectMapper().rebuild().registerSubtypes(RedisConnection.class).build();
    RedisConnection connection =
        new RedisConnection("redis", "db.example", 16379, 3, "kg_ab12cd34");
    ResourceConnection back =
        mapper.readValue(mapper.writeValueAsString(connection), ResourceConnection.class);
    assertInstanceOf(RedisConnection.class, back);
    assertEquals(connection, back);
    assertEquals(3, ((RedisConnection) back).db());
    assertEquals("kg_ab12cd34", ((RedisConnection) back).channelPrefix());
  }

  @Test
  void equalsAndHashCode_valueSemantics() {
    RedisConnection base = new RedisConnection("redis", "db.example", 16379, 3, null);
    assertEquals(base, new RedisConnection("redis", "db.example", 16379, 3, null));
    assertEquals(base.hashCode(), base.hashCode());
    assertNotEquals(base, new RedisConnection("redis", "db.example", 16379, 4, null));
    assertNotEquals(base, new RedisConnection("redis", "db.example", 16379, 3, "kg_ff00ff00"));
  }

  @Test
  void channelPrefixSchemaDescription_pinsKgPrefixForm() throws NoSuchFieldException {

    String description =
        RedisConnection.class
            .getDeclaredField("channelPrefix")
            .getAnnotation(Schema.class)
            .description();
    assertTrue(description.contains("kg_<8hex>"));
    assertFalse(description.contains("1|<slotId>|"));
  }

  @Test
  void specModule_connectionType_andUrlsOfDelegate() {
    RedisSpecModule module = new RedisSpecModule();
    assertEquals(RedisConnection.class, module.connectionType());
    RedisConnection connection = new RedisConnection("redis", "db.example", 16379, 3, null);
    SlotCredentials credentials = new SlotCredentials("slot-abc", "pw", null);
    assertEquals(connection.deriveUrls(credentials), module.urlsOf(connection, credentials));
  }
}
