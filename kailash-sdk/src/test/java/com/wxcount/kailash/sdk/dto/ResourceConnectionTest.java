/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.sdk.dto;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ResourceConnectionTest {

  private final ObjectMapper mapper =
      JsonMapper.builder().registerSubtypes(SdkTestConnection.class).build();

  @Test
  @DisplayName("序列化写出 category 判别名 + 通用三字段 + category 专属字段（Jackson 3 默认按属性名排序）")
  void serializesDiscriminatorAndFields() {
    ResourceConnection connection =
        new SdkTestConnection("postgresql", "10.0.0.8", 15432, "kailash");
    String json = mapper.writeValueAsString(connection);
    assertEquals(
        "{\"category\":\"sdk-test\",\"database\":\"kailash\",\"host\":\"10.0.0.8\","
            + "\"port\":15432,\"scheme\":\"postgresql\"}",
        json);
  }

  @Test
  @DisplayName("完整字段往返：按基类读回具体子类，逐字段相等")
  void roundTripToConcreteSubclass() {
    ResourceConnection original = new SdkTestConnection("postgresql", "10.0.0.8", 15432, "kailash");
    ResourceConnection back =
        mapper.readValue(mapper.writeValueAsString(original), ResourceConnection.class);
    assertEquals(SdkTestConnection.class, back.getClass());
    assertEquals("sdk-test", back.category());
    assertEquals("postgresql", back.scheme());
    assertEquals("10.0.0.8", back.host());
    assertEquals(15432, back.port());
    assertEquals("kailash", ((SdkTestConnection) back).database());
  }

  @Test
  @DisplayName("demo 形态：通用三字段全 null（无网络资源），往返不丢判别名")
  void nullBaseFieldsRoundTrip() {
    ResourceConnection original = new SdkTestConnection("mem");
    String json = mapper.writeValueAsString(original);
    assertTrue(json.contains("\"category\":\"sdk-test\""));
    ResourceConnection back = mapper.readValue(json, ResourceConnection.class);
    assertNull(back.scheme());
    assertNull(back.host());
    assertNull(back.port());
    assertEquals("mem", ((SdkTestConnection) back).database());
  }

  @Test
  @DisplayName("按名分派：category=sdk-test 的报文反序列化为注册的子类")
  void deserializesByDiscriminatorName() {
    ResourceConnection back =
        mapper.readValue(
            "{\"category\":\"sdk-test\",\"scheme\":\"postgresql\",\"host\":\"h\","
                + "\"port\":15432,\"database\":\"db1\"}",
            ResourceConnection.class);
    assertEquals(SdkTestConnection.class, back.getClass());
    assertEquals(15432, back.port());
    assertEquals("db1", ((SdkTestConnection) back).database());
  }
}
