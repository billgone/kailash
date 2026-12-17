/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.slot.scheduler;

import com.wxcount.kailash.engine.slot.SlotStatsProperties;
import com.wxcount.kailash.engine.slot.facade.SlotStatsFacade;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.scheduling.config.ScheduledTaskRegistrar;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class SlotStatsRetentionCleanerTest {

  @Mock private SlotStatsFacade slotStatsFacade;

  @Mock private ScheduledTaskRegistrar taskRegistrar;

  private SlotStatsProperties properties;

  private SlotStatsRetentionCleaner cleaner;

  @BeforeEach
  void setUp() {
    properties = new SlotStatsProperties();
    cleaner = new SlotStatsRetentionCleaner(slotStatsFacade, properties);
  }

  @Test
  void cleaner_deletesRowsOlderThanRetention() {

    properties.setRetention(Duration.ofDays(30));

    when(slotStatsFacade.sweepRetention(
            argThat(
                cutoff ->
                    cutoff.isAfter(Instant.now().minus(30, ChronoUnit.DAYS).minusSeconds(60))
                        && cutoff.isBefore(
                            Instant.now().minus(30, ChronoUnit.DAYS).plusSeconds(60)))))
        .thenReturn(9L);

    cleaner.sweepOnce();

    ArgumentCaptor<Instant> captor = ArgumentCaptor.forClass(Instant.class);
    verify(slotStatsFacade).sweepRetention(captor.capture());
    Instant expectedCutoff = Instant.now().minus(30, ChronoUnit.DAYS);
    assertThat(captor.getValue())
        .isAfter(expectedCutoff.minusSeconds(60))
        .isBefore(expectedCutoff.plusSeconds(60));
  }

  @Test
  void cleaner_retentionZero_noTaskRegistered() {

    properties.setRetention(Duration.ZERO);

    cleaner.configureTasks(taskRegistrar);

    verify(taskRegistrar, never()).addFixedDelayTask(any(), any());

  }

  @Test
  void cleaner_retentionNegative_noTaskRegistered() {

    properties.setRetention(Duration.ofSeconds(-1));

    cleaner.configureTasks(taskRegistrar);

    verify(taskRegistrar, never()).addFixedDelayTask(any(), any());

  }

  @Test
  void cleaner_normalRetention_taskRegisteredWithScanInterval() {

    properties.setRetention(Duration.ofDays(30));
    properties.setRetentionScanInterval(Duration.ofSeconds(1));

    cleaner.configureTasks(taskRegistrar);

    verify(taskRegistrar).addFixedDelayTask(any(), eq(Duration.ofSeconds(1)));
  }

  @Test
  void cleaner_sweepFailure_loggedNotThrown() {

    properties.setRetention(Duration.ofDays(30));
    when(slotStatsFacade.sweepRetention(any(Instant.class)))
        .thenThrow(new RuntimeException("DB connection lost"));

    assertThatCode(() -> cleaner.sweepOnce()).doesNotThrowAnyException();
  }
}
