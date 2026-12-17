/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.slot.scheduler;

import com.wxcount.kailash.engine.slot.SlotStatsProperties;
import com.wxcount.kailash.engine.slot.facade.SlotStatsFacade;
import com.wxcount.kailash.engine.slot.repository.SlotStatsRollupStateEntity;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.scheduling.annotation.SchedulingConfigurer;
import org.springframework.scheduling.config.ScheduledTaskRegistrar;
import org.springframework.stereotype.Component;

@Slf4j
@Component
public class SlotStatsRollupScheduler implements SchedulingConfigurer {

  static final int MAX_CATCHUP_HOURS = 48;

  private static final Duration ONE_HOUR = Duration.ofHours(1);

  private final SlotStatsFacade slotStatsFacade;
  private final SlotStatsProperties properties;
  private final Clock clock;

  @Autowired
  public SlotStatsRollupScheduler(SlotStatsFacade slotStatsFacade, SlotStatsProperties properties) {
    this(slotStatsFacade, properties, Clock.systemUTC());
  }

  SlotStatsRollupScheduler(
      SlotStatsFacade slotStatsFacade, SlotStatsProperties properties, Clock clock) {
    this.slotStatsFacade = slotStatsFacade;
    this.properties = properties;
    this.clock = clock;
  }

  @Override
  public void configureTasks(ScheduledTaskRegistrar taskRegistrar) {
    taskRegistrar.addFixedDelayTask(this::rollupOnce, properties.getRollupInterval());
    log.info(
        "[slot-stats-rollup] registered rollup task, rollup-interval={}",
        properties.getRollupInterval());
  }

  public void rollupOnce() {
    try {
      Instant lastCompletedHour = clock.instant().truncatedTo(ChronoUnit.HOURS).minus(ONE_HOUR);
      SlotStatsRollupStateEntity state = slotStatsFacade.readRollupState();
      if (state == null) {

        Instant firstAnchor = lastCompletedHour.minus(ONE_HOUR);
        slotStatsFacade.initRollupState(firstAnchor);
        log.info(
            "[slot-stats-rollup] state row initialized at {} (hours before it are not backfilled,"
                + " deployment hour included)",
            firstAnchor);
        return;
      }

      Instant start = state.getLastAttemptedHour().plus(ONE_HOUR);
      long pendingHours = Duration.between(start, lastCompletedHour).toHours() + 1;
      if (pendingHours <= 0) {
        if (log.isDebugEnabled()) {
          log.debug(
              "[slot-stats-rollup] nothing pending (watermark={})", state.getLastAttemptedHour());
        }
        return;
      }

      Instant end = lastCompletedHour;
      if (pendingHours > MAX_CATCHUP_HOURS) {

        end = start.plus(MAX_CATCHUP_HOURS - 1L, ChronoUnit.HOURS);
        log.warn(
            "[slot-stats-rollup] rollup behind by {} hours (watermark={}); catching up only {}"
                + " hours this round ({})",
            pendingHours,
            state.getLastAttemptedHour(),
            MAX_CATCHUP_HOURS,
            start);
      }
      warnRetentionGap(start, end);

      int processed = 0;
      for (Instant hour = start; !hour.isAfter(end); hour = hour.plus(ONE_HOUR)) {
        if (!slotStatsFacade.rollupHour(hour)) {
          log.info(
              "[slot-stats-rollup] hour {} claimed by another instance, stopping this round"
                  + " (processed={})",
              hour,
              processed);
          return;
        }
        processed++;
      }
      log.info(
          "[slot-stats-rollup] round done: processed {} hours ({} .. {}]",
          processed,
          start.minus(ONE_HOUR),
          end);
    } catch (Exception e) {
      log.error("[slot-stats-rollup] rollup round failed unexpectedly", e);
    }
  }

  private void warnRetentionGap(Instant start, Instant end) {
    Duration retention = properties.getRetention();
    if (retention == null || retention.compareTo(Duration.ZERO) <= 0) {
      return;
    }
    Instant retentionCutoff = clock.instant().minus(retention);
    long gapHours = 0;
    Instant firstGapHour = null;
    Instant lastGapHour = null;
    for (Instant hour = start; !hour.isAfter(end); hour = hour.plus(ONE_HOUR)) {
      if (hour.plus(ONE_HOUR).compareTo(retentionCutoff) <= 0) {
        gapHours++;
        if (firstGapHour == null) {
          firstGapHour = hour;
        }
        lastGapHour = hour;
      }
    }
    if (gapHours > 0) {
      log.warn(
          "[slot-stats-rollup] retention gap: {} hours ({} .. {}]) are older than retention cutoff"
              + " {} — original samples already cleaned, aggregating empty and advancing (these"
              + " hours stay unknown, not 0)",
          gapHours,
          firstGapHour,
          lastGapHour,
          retentionCutoff);
    }
  }
}
