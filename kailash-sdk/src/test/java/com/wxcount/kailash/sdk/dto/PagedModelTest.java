/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.sdk.dto;

import java.util.List;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class PagedModelTest {

  @Test
  void pagedModelSlotView_components() {
    PageMetadata page = new PageMetadata(10, 0, 25L, 3L);
    SlotView slotView =
        new SlotView(
            "s1",
            "redis",
            "db0",
            null,
            null,
            null,
            SlotStatus.PROVISIONED,
            null,
            null,
            null,
            null,
            "alice",
            "Alice",
            "app",
            "run1",
            java.time.Instant.parse("2026-09-01T00:00:00Z"));
    PagedModelSlotView paged = new PagedModelSlotView(List.of(slotView), page);
    assertEquals(1, paged.content().size());
    assertEquals("s1", paged.content().get(0).slotId());
    assertEquals(10, paged.page().size());
  }

  @Test
  void pagedModelSnapshot_components() {
    PageMetadata page = new PageMetadata(5, 1, 12L, 3L);
    Snapshot snap =
        new Snapshot(
            "snap1",
            "s1",
            java.time.Instant.parse("2026-09-01T00:00:00Z"),
            true,
            null,
            null,
            null,
            null);
    PagedModelSnapshot paged = new PagedModelSnapshot(List.of(snap), page);
    assertEquals(1, paged.content().size());
    assertEquals("snap1", paged.content().get(0).snapshotId());
    assertEquals(1, paged.page().number());
  }

  @Test
  void pagedModelSlotView_emptyContent() {
    PagedModelSlotView paged = new PagedModelSlotView(List.of(), new PageMetadata(10, 0, 0L, 0L));
    assertEquals(0, paged.content().size());
    assertEquals(0L, paged.page().totalElements());
  }
}
