/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.rabbitmq;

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

class RabbitmqConnectionTest {

  @Test
  void urls_amqpAndAmqpAuth_fullStrings() {
    RabbitmqConnection connection =
        new RabbitmqConnection(
            "amqp", "db.example", 15672, "kg_a1b2c3d4", "http://db.example:19672");
    Map<String, String> urls =
        connection.deriveUrls(new SlotCredentials("ku_x", "p@ss word", null));

    assertEquals(List.of("amqp", "amqpAuth"), List.copyOf(urls.keySet()));
    assertEquals("amqp://db.example:15672/kg_a1b2c3d4", urls.get("amqp"));
    assertEquals("amqp://ku_x:p%40ss%20word@db.example:15672/kg_a1b2c3d4", urls.get("amqpAuth"));

    assertEquals("http://db.example:19672", connection.managementUrl());
  }

  @Test
  void urls_defaultVhostSlash_encodedAsPercent2F() {
    RabbitmqConnection connection = new RabbitmqConnection("amqp", "db.example", 15672, "/", null);
    Map<String, String> urls = connection.deriveUrls(new SlotCredentials("ku_x", "pw", null));
    assertEquals("amqp://db.example:15672/%2F", urls.get("amqp"));
    assertEquals("amqp://ku_x:pw@db.example:15672/%2F", urls.get("amqpAuth"));
  }

  @Test
  void urls_tokenAndNullCredentials_noAuthKeys() {
    RabbitmqConnection connection =
        new RabbitmqConnection("amqp", "db.example", 15672, "kg_x", null);
    Map<String, String> byToken = connection.deriveUrls(new SlotCredentials(null, null, "jwt"));
    assertEquals(List.of("amqp"), List.copyOf(byToken.keySet()));
    Map<String, String> byNull = connection.deriveUrls(null);
    assertEquals(List.of("amqp"), List.copyOf(byNull.keySet()));
    assertEquals("amqp://db.example:15672/kg_x", byNull.get("amqp"));
    assertFalse(String.valueOf(byToken).contains("jwt"));
  }

  @Test
  void categoryAndJsonTypeName_match() {
    RabbitmqConnection connection =
        new RabbitmqConnection("amqp", "db.example", 15672, "kg_x", null);
    assertEquals("rabbitmq", connection.category());
    assertEquals("rabbitmq", connection.getClass().getAnnotation(JsonTypeName.class).value());
    assertEquals("kg_x", connection.vhost());
  }

  @Test
  void jsonRoundTrip_toConcreteSubclass() {
    ObjectMapper mapper =
        new ObjectMapper().rebuild().registerSubtypes(RabbitmqConnection.class).build();
    RabbitmqConnection connection =
        new RabbitmqConnection(
            "amqp", "db.example", 15672, "kg_a1b2c3d4", "http://db.example:19672");
    ResourceConnection back =
        mapper.readValue(mapper.writeValueAsString(connection), ResourceConnection.class);
    assertInstanceOf(RabbitmqConnection.class, back);
    assertEquals(connection, back);
    assertEquals("http://db.example:19672", ((RabbitmqConnection) back).managementUrl());
  }

  @Test
  void equalsAndHashCode_valueSemantics() {
    RabbitmqConnection base = new RabbitmqConnection("amqp", "db.example", 15672, "kg_a", null);
    assertEquals(base, new RabbitmqConnection("amqp", "db.example", 15672, "kg_a", null));
    assertEquals(base.hashCode(), base.hashCode());
    assertNotEquals(base, new RabbitmqConnection("amqp", "db.example", 15672, "kg_b", null));
    assertNotEquals(base, new RabbitmqConnection("amqp", "db.example", 15672, "kg_a", "http://m"));
  }

  @Test
  void specModule_connectionType_andUrlsOfDelegate() {
    RabbitmqSpecModule module = new RabbitmqSpecModule();
    assertEquals(RabbitmqConnection.class, module.connectionType());
    RabbitmqConnection connection =
        new RabbitmqConnection("amqp", "db.example", 15672, "kg_x", null);
    SlotCredentials credentials = new SlotCredentials("ku_x", "pw", null);
    assertEquals(connection.deriveUrls(credentials), module.urlsOf(connection, credentials));
  }
}
