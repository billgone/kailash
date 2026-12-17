/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.sdk.dto.audit;

import com.wxcount.kailash.sdk.api.AuditApi;
import java.lang.reflect.Method;
import java.time.Instant;
import java.util.Arrays;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AuditDtoJsonTest {

  private final ObjectMapper mapper = new ObjectMapper();

  @Test
  @DisplayName("AuditEventView.detail serializes as structured JSON object, not an escaped string")
  void serializesDetailAsJsonObjectNotString() throws Exception {
    JsonNode detail = mapper.readTree("{\"seedSummary\":\"es\",\"docCount\":3}");
    AuditEventView view =
        new AuditEventView(
            1L,
            "PROVISION",
            Instant.parse("2026-09-02T10:15:30Z"),
            "SUCCESS",
            "slot-1",
            "elasticsearch",
            "tangka-it",
            "run-42",
            "root",
            "u7",
            "tenant-a",
            "agent-bob",
            "TENANT",
            "API",
            null,
            120L,
            "kg_ab12",
            null,
            null,
            detail);

    JsonNode tree = mapper.readTree(mapper.writeValueAsString(view));
    assertTrue(tree.get("detail").isObject(), "detail must serialize as a JSON object");
    assertEquals("es", tree.get("detail").get("seedSummary").asString());
    assertEquals(3, tree.get("detail").get("docCount").asInt());

    assertEquals("u7", tree.get("ownerUserId").asString());
    assertEquals("tenant-a", tree.get("tenantId").asString());
    assertEquals("agent-bob", tree.get("agentId").asString());
    assertEquals("TENANT", tree.get("executionPool").asString());

    AuditEventView back = mapper.readValue(mapper.writeValueAsString(view), AuditEventView.class);
    assertTrue(back.detail().isObject(), "detail must deserialize back as a JSON object");
    assertEquals(detail, back.detail());
  }

  @Test
  @DisplayName("nullable components (failureReason, buckets) are absent from JSON when null")
  void omitsNullableComponentsWhenNull() throws Exception {
    AuditEventView view =
        new AuditEventView(
            2L,
            "ACQUIRE",
            Instant.parse("2026-09-02T10:15:30Z"),
            "SUCCESS",
            "slot-2",
            "redis",
            null,
            null,
            "root",
            null,
            null,
            null,
            null,
            "API",
            null,
            null,
            null,
            null,
            null,
            null);
    JsonNode viewTree = mapper.readTree(mapper.writeValueAsString(view));
    assertFalse(viewTree.has("failureReason"), "failureReason=null must be omitted");
    assertFalse(viewTree.has("durationMs"), "durationMs=null must be omitted");
    assertFalse(viewTree.has("detail"), "detail=null must be omitted");
    assertFalse(viewTree.has("callerApp"), "callerApp=null must be omitted");

    assertFalse(viewTree.has("ownerUserId"), "ownerUserId=null must be omitted");
    assertFalse(viewTree.has("tenantId"), "tenantId=null must be omitted");
    assertFalse(viewTree.has("agentId"), "agentId=null must be omitted");
    assertFalse(viewTree.has("executionPool"), "executionPool=null must be omitted");

    AuditStatsGroup group = new AuditStatsGroup("redis", 4, 1, 3, 1000L, 2000L, 3000L, null);
    JsonNode groupTree = mapper.readTree(mapper.writeValueAsString(group));
    assertFalse(groupTree.has("buckets"), "buckets=null (all-time aggregate) must be omitted");
  }

  @Test
  @DisplayName("AuditApi.auditEvents parameter names match REST query parameter names exactly")
  void auditApiMethodParameterNamesMatchRestParams() {
    Method auditEvents =
        Arrays.stream(AuditApi.class.getDeclaredMethods())
            .filter(m -> m.getName().equals("auditEvents"))
            .findFirst()
            .orElseThrow(() -> new AssertionError("AuditApi.auditEvents method not found"));
    List<String> names = Arrays.stream(auditEvents.getParameters()).map(p -> p.getName()).toList();
    assertEquals(
        List.of(
            "slotId",
            "callerApp",
            "callerRun",
            "category",
            "operator",
            "eventType",
            "outcome",
            "triggerSource",
            "from",
            "to",
            "page",
            "size",
            "sort"),
        names,
        "parameter names/order must match kailash/docs/superpowers/specs/2026-09-02-kailash-acquire-release-audit-design.md §5.1 REST query params (generator takes them"
            + " from controller @RequestParam names)");
  }
}
