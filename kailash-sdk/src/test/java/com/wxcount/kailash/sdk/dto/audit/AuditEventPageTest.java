/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.sdk.dto.audit;

import java.util.List;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class AuditEventPageTest {

  @Test
  void recordComponents() {
    AuditEventView view =
        new AuditEventView(
            1L,
            "ACQUIRE",
            java.time.Instant.parse("2026-09-10T10:00:00Z"),
            "SUCCESS",
            "slot-1",
            "redis",
            "app",
            "run1",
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
    AuditEventPage page = new AuditEventPage(List.of(view), 0, 20, 42L);
    assertEquals(1, page.items().size());
    assertEquals(0, page.page());
    assertEquals(20, page.size());
    assertEquals(42L, page.total());
  }

  @Test
  void emptyPage() {
    AuditEventPage page = new AuditEventPage(List.of(), 0, 20, 0L);
    assertEquals(0, page.items().size());
    assertEquals(0L, page.total());
  }
}
