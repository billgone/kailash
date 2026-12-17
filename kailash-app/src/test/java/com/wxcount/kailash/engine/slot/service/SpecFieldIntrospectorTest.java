/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.slot.service;

import com.wxcount.kailash.plugin.es.EsSlotSpec;
import com.wxcount.kailash.plugin.pg.PgSlotSpec;
import com.wxcount.kailash.plugin.redis.RedisSlotSpec;
import com.wxcount.kailash.sdk.dto.SpecFieldDoc;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SpecFieldIntrospectorTest {

  private static Map<String, SpecFieldDoc> byName(List<SpecFieldDoc> fields) {
    return fields.stream().collect(Collectors.toMap(SpecFieldDoc::name, Function.identity()));
  }

  @Test
  void pgSlotSpecFields() {
    Map<String, SpecFieldDoc> fields = byName(SpecFieldIntrospector.introspect(PgSlotSpec.class));

    assertTrue(
        fields.get("timeoutSeconds").required(), "timeoutSeconds should be required (@NotNull)");
    assertEquals("integer", fields.get("timeoutSeconds").jsonType());
    assertTrue(fields.get("callerApp").required(), "callerApp should be required (@NotBlank)");
    assertEquals("string", fields.get("callerApp").jsonType());
    assertFalse(fields.get("requestedCredentials").required(), "requestedCredentials is optional");
    assertEquals("object", fields.get("requestedCredentials").jsonType());
    assertFalse(fields.get("precreateResource").required());
    assertEquals("boolean", fields.get("precreateResource").jsonType());
    assertFalse(fields.get("version").required());

    assertTrue(
        fields.get("schemaSuffix").required(), "schemaSuffix should be required (@NotBlank)");
    assertEquals("string", fields.get("schemaSuffix").jsonType());
    assertFalse(fields.get("createSchemaPrivilege").required());
    assertEquals("boolean", fields.get("createSchemaPrivilege").jsonType());

    List<String> names =
        SpecFieldIntrospector.introspect(PgSlotSpec.class).stream()
            .map(SpecFieldDoc::name)
            .toList();
    assertTrue(
        names.indexOf("timeoutSeconds") < names.indexOf("schemaSuffix"),
        "base-class fields should come before subclass fields");
  }

  @Test
  void esSlotSpecJsonNodeFieldIsObject() {
    Map<String, SpecFieldDoc> fields = byName(SpecFieldIntrospector.introspect(EsSlotSpec.class));
    assertEquals("object", fields.get("indexConfig").jsonType(), "a JsonNode field maps to object");
    assertFalse(fields.get("indexSuffix").required(), "indexSuffix is optional");
  }

  @Test
  void redisSlotSpecNoExtraFields() {
    Map<String, SpecFieldDoc> fields =
        byName(SpecFieldIntrospector.introspect(RedisSlotSpec.class));
    assertFalse(fields.containsKey("schemaSuffix"), "redis has no pg fields");
    assertTrue(fields.containsKey("seed"), "the seed field is present");
    assertEquals("object", fields.get("seed").jsonType());
  }

  @Test
  void descriptionFromSchemaAnnotation() {
    Map<String, SpecFieldDoc> fields = byName(SpecFieldIntrospector.introspect(PgSlotSpec.class));

    assertFalse(
        fields.get("precreateResource").description().isBlank(),
        "@Schema(description) should be read");

    assertFalse(
        fields.get("timeoutSeconds").description().isBlank(),
        "base-class field descriptions should be filled in");
    assertFalse(
        fields.get("schemaSuffix").description().isBlank(),
        "pg-specific field descriptions should be filled in");
  }
}
