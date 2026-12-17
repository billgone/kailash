/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.audit.repository;

import jakarta.persistence.Table;
import java.time.Instant;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class AuditEventEntityTest {

  @Test
  void fields_roundTrip() {
    AuditEventEntity e = new AuditEventEntity();
    e.setEventType("ACQUIRE");
    e.setOccurredAt(Instant.parse("2026-09-02T10:00:00Z"));
    e.setOutcome("SUCCESS");
    e.setSlotId("slot-abc");
    e.setCategory("redis");
    e.setCallerApp("qc-e2e");
    e.setCallerRun("run-1");
    e.setOperator("it-runner");
    e.setTriggerSource("API");
    e.setDurationMs(120L);
    e.setResourceName("redis-db-1");
    e.setSnapshotId("snap-xyz");
    e.setSlotLifetimeMs(3600000L);
    e.setFailureReason(null);
    e.setDetailJson("{\"expiresAt\":\"2026-09-02T11:00:00Z\"}");
    e.setId(42L);
    e.setClientIp("192.0.2.10");
    assertThat(e.getId()).isEqualTo(42L);
    assertThat(e.getClientIp()).isEqualTo("192.0.2.10");
    assertThat(e.getEventType()).isEqualTo("ACQUIRE");
    assertThat(e.getCallerApp()).isEqualTo("qc-e2e");
    assertThat(e.getSlotLifetimeMs()).isEqualTo(3600000L);
    assertThat(e.getId()).isEqualTo(42L);
    assertThat(e.getClientIp()).isEqualTo("192.0.2.10");
  }

  @Test
  void table_annotation_hasSevenIndexes() {
    Table table = AuditEventEntity.class.getAnnotation(Table.class);
    assertThat(table.indexes()).hasSize(7);
    assertThat(table.indexes())
        .extracting(Index -> Index.name())
        .containsExactlyInAnyOrder(
            "idx_ka_audit_slot",
            "idx_ka_audit_caller",
            "idx_ka_audit_category_time",
            "idx_ka_audit_occurred_at",
            "idx_ka_audit_tenant",
            "idx_ka_audit_agent",
            "idx_ka_audit_owner_time");
  }
}
