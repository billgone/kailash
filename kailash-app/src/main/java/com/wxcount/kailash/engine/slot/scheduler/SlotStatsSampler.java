/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.slot.scheduler;

import com.wxcount.kailash.engine.slot.SlotStatsProperties;
import com.wxcount.kailash.engine.slot.facade.SlotStatsFacade;
import com.wxcount.kailash.engine.slot.repository.SlotEntity;
import com.wxcount.kailash.sdk.dto.ProbeResult;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.SchedulingConfigurer;
import org.springframework.scheduling.config.ScheduledTaskRegistrar;
import org.springframework.stereotype.Component;

@Slf4j
@Component
public class SlotStatsSampler implements SchedulingConfigurer {

  private final SlotStatsFacade slotStatsFacade;
  private final SlotStatsProperties properties;

  private final Map<String, String> lastFailures = new ConcurrentHashMap<>();

  public SlotStatsSampler(SlotStatsFacade slotStatsFacade, SlotStatsProperties properties) {
    this.slotStatsFacade = slotStatsFacade;
    this.properties = properties;
  }

  @Override
  public void configureTasks(ScheduledTaskRegistrar taskRegistrar) {

    if (!properties.isEnabled()) {
      log.info(
          "[slot-stats] sampler disabled (kailash.slot-stats.enabled=false), no sampling task"
              + " registered");
      return;
    }
    taskRegistrar.addFixedDelayTask(this::sampleOnce, properties.getSampleInterval());
    log.info(
        "[slot-stats] registered sampling task, sample-interval={}",
        properties.getSampleInterval());
  }

  public void sampleOnce() {
    List<SlotEntity> slots;
    try {
      slots = slotStatsFacade.listSampleableSlots();
    } catch (Exception e) {
      log.error("[slot-stats] sample round aborted: failed to list sampleable slots", e);
      return;
    }
    int sampled = 0;
    int skipped = 0;
    for (SlotEntity slot : slots) {
      try {

        ProbeResult.StatsProbe stats = slotStatsFacade.probeStats(slot);
        slotStatsFacade.insertSample(slot, stats);
        recordRecovery(slot);
        sampled++;
      } catch (Exception e) {
        recordFailure(slot, e);
        skipped++;
      }
    }
    if (sampled > 0 || skipped > 0) {
      log.info(
          "[slot-stats] sample round done: total={} sampled={} skipped={}",
          slots.size(),
          sampled,
          skipped);
    } else {
      if (log.isDebugEnabled()) {
        log.debug("[slot-stats] sample round done: no sampleable slots");
      }
    }
  }

  private void recordFailure(SlotEntity slot, Exception e) {
    String signature = e.getClass().getSimpleName() + ": " + e.getMessage();
    String previous = lastFailures.put(slot.getSlotId(), signature);
    if (signature.equals(previous)) {
      if (log.isDebugEnabled()) {
        log.debug(
            "[slot-stats] sample failed again for slot {}, skipping: {}",
            slot.getSlotId(),
            signature);
      }
    } else {
      log.warn(
          "[slot-stats] sample failed for slot {}, skipping (repeats log at debug): {}",
          slot.getSlotId(),
          signature);
    }
  }

  private void recordRecovery(SlotEntity slot) {
    String previous = lastFailures.remove(slot.getSlotId());
    if (previous != null) {
      log.info(
          "[slot-stats] slot {} sampling recovered (previous failure: {})",
          slot.getSlotId(),
          previous);
    }
  }
}
