/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.slot.scheduler;

import com.wxcount.kailash.engine.slot.SlotStatsProperties;
import com.wxcount.kailash.engine.slot.facade.SlotStatsFacade;
import java.time.Duration;
import java.time.Instant;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.SchedulingConfigurer;
import org.springframework.scheduling.config.ScheduledTaskRegistrar;
import org.springframework.stereotype.Component;

@Slf4j
@Component
public class SlotStatsRetentionCleaner implements SchedulingConfigurer {

  private final SlotStatsFacade slotStatsFacade;
  private final SlotStatsProperties properties;

  public SlotStatsRetentionCleaner(
      SlotStatsFacade slotStatsFacade, SlotStatsProperties properties) {
    this.slotStatsFacade = slotStatsFacade;
    this.properties = properties;
  }

  @Override
  public void configureTasks(ScheduledTaskRegistrar taskRegistrar) {

    if (properties.getRetention().compareTo(Duration.ZERO) <= 0) {
      log.info(
          "[slot-stats-retention] retention={} (permanent), no cleanup task registered",
          properties.getRetention());
      return;
    }
    taskRegistrar.addFixedDelayTask(this::sweepOnce, properties.getRetentionScanInterval());
    log.info(
        "[slot-stats-retention] registered cleanup task, retention={}, scan-interval={}",
        properties.getRetention(),
        properties.getRetentionScanInterval());
  }

  public void sweepOnce() {
    try {
      Instant cutoff = Instant.now().minus(properties.getRetention());
      long deleted = slotStatsFacade.sweepRetention(cutoff);
      log.info(
          "[slot-stats-retention] deleted {} expired slot-stats samples (cutoff={})",
          deleted,
          cutoff);
    } catch (Exception e) {
      log.error("[slot-stats-retention] sweep round failed unexpectedly", e);
    }
  }
}
