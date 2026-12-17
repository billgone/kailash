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
import com.wxcount.kailash.engine.slot.repository.SlotEntity;
import com.wxcount.kailash.sdk.dto.ProbeResult;
import com.wxcount.kailash.sdk.dto.SlotStatus;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.config.ScheduledTaskRegistrar;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class SlotStatsSamplerTest {

  @Mock private SlotStatsFacade slotStatsFacade;

  @Mock private ScheduledTaskRegistrar taskRegistrar;

  private SlotStatsProperties properties;

  private SlotStatsSampler sampler;

  @BeforeEach
  void setUp() {
    properties = new SlotStatsProperties();
    sampler = new SlotStatsSampler(slotStatsFacade, properties);
  }

  private SlotEntity slot(String slotId, SlotStatus status) {
    SlotEntity slot = new SlotEntity();
    slot.setSlotId(slotId);
    slot.setCategory("postgresql");
    slot.setOwner("user-" + slotId);
    slot.setTenantId("tenant-" + slotId);
    slot.setStatus(status);
    return slot;
  }

  @Test
  void sampleOnce_oneRowPerSlot_attributionColumnsFromSlotRow() {

    SlotEntity slotA = slot("slot-a", SlotStatus.PROVISIONED);
    SlotEntity slotB = slot("slot-b", SlotStatus.PROVISIONED);
    when(slotStatsFacade.listSampleableSlots()).thenReturn(List.of(slotA, slotB));
    ProbeResult.StatsProbe statsA =
        new ProbeResult.StatsProbe("slot-a", 42L, "1.2gb", Map.of("tables", 3));
    ProbeResult.StatsProbe statsB = new ProbeResult.StatsProbe("slot-b", -1L, "unknown", null);
    when(slotStatsFacade.probeStats(slotA)).thenReturn(statsA);
    when(slotStatsFacade.probeStats(slotB)).thenReturn(statsB);

    sampler.sampleOnce();

    verify(slotStatsFacade).insertSample(slotA, statsA);
    verify(slotStatsFacade).insertSample(slotB, statsB);
    verify(slotStatsFacade, times(2)).insertSample(any(SlotEntity.class), any());
  }

  @Test
  void sampleOnce_probeFails_slotSkipped_othersSampled_firstWarnThenRepeatDebug() {

    SlotEntity slotBad = slot("slot-bad", SlotStatus.PROVISIONED);
    SlotEntity slotGood = slot("slot-good", SlotStatus.PROVISIONED);
    when(slotStatsFacade.listSampleableSlots()).thenReturn(List.of(slotBad, slotGood));
    when(slotStatsFacade.probeStats(slotBad)).thenThrow(new RuntimeException("connection refused"));
    ProbeResult.StatsProbe statsGood = new ProbeResult.StatsProbe("slot-good", 7L, "1kb", null);
    when(slotStatsFacade.probeStats(slotGood)).thenReturn(statsGood);

    Logger logger = (Logger) LoggerFactory.getLogger(SlotStatsSampler.class);
    Level originalLevel = logger.getLevel();
    logger.setLevel(Level.DEBUG);
    ListAppender<ILoggingEvent> appender = new ListAppender<>();
    appender.start();
    logger.addAppender(appender);
    try {

      sampler.sampleOnce();
      sampler.sampleOnce();
    } finally {
      logger.detachAppender(appender);
      logger.setLevel(originalLevel);
    }

    verify(slotStatsFacade, times(2)).insertSample(slotGood, statsGood);
    verify(slotStatsFacade, never()).insertSample(eq(slotBad), any());

    List<ILoggingEvent> badWarns =
        appender.list.stream()
            .filter(e -> e.getLevel() == Level.WARN)
            .filter(e -> e.getFormattedMessage().contains("slot-bad"))
            .toList();
    List<ILoggingEvent> badDebugs =
        appender.list.stream()
            .filter(e -> e.getLevel() == Level.DEBUG)
            .filter(e -> e.getFormattedMessage().contains("slot-bad"))
            .toList();
    assertThat(badWarns).hasSize(1);
    assertThat(badDebugs).hasSize(1);
    assertThat(badDebugs.get(0).getFormattedMessage()).contains("connection refused");
  }

  @Test
  void sampleOnce_recoveredAfterFailure_infoLogged() {

    SlotEntity slotFlaky = slot("slot-flaky", SlotStatus.PROVISIONED);
    when(slotStatsFacade.listSampleableSlots()).thenReturn(List.of(slotFlaky));
    ProbeResult.StatsProbe stats = new ProbeResult.StatsProbe("slot-flaky", 5L, "2kb", null);
    when(slotStatsFacade.probeStats(slotFlaky))
        .thenThrow(new RuntimeException("boom"))
        .thenReturn(stats);

    Logger logger = (Logger) LoggerFactory.getLogger(SlotStatsSampler.class);
    Level originalLevel = logger.getLevel();
    logger.setLevel(Level.DEBUG);
    ListAppender<ILoggingEvent> appender = new ListAppender<>();
    appender.start();
    logger.addAppender(appender);
    try {
      sampler.sampleOnce();
      sampler.sampleOnce();
    } finally {
      logger.detachAppender(appender);
      logger.setLevel(originalLevel);
    }

    verify(slotStatsFacade).insertSample(slotFlaky, stats);
    assertThat(
            appender.list.stream()
                .filter(e -> e.getLevel() == Level.INFO)
                .map(ILoggingEvent::getFormattedMessage)
                .filter(m -> m.contains("slot-flaky"))
                .toList())
        .anyMatch(m -> m.contains("recovered"));
  }

  @Test
  void sampleOnce_listFailure_roundAbortedNotThrown() {

    when(slotStatsFacade.listSampleableSlots()).thenThrow(new RuntimeException("meta db down"));

    assertThatCode(() -> sampler.sampleOnce()).doesNotThrowAnyException();

    verify(slotStatsFacade).listSampleableSlots();

    verify(slotStatsFacade, never()).probeStats(any());
    verify(slotStatsFacade, never()).insertSample(any(), any());

  }

  @Test
  void configureTasks_disabled_noTaskRegistered() {

    properties.setEnabled(false);

    sampler.configureTasks(taskRegistrar);

    verify(taskRegistrar, never()).addFixedDelayTask(any(), any());

  }

  @Test
  void configureTasks_enabled_taskRegisteredWithSampleInterval() {

    properties.setEnabled(true);
    properties.setSampleInterval(Duration.ofSeconds(20));

    sampler.configureTasks(taskRegistrar);

    verify(taskRegistrar).addFixedDelayTask(any(), eq(Duration.ofSeconds(20)));
  }
}
