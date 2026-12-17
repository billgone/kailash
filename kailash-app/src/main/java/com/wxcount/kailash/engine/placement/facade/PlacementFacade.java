/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.placement.facade;

import com.wxcount.kailash.engine.placement.PlacementProperties;
import com.wxcount.kailash.engine.placement.service.AffinityService;
import java.time.Instant;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

@Slf4j
@Component
public class PlacementFacade {

  private final AffinityService affinityService;
  private final PlacementProperties properties;

  public PlacementFacade(AffinityService affinityService, PlacementProperties properties) {
    this.affinityService = affinityService;
    this.properties = properties;
  }

  @Transactional
  public int sweepExpiredAffinity(Instant now) {
    Instant cutoff = now.minus(properties.getAffinityTtl());
    int deleted = affinityService.deleteExpiredBefore(cutoff);
    if (deleted > 0) {
      log.info(
          "[placement] affinity TTL sweep deleted {} expired records (ttl={}, cutoff={})",
          deleted,
          properties.getAffinityTtl(),
          cutoff);
    }
    return deleted;
  }
}
