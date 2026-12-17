/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.sdk.dto;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class PageMetadataTest {

  @Test
  void recordComponents() {
    PageMetadata page = new PageMetadata(20, 0, 100L, 5L);
    assertEquals(20, page.size());
    assertEquals(0, page.number());
    assertEquals(100L, page.totalElements());
    assertEquals(5L, page.totalPages());
  }

  @Test
  void equality_sameValues() {
    PageMetadata a = new PageMetadata(10, 1, 50L, 5L);
    PageMetadata b = new PageMetadata(10, 1, 50L, 5L);
    assertEquals(a, b);
    assertEquals(a.hashCode(), b.hashCode());
  }
}
