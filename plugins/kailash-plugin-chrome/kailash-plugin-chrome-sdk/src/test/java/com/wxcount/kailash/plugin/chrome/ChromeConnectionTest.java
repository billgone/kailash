/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.chrome;

import com.fasterxml.jackson.annotation.JsonTypeName;
import com.wxcount.kailash.sdk.dto.ResourceConnection;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.ObjectMapper;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotEquals;

class ChromeConnectionTest {

  private static final String PATH = "/api/slots/slot-abc/cdp";

  @Test
  void urls_wsIsHttpWithSchemeSwapped_pathKept() {
    ChromeConnection connection = new ChromeConnection("http", "db.example", 18081, PATH);
    Map<String, String> urls = connection.deriveUrls(null);

    assertEquals(List.of("http", "ws"), List.copyOf(urls.keySet()));
    assertEquals("http://db.example:18081" + PATH, urls.get("http"));
    assertEquals("ws://db.example:18081" + PATH, urls.get("ws"));
    assertEquals(PATH, connection.path());
  }

  @Test
  void urls_httpsScheme_swapsToWss() {
    ChromeConnection connection = new ChromeConnection("https", "db.example", 18081, PATH);
    Map<String, String> urls = connection.deriveUrls(null);
    assertEquals("https://db.example:18081" + PATH, urls.get("http"));
    assertEquals("wss://db.example:18081" + PATH, urls.get("ws"));
  }

  @Test
  void categoryAndJsonTypeName_match() {
    ChromeConnection connection = new ChromeConnection("http", "db.example", 18081, PATH);
    assertEquals("chrome", connection.category());
    assertEquals("chrome", connection.getClass().getAnnotation(JsonTypeName.class).value());
  }

  @Test
  void jsonRoundTrip_toConcreteSubclass() {
    ObjectMapper mapper =
        new ObjectMapper().rebuild().registerSubtypes(ChromeConnection.class).build();
    ChromeConnection connection = new ChromeConnection("http", "db.example", 18081, PATH);
    ResourceConnection back =
        mapper.readValue(mapper.writeValueAsString(connection), ResourceConnection.class);
    assertInstanceOf(ChromeConnection.class, back);
    assertEquals(connection, back);
    assertEquals(PATH, ((ChromeConnection) back).path());
  }

  @Test
  void equalsAndHashCode_valueSemantics() {
    ChromeConnection base = new ChromeConnection("http", "db.example", 18081, PATH);
    assertEquals(base, new ChromeConnection("http", "db.example", 18081, PATH));
    assertEquals(base.hashCode(), base.hashCode());
    assertNotEquals(base, new ChromeConnection("http", "db.example", 18081, "/api/slots/x/cdp"));
    assertNotEquals(base, new ChromeConnection("https", "db.example", 18081, PATH));
  }

  @Test
  void specModule_connectionType_andUrlsOfDelegate() {
    ChromeSpecModule module = new ChromeSpecModule();
    assertEquals(ChromeConnection.class, module.connectionType());
    ChromeConnection connection = new ChromeConnection("http", "db.example", 18081, PATH);
    assertEquals(connection.deriveUrls(null), module.urlsOf(connection, null));
  }
}
