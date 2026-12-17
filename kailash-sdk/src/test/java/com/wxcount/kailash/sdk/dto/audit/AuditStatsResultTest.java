/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.sdk.dto.audit;

import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AuditStatsResultTest {

  private final ObjectMapper mapper = new ObjectMapper();

  @Test
  void recordComponents() {
    Instant from = Instant.parse("2026-09-01T00:00:00Z");
    Instant to = Instant.parse("2026-09-10T00:00:00Z");
    AuditStatsGroup group = new AuditStatsGroup("redis", 10, 2, 8, 3000L, 6000L, 24000L, null);
    AuditStatsResult result =
        new AuditStatsResult("category", from, to, Granularity.DAY, List.of(group));
    assertEquals("category", result.groupBy());
    assertEquals(from, result.from());
    assertEquals(to, result.to());
    assertEquals(Granularity.DAY, result.granularity());
    assertEquals(1, result.groups().size());
    assertEquals("redis", result.groups().get(0).key());
  }

  @Test
  void nullEchoFields_omittedFromJson() throws Exception {
    AuditStatsResult result = new AuditStatsResult("category", null, null, null, List.of());
    JsonNode tree = mapper.readTree(mapper.writeValueAsString(result));
    assertFalse(tree.has("from"), "from=null must be omitted");
    assertFalse(tree.has("to"), "to=null must be omitted");
    assertFalse(tree.has("granularity"), "granularity=null must be omitted");
    assertTrue(tree.has("groupBy"));
    assertTrue(tree.has("groups"));
  }

  @Test
  void equality_sameValues() {
    AuditStatsResult a = new AuditStatsResult("category", null, null, null, List.of());
    AuditStatsResult b = new AuditStatsResult("category", null, null, null, List.of());
    assertEquals(a, b);
    assertEquals(a.hashCode(), b.hashCode());
  }
}
