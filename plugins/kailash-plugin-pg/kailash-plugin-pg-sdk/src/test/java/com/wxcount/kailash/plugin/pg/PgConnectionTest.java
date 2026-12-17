/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.pg;

import com.fasterxml.jackson.annotation.JsonTypeName;
import com.wxcount.kailash.sdk.dto.ResourceConnection;
import com.wxcount.kailash.sdk.dto.SlotCredentials;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import org.junit.jupiter.api.Test;
import org.postgresql.Driver;
import tools.jackson.databind.ObjectMapper;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PgConnectionTest {

  private static final String OPTIONS = "options=-c%20search_path%3Dkg_a1b2c3d4_demo%2Cpublic";

  @Test
  void urls_sixKeys_fullStrings_inOrder() {
    PgConnection connection =
        new PgConnection(
            "postgresql", "db.example", 15432, "kailash", "kg_a1b2c3d4_demo,public", null);
    Map<String, String> urls =
        connection.deriveUrls(new SlotCredentials("ku_x", "p@ss word", null));

    assertEquals(
        List.of(
            "jdbc", "jdbcAuth", "libpq", "libpqAuth", "sqlalchemyPsycopg2", "sqlalchemyPsycopg"),
        List.copyOf(urls.keySet()));
    assertEquals("jdbc:postgresql://db.example:15432/kailash?" + OPTIONS, urls.get("jdbc"));
    assertEquals(
        "jdbc:postgresql://db.example:15432/kailash"
            + "?user=ku_x&password=p%40ss%20word&"
            + OPTIONS,
        urls.get("jdbcAuth"));
    assertEquals("postgresql://db.example:15432/kailash?" + OPTIONS, urls.get("libpq"));
    assertEquals(
        "postgresql://ku_x:p%40ss%20word@db.example:15432/kailash?" + OPTIONS,
        urls.get("libpqAuth"));
    assertEquals(
        "postgresql+psycopg2://db.example:15432/kailash?" + OPTIONS,
        urls.get("sqlalchemyPsycopg2"));
    assertEquals(
        "postgresql+psycopg://db.example:15432/kailash?" + OPTIONS, urls.get("sqlalchemyPsycopg"));
  }

  @Test
  void urls_tokenCredentials_noAuthKeys() {
    PgConnection connection =
        new PgConnection("postgresql", "db.example", 15432, "kailash", "kg_x,public", null);
    Map<String, String> urls = connection.deriveUrls(new SlotCredentials(null, null, "jwt"));
    assertEquals(
        List.of("jdbc", "libpq", "sqlalchemyPsycopg2", "sqlalchemyPsycopg"),
        List.copyOf(urls.keySet()));
    assertFalse(String.valueOf(urls).contains("jwt"));
  }

  @Test
  void urls_nullCredentials_noAuthKeys() {
    PgConnection connection =
        new PgConnection("postgresql", "db.example", 15432, "kailash", "kg_x,public", null);
    Map<String, String> urls = connection.deriveUrls(null);
    assertEquals(4, urls.size());
    assertEquals(
        "jdbc:postgresql://db.example:15432/kailash?options=-c%20search_path%3Dkg_x%2Cpublic",
        urls.get("jdbc"));
  }

  @Test
  void urls_instanceParametersKept_beforeSlotOptions() {
    Map<String, String> parameters = new LinkedHashMap<>();
    parameters.put("sslmode", "require");
    PgConnection connection =
        new PgConnection(
            "postgresql", "db.example", 15432, "kailash", "kg_a1b2c3d4_demo,public", parameters);
    Map<String, String> urls = connection.deriveUrls(new SlotCredentials("ku_x", "pw", null));

    assertEquals(
        "jdbc:postgresql://db.example:15432/kailash" + "?sslmode=require&" + OPTIONS,
        urls.get("jdbc"));
    assertTrue(
        urls.get("jdbc").indexOf("sslmode=") < urls.get("jdbc").indexOf("options="),
        "实例参数必须输出在 slot options 之前: " + urls.get("jdbc"));
    assertEquals(
        "jdbc:postgresql://db.example:15432/kailash"
            + "?user=ku_x&password=pw&sslmode=require&"
            + OPTIONS,
        urls.get("jdbcAuth"));
    assertEquals(
        "postgresql://db.example:15432/kailash?sslmode=require&" + OPTIONS, urls.get("libpq"));
  }

  @Test
  void urls_noSearchPath_noOptionsParameter() {
    Map<String, String> parameters = new LinkedHashMap<>();
    parameters.put("sslmode", "require");
    PgConnection connection =
        new PgConnection("postgresql", "db.example", 15432, "kailash", null, parameters);
    Map<String, String> urls = connection.deriveUrls(null);
    assertEquals("jdbc:postgresql://db.example:15432/kailash?sslmode=require", urls.get("jdbc"));

    PgConnection bare = new PgConnection("postgresql", "db.example", 15432, "kailash", null, null);
    assertEquals("jdbc:postgresql://db.example:15432/kailash", bare.deriveUrls(null).get("jdbc"));
  }

  @Test
  void jdbcAuth_pgjdbcParseUrl_readsCredentialsAndOptions() throws Exception {
    PgConnection connection =
        new PgConnection(
            "postgresql", "db.example", 15432, "kailash", "kg_a1b2c3d4_demo,public", null);
    String jdbcAuth =
        connection.deriveUrls(new SlotCredentials("ku_x", "p@ss word", null)).get("jdbcAuth");

    Properties props = Driver.parseURL(jdbcAuth, null);
    assertEquals("ku_x", props.getProperty("user"));
    assertEquals("p@ss word", props.getProperty("password"));
    assertEquals("-c search_path=kg_a1b2c3d4_demo,public", props.getProperty("options"));
    assertEquals("kailash", props.getProperty("PGDBNAME"));

    String jdbc = connection.deriveUrls(new SlotCredentials("ku_x", "p@ss word", null)).get("jdbc");
    Properties plain = Driver.parseURL(jdbc, null);
    assertEquals("-c search_path=kg_a1b2c3d4_demo,public", plain.getProperty("options"));
    assertFalse(plain.containsKey("user"));
    assertFalse(plain.containsKey("password"));
  }

  @Test
  void categoryAndJsonTypeName_match() {
    PgConnection connection =
        new PgConnection("postgresql", "db.example", 15432, "kailash", null, null);
    assertEquals("postgresql", connection.category());
    assertEquals("postgresql", connection.getClass().getAnnotation(JsonTypeName.class).value());
  }

  @Test
  void jsonRoundTrip_toConcreteSubclass() {
    ObjectMapper mapper = new ObjectMapper().rebuild().registerSubtypes(PgConnection.class).build();
    PgConnection connection =
        new PgConnection(
            "postgresql",
            "db.example",
            15432,
            "kailash",
            "kg_x,public",
            Map.of("sslmode", "require"));
    ResourceConnection back =
        mapper.readValue(mapper.writeValueAsString(connection), ResourceConnection.class);
    assertInstanceOf(PgConnection.class, back);
    assertEquals(connection, back);
    assertEquals("require", ((PgConnection) back).parameters().get("sslmode"));
  }

  @Test
  void equalsAndHashCode_valueSemantics() {
    PgConnection base =
        new PgConnection("postgresql", "db.example", 15432, "kailash", "kg_x,public", null);
    assertEquals(
        base, new PgConnection("postgresql", "db.example", 15432, "kailash", "kg_x,public", null));
    assertEquals(base.hashCode(), base.hashCode());
    assertNotEquals(
        base, new PgConnection("postgresql", "db.example", 15432, "kailash", "other,public", null));
    assertNotEquals(
        base, new PgConnection("postgresql", "db.example", 15432, "kailash", null, null));
    assertNotEquals(base, null);
    assertFalse(base.equals("postgresql://db.example:15432/kailash"));
  }

  @Test
  void specModule_connectionType_andUrlsOfDelegate() {
    PgSpecModule module = new PgSpecModule();
    assertEquals(PgConnection.class, module.connectionType());
    PgConnection connection =
        new PgConnection("postgresql", "db.example", 15432, "kailash", "kg_x,public", null);
    SlotCredentials credentials = new SlotCredentials("ku_x", "pw", null);
    assertEquals(connection.deriveUrls(credentials), module.urlsOf(connection, credentials));

    ResourceConnection foreign =
        new ResourceConnection(null, null, null) {
          @Override
          public String category() {
            return "other";
          }
        };
    assertThrows(ClassCastException.class, () -> module.urlsOf(foreign, null));
  }
}
