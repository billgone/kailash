/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.slot.repository;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;

@SuppressWarnings({"PMD.UnnecessaryConstructor", "PMD.UncommentedEmptyConstructor"})
@Entity
@Table(name = "ka_slot_stats_rollup_state")
public class SlotStatsRollupStateEntity {

  @Id
  @Column(columnDefinition = "integer")
  private Long id;

  @Column(nullable = false)
  private Instant lastAttemptedHour;

  public SlotStatsRollupStateEntity() {

  }

  public Long getId() {
    return id;
  }

  public void setId(Long id) {
    this.id = id;
  }

  public Instant getLastAttemptedHour() {
    return lastAttemptedHour;
  }

  public void setLastAttemptedHour(Instant lastAttemptedHour) {
    this.lastAttemptedHour = lastAttemptedHour;
  }
}
