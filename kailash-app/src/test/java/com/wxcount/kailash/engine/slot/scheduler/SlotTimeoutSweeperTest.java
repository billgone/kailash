/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.slot.scheduler;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.wxcount.common.exception.ConflictException;
import com.wxcount.common.exception.NotFoundException;
import com.wxcount.common.exception.UnauthorizedException;
import com.wxcount.kailash.engine.observability.KailashMetrics;
import com.wxcount.kailash.engine.slot.SlotTimeoutProperties;
import com.wxcount.kailash.engine.slot.facade.SlotFacade;
import com.wxcount.kailash.engine.slot.repository.SlotEntity;
import com.wxcount.kailash.sdk.audit.TriggerSource;
import com.wxcount.kailash.sdk.auth.AuthContext;
import com.wxcount.kailash.sdk.dto.SlotStatus;
import com.wxcount.kailash.sdk.error.SlotErrorCode;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class SlotTimeoutSweeperTest {

  private SlotFacade slotFacade;
  private SlotTimeoutSweeper sweeper;

  @BeforeEach
  void setUp() {
    slotFacade = mock(SlotFacade.class);
    sweeper =
        new SlotTimeoutSweeper(
            slotFacade,
            new SlotTimeoutProperties(),
            org.mockito.Mockito.mock(KailashMetrics.class));

    when(slotFacade.listStuckTransitional(any())).thenReturn(List.of());
  }

  private static SlotEntity expiredSlot(String slotId) {
    SlotEntity slot = new SlotEntity();
    slot.setSlotId(slotId);
    slot.setCategory("engine-test");
    slot.setExpiresAt(Instant.now().minusSeconds(10));
    return slot;
  }

  private void stubExpired(List<SlotEntity> expired) {
    when(slotFacade.listExpiredSlots()).thenReturn(expired);
  }

  @Test
  @DisplayName("expired slot: releaseInternal(slotId, SWEEPER) called for each scanned slot")
  void sweep_expiredSlot_reclaimed() {
    stubExpired(List.of(expiredSlot("slot-old")));

    sweeper.sweep();

    verify(slotFacade).releaseInternal("slot-old", TriggerSource.SWEEPER);
  }

  @Test
  @DisplayName(
      "sweep reclaims via releaseInternal with TriggerSource.SWEEPER, never via the public API entry")
  void sweep_callsReleaseInternalWithSweeperTrigger() {
    stubExpired(List.of(expiredSlot("slot-x")));

    sweeper.sweep();

    verify(slotFacade).releaseInternal("slot-x", TriggerSource.SWEEPER);

    verify(slotFacade, never()).release( anyString());

  }

  @Test
  @DisplayName("expired slots capped to sweep-batch-size per round (oldest first)")
  void sweep_batchSizeCapped_oldestFirst() {
    SlotTimeoutProperties props = new SlotTimeoutProperties();
    props.setSweepBatchSize(2);
    SlotTimeoutSweeper capped =
        new SlotTimeoutSweeper(slotFacade, props, org.mockito.Mockito.mock(KailashMetrics.class));
    SlotEntity oldest = expiredSlot("slot-a");
    oldest.setExpiresAt(Instant.now().minusSeconds(30));
    SlotEntity mid = expiredSlot("slot-b");
    mid.setExpiresAt(Instant.now().minusSeconds(20));
    SlotEntity newest = expiredSlot("slot-c");
    newest.setExpiresAt(Instant.now().minusSeconds(10));
    stubExpired(List.of(oldest, mid, newest));

    capped.sweep();

    verify(slotFacade).releaseInternal("slot-a", TriggerSource.SWEEPER);
    verify(slotFacade).releaseInternal("slot-b", TriggerSource.SWEEPER);
    verify(slotFacade, never())
        .releaseInternal(
            org.mockito.ArgumentMatchers.eq("slot-c"), org.mockito.ArgumentMatchers.any());
  }

  @Test
  @DisplayName("no expired slot (query returns none): untouched")
  void sweep_noExpiredSlot_untouched() {
    stubExpired(List.of());

    sweeper.sweep();

    verify(slotFacade).listExpiredSlots();

    verify(slotFacade, never()).releaseInternal( anyString(), any());

  }

  @Test
  @DisplayName("404 NotFound (consumer returned first): silent, no propagation")
  void sweep_notFound_silent() {
    stubExpired(List.of(expiredSlot("slot-gone")));
    doThrow(new NotFoundException(SlotErrorCode.SLOT_NOT_FOUND))
        .when(slotFacade)
        .releaseInternal("slot-gone", TriggerSource.SWEEPER);

    sweeper.sweep();

    verify(slotFacade).releaseInternal("slot-gone", TriggerSource.SWEEPER);
  }

  @Test
  @DisplayName("409 Conflict (slot in transitional state): silent skip, no propagation")
  void sweep_conflict_silentSkip() {
    stubExpired(List.of(expiredSlot("slot-releasing"), expiredSlot("slot-next")));
    doThrow(
            new ConflictException(
                SlotErrorCode.SLOT_TRANSITIONAL,
                "slot slot-releasing is in transitional state RELEASING, retry later"))
        .when(slotFacade)
        .releaseInternal("slot-releasing", TriggerSource.SWEEPER);

    sweeper.sweep();

    verify(slotFacade).releaseInternal("slot-releasing", TriggerSource.SWEEPER);
    verify(slotFacade).releaseInternal("slot-next", TriggerSource.SWEEPER);
  }

  @Test
  @DisplayName("one slot failure does not block others; next round retries")
  void sweep_failure_doesNotBlockOthers_andRetriesNextRound() {
    stubExpired(List.of(expiredSlot("slot-bad"), expiredSlot("slot-good")));
    doThrow(new IllegalStateException("boom"))
        .when(slotFacade)
        .releaseInternal("slot-bad", TriggerSource.SWEEPER);

    sweeper.sweep();

    verify(slotFacade).releaseInternal("slot-bad", TriggerSource.SWEEPER);
    verify(slotFacade).releaseInternal("slot-good", TriggerSource.SWEEPER);

    SlotFacade recoveredFacade = mock(SlotFacade.class);
    when(recoveredFacade.listExpiredSlots())
        .thenReturn(List.of(expiredSlot("slot-bad"), expiredSlot("slot-good")));
    SlotTimeoutSweeper secondRound =
        new SlotTimeoutSweeper(
            recoveredFacade,
            new SlotTimeoutProperties(),
            org.mockito.Mockito.mock(KailashMetrics.class));
    secondRound.sweep();
    verify(recoveredFacade).releaseInternal("slot-bad", TriggerSource.SWEEPER);
    verify(recoveredFacade).releaseInternal("slot-good", TriggerSource.SWEEPER);
  }

  @Test
  @DisplayName("stuck row reconcile failure: warn-and-skip, does not block other stuck rows")
  void sweep_reconcileFailure_doesNotBlockOthers() {
    SlotEntity stuckBad = stuckSlot("slot-stuck-bad");
    SlotEntity stuckGood = stuckSlot("slot-stuck-good");
    when(slotFacade.listStuckTransitional(any())).thenReturn(List.of(stuckBad, stuckGood));
    doThrow(new IllegalStateException("deprovision boom"))
        .when(slotFacade)
        .reconcileStuckSlot(stuckBad);

    sweeper.sweep();

    verify(slotFacade).reconcileStuckSlot(stuckBad);
    verify(slotFacade).reconcileStuckSlot(stuckGood);
  }

  @Test
  @DisplayName("stuck row reconcile 404 (converged concurrently): silent skip, no warn")
  void sweep_reconcileNotFound_silent() {
    SlotEntity stuckGone = stuckSlot("slot-stuck-gone");
    SlotEntity stuckNext = stuckSlot("slot-stuck-next");
    when(slotFacade.listStuckTransitional(any())).thenReturn(List.of(stuckGone, stuckNext));
    doThrow(new NotFoundException(SlotErrorCode.SLOT_NOT_FOUND))
        .when(slotFacade)
        .reconcileStuckSlot(stuckGone);

    sweeper.sweep();

    verify(slotFacade).reconcileStuckSlot(stuckGone);
    verify(slotFacade).reconcileStuckSlot(stuckNext);
  }

  @Test
  @DisplayName("stuck row reconcile 409 (state moved): silent skip, no warn")
  void sweep_reconcileConflict_silent() {
    SlotEntity stuckBusy = stuckSlot("slot-stuck-busy");
    SlotEntity stuckNext = stuckSlot("slot-stuck-next");
    when(slotFacade.listStuckTransitional(any())).thenReturn(List.of(stuckBusy, stuckNext));
    doThrow(
            new ConflictException(
                SlotErrorCode.SLOT_TRANSITIONAL,
                "slot slot-stuck-busy is in transitional state ALLOCATING, retry later"))
        .when(slotFacade)
        .reconcileStuckSlot(stuckBusy);

    sweeper.sweep();

    verify(slotFacade).reconcileStuckSlot(stuckBusy);
    verify(slotFacade).reconcileStuckSlot(stuckNext);
  }

  @Test
  @DisplayName(
      "sweep round fails unexpectedly (scan query throws): error logged with cause, no propagation, AuthContext cleared")
  void sweep_unexpectedScanFailure_errorLoggedAndAuthContextCleared() {
    when(slotFacade.listExpiredSlots()).thenThrow(new IllegalStateException("meta db gone"));

    Logger logger = (Logger) LoggerFactory.getLogger(SlotTimeoutSweeper.class);
    Level originalLevel = logger.getLevel();
    logger.setLevel(Level.ERROR);
    ListAppender<ILoggingEvent> appender = new ListAppender<>();
    appender.start();
    logger.addAppender(appender);
    try {
      sweeper.sweep();
    } finally {
      logger.detachAppender(appender);
      logger.setLevel(originalLevel);
    }

    List<ILoggingEvent> errors =
        appender.list.stream().filter(e -> e.getLevel() == Level.ERROR).toList();
    assertThat(errors).hasSize(1);
    assertThat(errors.get(0).getFormattedMessage())
        .contains("[slot-timeout] sweep round failed unexpectedly");
    assertThat(errors.get(0).getThrowableProxy()).isNotNull();
    assertThat(errors.get(0).getThrowableProxy().getMessage()).contains("meta db gone");

    assertThatCode(AuthContext::get).isInstanceOf(UnauthorizedException.class);
  }

  private static SlotEntity stuckSlot(String slotId) {
    SlotEntity slot = new SlotEntity();
    slot.setSlotId(slotId);
    slot.setCategory("engine-test");
    slot.setStatus(SlotStatus.RELEASING);
    return slot;
  }
}
