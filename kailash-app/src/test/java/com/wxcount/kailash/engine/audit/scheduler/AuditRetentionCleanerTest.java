/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.audit.scheduler;

import com.wxcount.kailash.engine.audit.AuditRetentionProperties;
import com.wxcount.kailash.engine.audit.facade.AuditFacade;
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

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class AuditRetentionCleanerTest {

  @Mock private AuditFacade auditFacade;

  @Mock private ScheduledTaskRegistrar taskRegistrar;

  private AuditRetentionProperties properties;

  @BeforeEach
  void setUp() {
    properties = new AuditRetentionProperties();
  }

  @Test
  void cleaner_deletesExpiredEvents() {

    properties.setRetention(Duration.ofHours(720));
    properties.setRetentionScanInterval(Duration.ofSeconds(1));

    AuditRetentionCleaner cleaner = new AuditRetentionCleaner(auditFacade, properties);

    when(auditFacade.sweepRetention(
            argThat(
                cutoff ->
                    cutoff.isAfter(Instant.now().minus(720, ChronoUnit.HOURS).minusSeconds(60))
                        && cutoff.isBefore(
                            Instant.now().minus(720, ChronoUnit.HOURS).plusSeconds(60)))))
        .thenReturn(15L);

    cleaner.sweepOnce();

    ArgumentCaptor<Instant> captor = ArgumentCaptor.forClass(Instant.class);
    verify(auditFacade).sweepRetention(captor.capture());

    Instant cutoff = captor.getValue();
    Instant expectedCutoff = Instant.now().minus(720, ChronoUnit.HOURS);
    assertThatCode(
            () -> {
              org.assertj.core.api.Assertions.assertThat(cutoff)
                  .isAfter(expectedCutoff.minusSeconds(60))
                  .isBefore(expectedCutoff.plusSeconds(60));
            })
        .doesNotThrowAnyException();
  }

  @Test
  void cleaner_retentionZero_noTaskRegistered() {

    properties.setRetention(Duration.ZERO);

    AuditRetentionCleaner cleaner = new AuditRetentionCleaner(auditFacade, properties);

    cleaner.configureTasks(taskRegistrar);

    verify( taskRegistrar, never()).addFixedDelayTask(org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.any());

  }

  @Test
  void cleaner_retentionNegative_noTaskRegistered() {

    properties.setRetention(Duration.ofSeconds(-1));

    AuditRetentionCleaner cleaner = new AuditRetentionCleaner(auditFacade, properties);

    cleaner.configureTasks(taskRegistrar);

    verify( taskRegistrar, never()).addFixedDelayTask(org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.any());

  }

  @Test
  void cleaner_sweepFailure_loggedNotThrown() {

    properties.setRetention(Duration.ofHours(720));

    AuditRetentionCleaner cleaner = new AuditRetentionCleaner(auditFacade, properties);

    when(auditFacade.sweepRetention(org.mockito.ArgumentMatchers.any(Instant.class)))
        .thenThrow(new RuntimeException("DB connection lost"));

    assertThatCode(() -> cleaner.sweepOnce()).doesNotThrowAnyException();
  }

  @Test
  void cleaner_normalRetention_taskRegistered() {

    properties.setRetention(Duration.ofHours(720));
    properties.setRetentionScanInterval(Duration.ofSeconds(1));

    AuditRetentionCleaner cleaner = new AuditRetentionCleaner(auditFacade, properties);

    cleaner.configureTasks(taskRegistrar);

    verify(taskRegistrar)
        .addFixedDelayTask(
            org.mockito.ArgumentMatchers.any(),
            org.mockito.ArgumentMatchers.eq(Duration.ofSeconds(1)));
  }
}
