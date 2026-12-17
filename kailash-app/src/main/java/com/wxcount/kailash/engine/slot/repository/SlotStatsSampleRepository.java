/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.slot.repository;

import java.time.Instant;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;

public interface SlotStatsSampleRepository
    extends JpaRepository<SlotStatsSampleEntity, Long>,
        JpaSpecificationExecutor<SlotStatsSampleEntity> {

  long deleteBySampledAtBefore(Instant cutoff);

  List<SlotStatsSampleEntity> findBySampledAtGreaterThanEqualAndSampledAtLessThan(
      Instant start, Instant end);
}
