/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.audit.scheduler;

import com.wxcount.kailash.engine.audit.AuditRetentionProperties;
import com.wxcount.kailash.engine.audit.facade.AuditFacade;
import java.time.Instant;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.SchedulingConfigurer;
import org.springframework.scheduling.config.ScheduledTaskRegistrar;
import org.springframework.stereotype.Component;

@Slf4j
@Component
public class AuditRetentionCleaner implements SchedulingConfigurer {

  private final AuditFacade auditFacade;
  private final AuditRetentionProperties properties;

  public AuditRetentionCleaner(AuditFacade auditFacade, AuditRetentionProperties properties) {
    this.auditFacade = auditFacade;
    this.properties = properties;
  }

  @Override
  public void configureTasks(ScheduledTaskRegistrar taskRegistrar) {

    if (properties.getRetention().compareTo(java.time.Duration.ZERO) <= 0) {
      log.info(
          "[audit-retention] retention={} (permanent), no cleanup task registered",
          properties.getRetention());
      return;
    }
    taskRegistrar.addFixedDelayTask(this::sweepOnce, properties.getRetentionScanInterval());
    log.info(
        "[audit-retention] registered cleanup task, retention={}, scan-interval={}",
        properties.getRetention(),
        properties.getRetentionScanInterval());
  }

  public void sweepOnce() {
    try {
      Instant cutoff = Instant.now().minus(properties.getRetention());
      long deleted = auditFacade.sweepRetention(cutoff);
      log.info("[audit-retention] deleted {} expired audit events (cutoff={})", deleted, cutoff);
    } catch (Exception e) {
      log.error("[audit-retention] sweep round failed unexpectedly", e);
    }
  }
}
