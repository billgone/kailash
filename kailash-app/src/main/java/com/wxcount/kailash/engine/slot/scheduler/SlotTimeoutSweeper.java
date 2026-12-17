/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.slot.scheduler;

import com.wxcount.common.exception.ConflictException;
import com.wxcount.common.exception.NotFoundException;
import com.wxcount.kailash.engine.observability.KailashMetrics;
import com.wxcount.kailash.engine.slot.SlotTimeoutProperties;
import com.wxcount.kailash.engine.slot.facade.SlotFacade;
import com.wxcount.kailash.engine.slot.repository.SlotEntity;
import com.wxcount.kailash.sdk.audit.TriggerSource;
import com.wxcount.kailash.sdk.auth.AuthContext;
import com.wxcount.kailash.sdk.auth.UserRole;
import java.util.List;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.SchedulingConfigurer;
import org.springframework.scheduling.config.ScheduledTaskRegistrar;
import org.springframework.stereotype.Component;

@Slf4j
@Component
public class SlotTimeoutSweeper implements SchedulingConfigurer {

  private final SlotFacade slotFacade;
  private final SlotTimeoutProperties properties;
  private final KailashMetrics metrics;

  public SlotTimeoutSweeper(
      SlotFacade slotFacade, SlotTimeoutProperties properties, KailashMetrics metrics) {
    this.slotFacade = slotFacade;
    this.properties = properties;
    this.metrics = metrics;
  }

  @Override
  public void configureTasks(ScheduledTaskRegistrar taskRegistrar) {
    taskRegistrar.addFixedDelayTask(this::sweep, properties.getScanInterval());
  }

  void sweep() {

    AuthContext.set("system", "system", UserRole.ROOT);
    try {

      List<SlotEntity> expired = slotFacade.listExpiredSlots();
      List<SlotEntity> batch =
          expired.subList(0, Math.min(expired.size(), properties.getSweepBatchSize()));
      if (expired.size() > batch.size()) {
        log.info(
            "[slot-timeout] expired slots capped to batch: total={}, taking={}, sweep-batch-size={}",
            expired.size(),
            batch.size(),
            properties.getSweepBatchSize());
      }
      for (SlotEntity slot : batch) {
        try {
          slotFacade.releaseInternal(slot.getSlotId(), TriggerSource.SWEEPER);
          metrics.incrementSweeperReclaimed();
          log.info(
              "[slot-timeout] reclaimed expired slot: slotId={}, category={}, createdAt={}, expiresAt={}",
              slot.getSlotId(),
              slot.getCategory(),
              slot.getCreatedAt(),
              slot.getExpiresAt());
        } catch (NotFoundException e) {
          if (log.isDebugEnabled()) {
            log.debug(
                "[slot-timeout] slot already returned concurrently: slotId={}", slot.getSlotId());
          }
        } catch (ConflictException e) {

          if (log.isDebugEnabled()) {
            log.debug(
                "[slot-timeout] slot in transitional state, skip this round: slotId={}",
                slot.getSlotId(),
                e);
          }
        } catch (Exception e) {
          log.warn(
              "[slot-timeout] reclaim failed, will retry next round: slotId={}, category={}",
              slot.getSlotId(),
              slot.getCategory(),
              e);
        }
      }

      for (SlotEntity stuck :
          slotFacade.listStuckTransitional(properties.getTransitionReconcile())) {
        try {
          slotFacade.reconcileStuckSlot(stuck);
        } catch (NotFoundException e) {

          if (log.isDebugEnabled()) {
            log.debug(
                "[slot-timeout] stuck slot already reconciled concurrently: slotId={}",
                stuck.getSlotId());
          }
        } catch (ConflictException e) {

          if (log.isDebugEnabled()) {
            log.debug(
                "[slot-timeout] stuck slot state conflict, skip this round: slotId={}",
                stuck.getSlotId(),
                e);
          }
        } catch (Exception e) {

          log.warn(
              "[slot-timeout] reconcile failed, will retry next round: slotId={}, status={}",
              stuck.getSlotId(),
              stuck.getStatus(),
              e);
        }
      }
    } catch (Exception e) {
      log.error("[slot-timeout] sweep round failed unexpectedly", e);
    } finally {
      AuthContext.clear();
    }
  }
}
