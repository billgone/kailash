/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.sdk.dto.audit;

import java.time.Instant;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class AuditStatsBucketTest {

  @Test
  void recordComponents() {
    Instant start = Instant.parse("2026-09-10T10:00:00Z");
    AuditStatsBucket bucket = new AuditStatsBucket(start, 5L, 1L, 4L, 2000L, 5000L, 8000L);
    assertEquals(start, bucket.bucketStart());
    assertEquals(5L, bucket.acquireCount());
    assertEquals(1L, bucket.acquireFailureCount());
    assertEquals(4L, bucket.releaseCount());
    assertEquals(2000L, bucket.avgLifetimeMs());
    assertEquals(5000L, bucket.maxLifetimeMs());
    assertEquals(8000L, bucket.totalLifetimeMs());
  }

  @Test
  void equality_sameValues() {
    Instant start = Instant.parse("2026-09-10T10:00:00Z");
    AuditStatsBucket a = new AuditStatsBucket(start, 1, 0, 1, 100, 100, 100);
    AuditStatsBucket b = new AuditStatsBucket(start, 1, 0, 1, 100, 100, 100);
    assertEquals(a, b);
    assertEquals(a.hashCode(), b.hashCode());
  }
}
