/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.mysql;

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
import static org.junit.jupiter.api.Assertions.assertTrue;

class MysqlConnectionTest {

  @Test
  void urls_sevenKeys_fullStrings_inOrder() {
    MysqlConnection connection = new MysqlConnection("mysql", "db.example", 13306, "kg_a1b2c3d4");
    Map<String, String> urls =
        connection.deriveUrls(new SlotCredentials("ku_x", "p@ss word", null));

    assertEquals(
        List.of(
            "jdbc",
            "jdbcAuth",
            "mysql",
            "mysqlAuth",
            "sqlalchemyPymysql",
            "sqlalchemyMysqldb",
            "sqlalchemyMysqlconnector"),
        List.copyOf(urls.keySet()));
    assertEquals("jdbc:mysql://db.example:13306/kg_a1b2c3d4", urls.get("jdbc"));
    assertEquals(
        "jdbc:mysql://ku_x:p%40ss%20word@db.example:13306/kg_a1b2c3d4", urls.get("jdbcAuth"));
    assertEquals("mysql://db.example:13306/kg_a1b2c3d4", urls.get("mysql"));
    assertEquals("mysql://ku_x:p%40ss%20word@db.example:13306/kg_a1b2c3d4", urls.get("mysqlAuth"));
    assertEquals("mysql+pymysql://db.example:13306/kg_a1b2c3d4", urls.get("sqlalchemyPymysql"));
    assertEquals("mysql+mysqldb://db.example:13306/kg_a1b2c3d4", urls.get("sqlalchemyMysqldb"));
    assertEquals(
        "mysql+mysqlconnector://db.example:13306/kg_a1b2c3d4",
        urls.get("sqlalchemyMysqlconnector"));
  }

  @Test
  void urls_tokenCredentials_noAuthKeys() {
    MysqlConnection connection = new MysqlConnection("mysql", "db.example", 13306, "kg_x");
    Map<String, String> urls = connection.deriveUrls(new SlotCredentials(null, null, "jwt"));
    assertEquals(5, urls.size());
    assertFalse(String.valueOf(urls).contains("jwt"));
    assertFalse(urls.containsKey("jdbcAuth"));
    assertFalse(urls.containsKey("mysqlAuth"));
  }

  @Test
  void urls_nullCredentials_noAuthKeys() {
    MysqlConnection connection = new MysqlConnection("mysql", "db.example", 13306, "kg_x");
    Map<String, String> urls = connection.deriveUrls(null);
    assertEquals(5, urls.size());
    assertEquals("jdbc:mysql://db.example:13306/kg_x", urls.get("jdbc"));
    assertEquals("mysql://db.example:13306/kg_x", urls.get("mysql"));
  }

  @Test
  void categoryAndJsonTypeName_match() {
    MysqlConnection connection = new MysqlConnection("mysql", "db.example", 13306, "kg_x");
    assertEquals("mysql", connection.category());
    assertEquals("mysql", connection.getClass().getAnnotation(JsonTypeName.class).value());
    assertEquals("kg_x", connection.database());
  }

  @Test
  void jsonRoundTrip_toConcreteSubclass() {
    ObjectMapper mapper =
        new ObjectMapper().rebuild().registerSubtypes(MysqlConnection.class).build();
    MysqlConnection connection = new MysqlConnection("mysql", "db.example", 13306, "kg_a1b2c3d4");
    ResourceConnection back =
        mapper.readValue(mapper.writeValueAsString(connection), ResourceConnection.class);
    assertInstanceOf(MysqlConnection.class, back);
    assertEquals(connection, back);
    assertEquals("kg_a1b2c3d4", ((MysqlConnection) back).database());
  }

  @Test
  void equalsAndHashCode_valueSemantics() {
    MysqlConnection base = new MysqlConnection("mysql", "db.example", 13306, "kg_a");
    assertEquals(base, new MysqlConnection("mysql", "db.example", 13306, "kg_a"));
    assertEquals(base.hashCode(), base.hashCode());
    assertNotEquals(base, new MysqlConnection("mysql", "db.example", 13306, "kg_b"));
    assertNotEquals(base, new MysqlConnection("mysql", "db.example", 13307, "kg_a"));
    assertTrue(base.equals(new MysqlConnection("mysql", "db.example", 13306, "kg_a")));
  }

  @Test
  void specModule_connectionType_andUrlsOfDelegate() {
    MysqlSpecModule module = new MysqlSpecModule();
    assertEquals(MysqlConnection.class, module.connectionType());
    MysqlConnection connection = new MysqlConnection("mysql", "db.example", 13306, "kg_x");
    SlotCredentials credentials = new SlotCredentials("ku_x", "pw", null);
    assertEquals(connection.deriveUrls(credentials), module.urlsOf(connection, credentials));
  }
}
