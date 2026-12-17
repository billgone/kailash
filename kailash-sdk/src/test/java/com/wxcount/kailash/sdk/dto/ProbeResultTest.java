/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.sdk.dto;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class ProbeResultTest {

  @Test
  void healthProbe_components() {
    Instant probed = Instant.parse("2026-09-10T12:00:00Z");
    ProbeResult.HealthProbe health =
        new ProbeResult.HealthProbe("s1", SlotStatus.PROVISIONED, "green", probed);
    assertEquals("s1", health.slotId());
    assertEquals(SlotStatus.PROVISIONED, health.status());
    assertEquals("green", health.healthDetail());
    assertEquals(probed, health.probedAt());
  }

  @Test
  void logsProbe_components() {
    List<Map<String, Object>> entries =
        List.of(Map.of("timestamp", "2026-09-10T10:00:00Z", "level", "INFO", "message", "started"));
    ProbeResult.LogsProbe logs = new ProbeResult.LogsProbe("s1", 0, 20, 100L, entries);
    assertEquals("s1", logs.slotId());
    assertEquals(0, logs.page());
    assertEquals(20, logs.size());
    assertEquals(100L, logs.total());
    assertEquals(1, logs.entries().size());
    assertEquals("started", logs.entries().get(0).get("message"));
  }

  @Test
  void statsProbe_components() {
    Map<String, Object> extra = Map.of("mapping", "properties:5");
    ProbeResult.StatsProbe stats = new ProbeResult.StatsProbe("s1", 5000L, "1.2gb", extra);
    assertEquals("s1", stats.slotId());
    assertEquals(5000L, stats.docCount());
    assertEquals("1.2gb", stats.sizeBytes());
    assertEquals(extra, stats.extra());
  }

  @Test
  void healthProbe_equality() {
    Instant probed = Instant.parse("2026-09-10T12:00:00Z");
    ProbeResult.HealthProbe a =
        new ProbeResult.HealthProbe("s1", SlotStatus.PROVISIONED, "green", probed);
    ProbeResult.HealthProbe b =
        new ProbeResult.HealthProbe("s1", SlotStatus.PROVISIONED, "green", probed);
    assertEquals(a, b);
    assertEquals(a.hashCode(), b.hashCode());
  }
}
