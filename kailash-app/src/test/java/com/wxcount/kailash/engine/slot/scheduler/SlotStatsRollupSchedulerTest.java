/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.slot.scheduler;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.wxcount.kailash.engine.slot.SlotStatsProperties;
import com.wxcount.kailash.engine.slot.facade.SlotStatsFacade;
import com.wxcount.kailash.engine.slot.repository.SlotStatsRollupStateEntity;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.config.ScheduledTaskRegistrar;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class SlotStatsRollupSchedulerTest {

  private static final Instant NOW = Instant.parse("2026-11-29T10:30:00Z");

  private static final Instant LAST_COMPLETED_HOUR =
      NOW.truncatedTo(ChronoUnit.HOURS).minus(Duration.ofHours(1));

  @Mock private SlotStatsFacade slotStatsFacade;

  @Mock private ScheduledTaskRegistrar taskRegistrar;

  private SlotStatsProperties properties;

  private SlotStatsRollupScheduler scheduler;

  @BeforeEach
  void setUp() {
    properties = new SlotStatsProperties();
    scheduler =
        new SlotStatsRollupScheduler(slotStatsFacade, properties, Clock.fixed(NOW, ZoneOffset.UTC));
  }

  private SlotStatsRollupStateEntity stateAt(Instant lastAttemptedHour) {
    SlotStatsRollupStateEntity state = new SlotStatsRollupStateEntity();
    state.setId(1L);
    state.setLastAttemptedHour(lastAttemptedHour);
    return state;
  }

  @Test
  void configureTasks_registersTaskWithRollupInterval() {

    properties.setRollupInterval(Duration.ofSeconds(30));

    scheduler.configureTasks(taskRegistrar);

    verify(taskRegistrar).addFixedDelayTask(any(), eq(Duration.ofSeconds(30)));
  }

  @Test
  void rollupOnce_stateAbsent_initializesWatermarkOneExtraHourBack() {

    when(slotStatsFacade.readRollupState()).thenReturn(null);

    scheduler.rollupOnce();

    verify(slotStatsFacade).initRollupState(LAST_COMPLETED_HOUR.minus(Duration.ofHours(1)));

    verify(slotStatsFacade, never()).rollupHour(any());

  }

  @Test
  void rollupOnce_clockExactlyOnHourBoundary_anchorDerivedFromPreviousHour() {
    Instant onHour = Instant.parse("2026-11-29T10:00:00.000Z");
    SlotStatsRollupScheduler boundaryScheduler =
        new SlotStatsRollupScheduler(
            slotStatsFacade, properties, Clock.fixed(onHour, ZoneOffset.UTC));
    when(slotStatsFacade.readRollupState()).thenReturn(null);

    boundaryScheduler.rollupOnce();

    verify(slotStatsFacade).initRollupState(onHour.minus(Duration.ofHours(2)));
  }

  @Test
  void rollupOnce_clockOneMilliBeforeHourBoundary_truncationIgnoresSubHourPart() {
    Instant almostNextHour = Instant.parse("2026-11-29T10:59:59.999Z");
    SlotStatsRollupScheduler boundaryScheduler =
        new SlotStatsRollupScheduler(
            slotStatsFacade, properties, Clock.fixed(almostNextHour, ZoneOffset.UTC));
    when(slotStatsFacade.readRollupState()).thenReturn(null);

    boundaryScheduler.rollupOnce();

    verify(slotStatsFacade).initRollupState(Instant.parse("2026-11-29T08:00:00Z"));
  }

  @Test
  void rollupOnce_stateAbsent_nextRoundCoversDeploymentHour() {

    when(slotStatsFacade.readRollupState()).thenReturn(null);
    scheduler.rollupOnce();
    verify(slotStatsFacade).initRollupState(LAST_COMPLETED_HOUR.minus(Duration.ofHours(1)));

    when(slotStatsFacade.readRollupState())
        .thenReturn(stateAt(LAST_COMPLETED_HOUR.minus(Duration.ofHours(1))));
    when(slotStatsFacade.rollupHour(any(Instant.class))).thenReturn(true);
    scheduler.rollupOnce();

    verify(slotStatsFacade).rollupHour(LAST_COMPLETED_HOUR);
  }

  @Test
  void rollupOnce_processesEachPendingHour_inOrder() {

    when(slotStatsFacade.readRollupState())
        .thenReturn(stateAt(LAST_COMPLETED_HOUR.minus(Duration.ofHours(2))));
    when(slotStatsFacade.rollupHour(any(Instant.class))).thenReturn(true);

    scheduler.rollupOnce();

    InOrder inOrder = inOrder(slotStatsFacade);
    inOrder.verify(slotStatsFacade).rollupHour(LAST_COMPLETED_HOUR.minus(Duration.ofHours(1)));
    inOrder.verify(slotStatsFacade).rollupHour(LAST_COMPLETED_HOUR);
  }

  @Test
  void rollupOnce_claimLostAtFirstHour_stopsRound() {

    when(slotStatsFacade.readRollupState())
        .thenReturn(stateAt(LAST_COMPLETED_HOUR.minus(Duration.ofHours(2))));
    when(slotStatsFacade.rollupHour(LAST_COMPLETED_HOUR.minus(Duration.ofHours(1))))
        .thenReturn(false);

    scheduler.rollupOnce();

    verify(slotStatsFacade).rollupHour(LAST_COMPLETED_HOUR.minus(Duration.ofHours(1)));

    verify(slotStatsFacade, never()).rollupHour(eq(LAST_COMPLETED_HOUR));

  }

  @Test
  void rollupOnce_watermarkCaughtUp_noAttempt() {

    when(slotStatsFacade.readRollupState()).thenReturn(stateAt(LAST_COMPLETED_HOUR));

    scheduler.rollupOnce();

    verify(slotStatsFacade, never()).rollupHour(any());

  }

  @Test
  void rollupOnce_moreThan48HoursBehind_cappedAt48AndWarns() {

    Instant start = LAST_COMPLETED_HOUR.minus(Duration.ofHours(49));
    when(slotStatsFacade.readRollupState())
        .thenReturn(stateAt(LAST_COMPLETED_HOUR.minus(Duration.ofHours(50))));
    when(slotStatsFacade.rollupHour(any(Instant.class))).thenReturn(true);

    Logger logger = (Logger) LoggerFactory.getLogger(SlotStatsRollupScheduler.class);
    Level originalLevel = logger.getLevel();
    logger.setLevel(Level.DEBUG);
    ListAppender<ILoggingEvent> appender = new ListAppender<>();
    appender.start();
    logger.addAppender(appender);
    try {

      scheduler.rollupOnce();
    } finally {
      logger.detachAppender(appender);
      logger.setLevel(originalLevel);
    }

    verify(slotStatsFacade, times(48)).rollupHour(any(Instant.class));
    verify(slotStatsFacade).rollupHour(start);
    verify(slotStatsFacade).rollupHour(start.plus(Duration.ofHours(47)));

    verify(slotStatsFacade, never()).rollupHour(eq(start.plus(Duration.ofHours(48))));

    List<String> warns =
        appender.list.stream()
            .filter(e -> e.getLevel() == Level.WARN)
            .map(ILoggingEvent::getFormattedMessage)
            .toList();
    assertThat(warns).anyMatch(m -> m.contains("50") && m.contains("48"));
  }

  @Test
  void rollupOnce_retentionGap_warnsAndStillAdvances() {

    properties.setRetention(Duration.ofHours(1));
    when(slotStatsFacade.readRollupState())
        .thenReturn(stateAt(LAST_COMPLETED_HOUR.minus(Duration.ofHours(3))));
    when(slotStatsFacade.rollupHour(any(Instant.class))).thenReturn(true);

    Logger logger = (Logger) LoggerFactory.getLogger(SlotStatsRollupScheduler.class);
    Level originalLevel = logger.getLevel();
    logger.setLevel(Level.DEBUG);
    ListAppender<ILoggingEvent> appender = new ListAppender<>();
    appender.start();
    logger.addAppender(appender);
    try {

      scheduler.rollupOnce();
    } finally {
      logger.detachAppender(appender);
      logger.setLevel(originalLevel);
    }

    verify(slotStatsFacade).rollupHour(LAST_COMPLETED_HOUR.minus(Duration.ofHours(2)));
    verify(slotStatsFacade).rollupHour(LAST_COMPLETED_HOUR.minus(Duration.ofHours(1)));
    verify(slotStatsFacade).rollupHour(LAST_COMPLETED_HOUR);
    List<String> warns =
        appender.list.stream()
            .filter(e -> e.getLevel() == Level.WARN)
            .map(ILoggingEvent::getFormattedMessage)
            .toList();
    assertThat(warns).anyMatch(m -> m.contains("retention gap") && m.contains("2"));
  }

  @Test
  void rollupOnce_permanentRetention_noGapWarn() {

    properties.setRetention(Duration.ZERO);
    when(slotStatsFacade.readRollupState())
        .thenReturn(stateAt(LAST_COMPLETED_HOUR.minus(Duration.ofHours(3))));
    when(slotStatsFacade.rollupHour(any(Instant.class))).thenReturn(true);

    Logger logger = (Logger) LoggerFactory.getLogger(SlotStatsRollupScheduler.class);
    Level originalLevel = logger.getLevel();
    logger.setLevel(Level.DEBUG);
    ListAppender<ILoggingEvent> appender = new ListAppender<>();
    appender.start();
    logger.addAppender(appender);
    try {
      scheduler.rollupOnce();
    } finally {
      logger.detachAppender(appender);
      logger.setLevel(originalLevel);
    }

    assertThat(
            appender.list.stream()
                .filter(e -> e.getLevel() == Level.WARN)
                .map(ILoggingEvent::getFormattedMessage)
                .filter(m -> m.contains("retention gap"))
                .toList())
        .isEmpty();
  }

  @Test
  void rollupOnce_readStateFails_roundAbortedNotThrown() {

    when(slotStatsFacade.readRollupState()).thenThrow(new RuntimeException("meta db down"));

    assertThatCode(() -> scheduler.rollupOnce()).doesNotThrowAnyException();

    verify(slotStatsFacade, never()).rollupHour(any());

  }

  @Test
  void rollupOnce_hourLegFails_roundAbortedNotThrownAndLaterHoursUntouched() {

    when(slotStatsFacade.readRollupState())
        .thenReturn(stateAt(LAST_COMPLETED_HOUR.minus(Duration.ofHours(1))));
    when(slotStatsFacade.rollupHour(LAST_COMPLETED_HOUR))
        .thenThrow(new RuntimeException("commit lost"));

    assertThatCode(() -> scheduler.rollupOnce()).doesNotThrowAnyException();
    verify(slotStatsFacade, times(1)).rollupHour(any(Instant.class));
  }
}
