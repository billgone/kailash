/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.slot.scheduler;

import com.wxcount.kailash.engine.slot.RouteReconcileProperties;
import com.wxcount.kailash.engine.slot.facade.SlotFacade;
import com.wxcount.kailash.engine.slot.repository.SlotEntity;
import com.wxcount.kailash.sdk.driver.SlotDriver;
import com.wxcount.kailash.sdk.dto.InstanceDescriptor;
import com.wxcount.kailash.sdk.dto.InstanceHandle;
import com.wxcount.kailash.sdk.dto.ReconcileResult;
import com.wxcount.kailash.sdk.dto.Slot;
import com.wxcount.kailash.sdk.dto.SlotStatus;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;
import org.springframework.scheduling.config.ScheduledTaskRegistrar;

import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class RouteReconcileSchedulerTest {

  private SlotFacade slotFacade;
  private SlotDriver pinnedDriver;
  private SlotDriver nsDriver;
  private RouteReconcileScheduler scheduler;

  @BeforeEach
  void setUp() {
    slotFacade = mock(SlotFacade.class);
    pinnedDriver = mock(SlotDriver.class);
    nsDriver = mock(SlotDriver.class);
    scheduler = new RouteReconcileScheduler(slotFacade, new RouteReconcileProperties());
    when(slotFacade.resolveInstanceDriver("redis-pinned", "rp-1")).thenReturn(pinnedDriver);
    when(slotFacade.resolveInstanceDriver("redis-ns", "ns-1")).thenReturn(nsDriver);

    doAnswer(
            inv -> {
              Runnable action = inv.getArgument(2);
              action.run();
              return null;
            })
        .when(slotFacade)
        .withInstanceWriteLock(anyString(), anyString(), any(Runnable.class));
  }

  private static InstanceDescriptor descriptor(String category, String name) {
    return new InstanceDescriptor(
        name,
        category,
        null,
        "redis://" + name + ":6379",
        null,
        true,
        0L,
        16,
        "agent-1",
        null,
        null);
  }

  private static InstanceHandle handle(String category, String name) {
    return new InstanceHandle(
        name, category, null, "redis://" + name + ":6379", null, null, Map.of());
  }

  private static SlotEntity slotRow(String category, String instanceName, String slotId) {
    SlotEntity entity = new SlotEntity();
    entity.setSlotId(slotId);
    entity.setCategory(category);
    entity.setInstanceName(instanceName);
    entity.setResourceName("redis-pinned-db-" + slotId);
    entity.setStatus(SlotStatus.ALLOCATED);
    return entity;
  }

  private void stubSteadyRound() {
    when(slotFacade.listInstancesOf("redis-pinned"))
        .thenReturn(List.of(descriptor("redis-pinned", "rp-1")));
    when(slotFacade.listInstancesOf("redis-ns"))
        .thenReturn(List.of(descriptor("redis-ns", "ns-1")));
    when(slotFacade.listSlotsForReconcile("redis-pinned", "rp-1"))
        .thenReturn(List.of(slotRow("redis-pinned", "rp-1", "slot-p1")));
    when(slotFacade.listSlotsForReconcile("redis-ns", "ns-1"))
        .thenReturn(List.of(slotRow("redis-ns", "ns-1", "slot-n1")));
    when(pinnedDriver.reconcile(eq(handle("redis-pinned", "rp-1")), anyCollection()))
        .thenReturn(new ReconcileResult(Set.of(), Set.of(), Set.of(), false));
    when(nsDriver.reconcile(eq(handle("redis-ns", "ns-1")), anyCollection()))
        .thenReturn(new ReconcileResult(Set.of(), Set.of(), Set.of(), false));
  }

  @Test
  @DisplayName(
      "round visits both categories instance by instance: slot rows queried per instance, "
          + "driver.reconcile once per instance with assembled slots")
  void reconcileRound_perInstanceVisitOrderAndSlotAssembly() {
    stubSteadyRound();
    when(slotFacade.listInstancesOf("redis-pinned"))
        .thenReturn(
            List.of(descriptor("redis-pinned", "rp-1"), descriptor("redis-pinned", "rp-2")));
    when(slotFacade.resolveInstanceDriver("redis-pinned", "rp-2")).thenReturn(pinnedDriver);
    when(slotFacade.listSlotsForReconcile("redis-pinned", "rp-2"))
        .thenReturn(List.of(slotRow("redis-pinned", "rp-2", "slot-p2")));
    when(pinnedDriver.reconcile(eq(handle("redis-pinned", "rp-2")), anyCollection()))
        .thenReturn(new ReconcileResult(Set.of(), Set.of(), Set.of(), false));

    scheduler.reconcileOnce();

    InOrder order = inOrder(pinnedDriver, nsDriver);
    order
        .verify(pinnedDriver)
        .reconcile(eq(handle("redis-pinned", "rp-1")), argThat(argThatSlotsContain("slot-p1")));
    order
        .verify(pinnedDriver)
        .reconcile(eq(handle("redis-pinned", "rp-2")), argThat(argThatSlotsContain("slot-p2")));
    order
        .verify(nsDriver)
        .reconcile(eq(handle("redis-ns", "ns-1")), argThat(argThatSlotsContain("slot-n1")));
    verify(slotFacade).listSlotsForReconcile("redis-pinned", "rp-1");
    verify(slotFacade).listSlotsForReconcile("redis-pinned", "rp-2");
    verify(slotFacade).listSlotsForReconcile("redis-ns", "ns-1");
  }

  @Test
  @DisplayName(
      "missingResourceSlotIds consumed via markMissingResourceFailed per slotId; "
          + "false return (state changed concurrently) tolerated")
  void missingSlotIds_markedViaConditionalUpdate() {
    stubSteadyRound();
    when(pinnedDriver.reconcile(eq(handle("redis-pinned", "rp-1")), anyCollection()))
        .thenReturn(new ReconcileResult(Set.of("slot-p1", "slot-gone"), Set.of(), Set.of(), false));
    when(slotFacade.markMissingResourceFailed("slot-p1")).thenReturn(true);
    when(slotFacade.markMissingResourceFailed("slot-gone")).thenReturn(false);

    scheduler.reconcileOnce();

    verify(slotFacade).markMissingResourceFailed("slot-p1");
    verify(slotFacade).markMissingResourceFailed("slot-gone");
  }

  @Test
  @DisplayName(
      "cleanup facts (deleted routes / deleted acl users / helper restored) are driver's own "
          + "actions: engine only logs, never marks slots FAILED")
  void cleanupFacts_loggedOnly_neverMarkedFailed() {
    stubSteadyRound();
    when(pinnedDriver.reconcile(eq(handle("redis-pinned", "rp-1")), anyCollection()))
        .thenReturn(
            new ReconcileResult(Set.of(), Set.of("slot-orphan-1"), Set.of("slot-orphan-2"), true));

    scheduler.reconcileOnce();

    verify(slotFacade, never()).markMissingResourceFailed(anyString());
  }

  @Test
  @DisplayName(
      "one instance reconcile failure (any source unreadable) skips that instance only; "
          + "round continues with remaining instances")
  void instanceFailure_isolated_roundContinues() {
    stubSteadyRound();
    when(slotFacade.listInstancesOf("redis-pinned"))
        .thenReturn(
            List.of(descriptor("redis-pinned", "rp-bad"), descriptor("redis-pinned", "rp-1")));
    when(slotFacade.resolveInstanceDriver("redis-pinned", "rp-bad")).thenReturn(pinnedDriver);
    when(slotFacade.listSlotsForReconcile("redis-pinned", "rp-bad"))
        .thenReturn(List.of(slotRow("redis-pinned", "rp-bad", "slot-bad")));
    when(pinnedDriver.reconcile(eq(handle("redis-pinned", "rp-bad")), anyCollection()))
        .thenReturn(new ReconcileResult(Set.of("slot-bad"), Set.of(), Set.of(), false));

    when(slotFacade.markMissingResourceFailed("slot-bad"))
        .thenThrow(new IllegalStateException("meta db down"));

    scheduler.reconcileOnce();

    verify(pinnedDriver).reconcile(eq(handle("redis-pinned", "rp-bad")), anyCollection());
    verify(pinnedDriver).reconcile(eq(handle("redis-pinned", "rp-1")), anyCollection());
    verify(nsDriver).reconcile(eq(handle("redis-ns", "ns-1")), anyCollection());
  }

  @Test
  @DisplayName(
      "driver reconcile throws (source unreadable, zero-cleanup abort): instance skipped, "
          + "round continues")
  void driverThrows_instanceSkipped_roundContinues() {
    stubSteadyRound();
    doThrow(new IllegalStateException("camellia route list unreadable"))
        .when(pinnedDriver)
        .reconcile(eq(handle("redis-pinned", "rp-1")), anyCollection());

    scheduler.reconcileOnce();

    verify(nsDriver).reconcile(eq(handle("redis-ns", "ns-1")), anyCollection());
  }

  @Test
  @DisplayName(
      "dispatch target unavailable (agent row missing / plugin not on owning agent — facade"
          + " delegate throws): instance skipped quietly; other instances still reconciled")
  void resolverThrows_instanceSkipped() {
    stubSteadyRound();

    when(slotFacade.resolveInstanceDriver("redis-pinned", "rp-1"))
        .thenThrow(new IllegalStateException("bound instance row missing"));

    scheduler.reconcileOnce();

    verify(pinnedDriver, never()).reconcile(any(), anyCollection());
    verify(nsDriver).reconcile(eq(handle("redis-ns", "ns-1")), anyCollection());
  }

  @Test
  @DisplayName("startup round: ApplicationReadyEvent triggers reconcileOnce immediately")
  void applicationReady_triggersFirstRound() {
    stubSteadyRound();

    scheduler.onApplicationReady();

    verify(pinnedDriver).reconcile(eq(handle("redis-pinned", "rp-1")), anyCollection());
    verify(nsDriver).reconcile(eq(handle("redis-ns", "ns-1")), anyCollection());
  }

  @Test
  @DisplayName(
      "fixed delay registered from kailash.route-reconcile.interval (default 60s, configured "
          + "value passed through)")
  void fixedDelayTask_registeredFromConfiguredInterval() {
    RouteReconcileProperties props = new RouteReconcileProperties();
    RouteReconcileScheduler configured = new RouteReconcileScheduler(slotFacade, props);
    ScheduledTaskRegistrar registrar = mock(ScheduledTaskRegistrar.class);

    configured.configureTasks(registrar);
    verify(registrar).addFixedDelayTask(any(Runnable.class), eq(Duration.ofSeconds(60)));

    props.setInterval(Duration.ofSeconds(5));
    configured.configureTasks(registrar);
    verify(registrar).addFixedDelayTask(any(Runnable.class), eq(Duration.ofSeconds(5)));
  }

  private static org.mockito.ArgumentMatcher<Collection<Slot>> argThatSlotsContain(String slotId) {
    return slots -> slots.stream().anyMatch(slot -> slotId.equals(slot.slotId()));
  }

  @Test
  @DisplayName("empty category instance list: nothing to do, no failure")
  void emptyInstanceList_noop() {
    when(slotFacade.listInstancesOf("redis-pinned")).thenReturn(List.of());
    when(slotFacade.listInstancesOf("redis-ns")).thenReturn(List.of());

    scheduler.reconcileOnce();

    verify(pinnedDriver, never()).reconcile(any(), anyCollection());
    verify(nsDriver, never()).reconcile(any(), anyCollection());
  }

  @Test
  @DisplayName(
      "read -> driver.reconcile -> consume all run INSIDE withInstanceWriteLock(category, instance): "
          + "event order lock-enter < read < reconcile < markMissing < lock-exit")
  void perInstanceReconcile_readReconcileConsume_allInsideInstanceLock() {
    List<String> events = new ArrayList<>();
    doAnswer(
            inv -> {
              events.add("lock-enter:" + inv.getArgument(0) + ":" + inv.getArgument(1));
              ((Runnable) inv.getArgument(2)).run();
              events.add("lock-exit:" + inv.getArgument(0) + ":" + inv.getArgument(1));
              return null;
            })
        .when(slotFacade)
        .withInstanceWriteLock(anyString(), anyString(), any(Runnable.class));
    doAnswer(
            inv -> {
              events.add("read:" + inv.getArgument(0) + ":" + inv.getArgument(1));
              return List.of(slotRow("redis-pinned", "rp-1", "slot-p1"));
            })
        .when(slotFacade)
        .listSlotsForReconcile("redis-pinned", "rp-1");
    doAnswer(
            inv -> {
              events.add("reconcile:" + ((InstanceHandle) inv.getArgument(0)).name());
              return new ReconcileResult(Set.of("slot-p1"), Set.of(), Set.of(), false);
            })
        .when(pinnedDriver)
        .reconcile(eq(handle("redis-pinned", "rp-1")), anyCollection());
    doAnswer(
            inv -> {
              events.add("markMissing:" + inv.getArgument(0));
              return true;
            })
        .when(slotFacade)
        .markMissingResourceFailed("slot-p1");
    when(slotFacade.listInstancesOf("redis-pinned"))
        .thenReturn(List.of(descriptor("redis-pinned", "rp-1")));
    when(slotFacade.listInstancesOf("redis-ns")).thenReturn(List.of());

    scheduler.reconcileOnce();

    int lockEnter = events.indexOf("lock-enter:redis-pinned:rp-1");
    int read = events.indexOf("read:redis-pinned:rp-1");
    int reconcile = events.indexOf("reconcile:rp-1");
    int markMissing = events.indexOf("markMissing:slot-p1");
    int lockExit = events.indexOf("lock-exit:redis-pinned:rp-1");
    assertTrue(
        lockEnter >= 0 && read >= 0 && reconcile >= 0 && markMissing >= 0 && lockExit >= 0,
        "五个事件须全部发生: " + events);
    assertTrue(
        lockEnter < read && read < reconcile && reconcile < markMissing && markMissing < lockExit,
        "读行/reconcile/消费全部在锁内（lock-enter 最先、lock-exit 最后）: " + events);
    verify(slotFacade).withInstanceWriteLock(eq("redis-pinned"), eq("rp-1"), any(Runnable.class));
  }

  @Test
  @DisplayName(
      "second reconcileOnce trigger while first round in flight: skipped via round tryLock, "
          + "driver.reconcile exactly once")
  void overlappingRounds_secondTriggerSkipped_exactlyOneReconcile() throws Exception {
    CountDownLatch reconcileEntered = new CountDownLatch(1);
    CountDownLatch letFirstRoundFinish = new CountDownLatch(1);
    stubSteadyRound();
    doAnswer(
            inv -> {
              reconcileEntered.countDown();
              if (!letFirstRoundFinish.await(10, TimeUnit.SECONDS)) {
                throw new IllegalStateException("first round never released by test");
              }
              return new ReconcileResult(Set.of(), Set.of(), Set.of(), false);
            })
        .when(pinnedDriver)
        .reconcile(eq(handle("redis-pinned", "rp-1")), anyCollection());

    ExecutorService executor = Executors.newSingleThreadExecutor();
    try {
      Future<?> firstRound = executor.submit(scheduler::reconcileOnce);
      assertTrue(reconcileEntered.await(5, TimeUnit.SECONDS), "首轮须已进入 driver.reconcile");

      assertTimeoutPreemptively(
          Duration.ofSeconds(3),
          () -> scheduler.reconcileOnce(),
          "防重入缺失时第二触发会撞上首轮的挂起 reconcile（10s latch）——超时即缺陷");

      letFirstRoundFinish.countDown();
      firstRound.get(10, TimeUnit.SECONDS);
      verify(pinnedDriver, times(1)).reconcile(any(), anyCollection());
    } finally {
      executor.shutdownNow();
      if (!executor.awaitTermination(5, TimeUnit.SECONDS)) {
        fail("executor did not terminate");
      }
    }
  }
}
