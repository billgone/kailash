/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.slot.scheduler;

import com.wxcount.kailash.engine.slot.RouteReconcileProperties;
import com.wxcount.kailash.engine.slot.facade.SlotFacade;
import com.wxcount.kailash.engine.slot.repository.SlotEntity;
import com.wxcount.kailash.sdk.auth.AuthContext;
import com.wxcount.kailash.sdk.auth.UserRole;
import com.wxcount.kailash.sdk.driver.SlotDriver;
import com.wxcount.kailash.sdk.dto.InstanceDescriptor;
import com.wxcount.kailash.sdk.dto.InstanceHandle;
import com.wxcount.kailash.sdk.dto.ReconcileResult;
import com.wxcount.kailash.sdk.dto.Slot;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.concurrent.locks.ReentrantLock;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.scheduling.annotation.SchedulingConfigurer;
import org.springframework.scheduling.config.ScheduledTaskRegistrar;
import org.springframework.stereotype.Component;

@Slf4j
@Component
public class RouteReconcileScheduler implements SchedulingConfigurer {

  static final List<String> RECONCILE_CATEGORIES = List.of("redis-pinned", "redis-ns");

  private final SlotFacade slotFacade;
  private final RouteReconcileProperties properties;

  private final ReentrantLock roundLock = new ReentrantLock();

  public RouteReconcileScheduler(SlotFacade slotFacade, RouteReconcileProperties properties) {
    this.slotFacade = slotFacade;
    this.properties = properties;
  }

  @Override
  public void configureTasks(ScheduledTaskRegistrar taskRegistrar) {
    taskRegistrar.addFixedDelayTask(this::reconcileOnce, properties.getInterval());
  }

  @EventListener(ApplicationReadyEvent.class)
  public void onApplicationReady() {
    reconcileOnce();
  }

  void reconcileOnce() {
    AuthContext.set("system", "system", UserRole.ROOT);
    try {
      if (!roundLock.tryLock()) {

        log.info("[route-reconcile] previous round still running, skip this trigger");
        return;
      }
      try {
        for (String category : RECONCILE_CATEGORIES) {
          for (InstanceDescriptor instance : slotFacade.listInstancesOf(category)) {
            reconcileInstance(instance);
          }
        }
      } finally {
        roundLock.unlock();
      }
    } catch (Exception e) {

      log.error("[route-reconcile] round failed unexpectedly", e);
    } finally {
      AuthContext.clear();
    }
  }

  private void reconcileInstance(InstanceDescriptor instance) {
    String category = instance.category();
    String name = instance.name();
    try {
      slotFacade.withInstanceWriteLock(
          category,
          name,
          () -> {
            SlotDriver driver = slotFacade.resolveInstanceDriver(category, name);
            Collection<Slot> slots =
                slotFacade.listSlotsForReconcile(category, name).stream()
                    .map(RouteReconcileScheduler::toReconcileSlot)
                    .toList();
            ReconcileResult result = driver.reconcile(routingHandleOf(instance), slots);
            consumeResult(instance, result);
          });
    } catch (Exception e) {

      log.warn(
          "[route-reconcile] instance failed this round, skip: category={}, instance={}",
          category,
          name,
          e);
    }
  }

  private void consumeResult(InstanceDescriptor instance, ReconcileResult result) {
    for (String slotId : result.missingResourceSlotIds()) {
      boolean updated = slotFacade.markMissingResourceFailed(slotId);
      if (updated) {
        log.info(
            "[route-reconcile] slot marked FAILED (resource missing): slotId={}, category={},"
                + " instance={}",
            slotId,
            instance.category(),
            instance.name());
      } else {
        log.info(
            "[route-reconcile] missing report dropped (slot state changed concurrently):"
                + " slotId={}, category={}, instance={}",
            slotId,
            instance.category(),
            instance.name());
      }
    }
    if (!result.deletedRouteSlotIds().isEmpty()) {
      log.info(
          "[route-reconcile] orphan routes deleted by driver: category={}, instance={},"
              + " slotIds={}",
          instance.category(),
          instance.name(),
          result.deletedRouteSlotIds());
    }
    if (!result.deletedAclUsernames().isEmpty()) {
      log.info(
          "[route-reconcile] orphan acl users deleted by driver: category={}, instance={},"
              + " usernames={}",
          instance.category(),
          instance.name(),
          result.deletedAclUsernames());
    }
    if (result.helperUserRestored()) {
      log.info(
          "[route-reconcile] helper user restored by driver: category={}, instance={}",
          instance.category(),
          instance.name());
    }
  }

  private static InstanceHandle routingHandleOf(InstanceDescriptor instance) {
    return new InstanceHandle(
        instance.name(),
        instance.category(),
        instance.version(),
        instance.endpoint(),
        instance.managementUrl(),
        null,
        Map.of());
  }

  private static Slot toReconcileSlot(SlotEntity entity) {
    return new Slot(
        entity.getSlotId(),
        entity.getCategory(),
        entity.getResourceName(),
        entity.getConnection(),
        null,
        entity.getCredentials(),
        entity.getStatus(),
        entity.getExpiresAt(),
        entity.getTenantId(),
        entity.getSite(),
        entity.isProvider(),
        null);
  }
}
