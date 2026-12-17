/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.placement.scheduler;

import com.wxcount.kailash.engine.placement.PlacementProperties;
import com.wxcount.kailash.engine.placement.facade.PlacementFacade;
import java.time.Instant;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.SchedulingConfigurer;
import org.springframework.scheduling.config.ScheduledTaskRegistrar;
import org.springframework.stereotype.Component;

@Slf4j
@Component
public class AffinitySweeper implements SchedulingConfigurer {

  private final PlacementFacade placementFacade;
  private final PlacementProperties properties;

  public AffinitySweeper(PlacementFacade placementFacade, PlacementProperties properties) {
    this.placementFacade = placementFacade;
    this.properties = properties;
  }

  @Override
  public void configureTasks(ScheduledTaskRegistrar taskRegistrar) {
    taskRegistrar.addFixedDelayTask(this::sweepOnce, properties.getAffinityScanInterval());
    log.info(
        "[placement-affinity] registered TTL cleanup task, ttl={}, scan-interval={}",
        properties.getAffinityTtl(),
        properties.getAffinityScanInterval());
  }

  void sweepOnce() {
    try {
      placementFacade.sweepExpiredAffinity(Instant.now());
    } catch (Exception e) {
      log.error("[placement-affinity] sweep round failed unexpectedly", e);
    }
  }
}
