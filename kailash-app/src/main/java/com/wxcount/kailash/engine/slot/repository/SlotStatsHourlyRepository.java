/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.slot.repository;

import java.time.Instant;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;

public interface SlotStatsHourlyRepository
    extends JpaRepository<SlotStatsHourlyEntity, Long>,
        JpaSpecificationExecutor<SlotStatsHourlyEntity> {

  long deleteByHourBucket(Instant hourBucket);

  List<SlotStatsHourlyEntity> findByHourBucket(Instant hourBucket);

  List<SlotStatsHourlyEntity> findByOwner(String owner);
}
