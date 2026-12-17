/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.slot.repository;

import java.time.Instant;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface SlotStatsRollupStateRepository
    extends JpaRepository<SlotStatsRollupStateEntity, Long> {

  @Modifying(clearAutomatically = true, flushAutomatically = true)
  @Query(
      "update SlotStatsRollupStateEntity s set s.lastAttemptedHour = :hour"
          + " where s.id = :stateId and s.lastAttemptedHour = :prevHour")
  int claimHour(
      @Param("stateId") long stateId,
      @Param("prevHour") Instant prevHour,
      @Param("hour") Instant hour);
}
