/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.slot.service;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.wxcount.common.exception.BadRequestException;
import com.wxcount.kailash.engine.auth.repository.UserEntity;
import com.wxcount.kailash.engine.auth.repository.UserRepository;
import com.wxcount.kailash.engine.slot.repository.SnapshotRepository;
import com.wxcount.kailash.sdk.error.SlotErrorCode;
import java.util.Optional;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.slf4j.LoggerFactory;
import org.springframework.mock.env.MockEnvironment;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class SnapshotQuotaGuardTest {

  private static final long TWENTY_GB = 20L * 1024 * 1024 * 1024;

  @Mock private SnapshotRepository snapshotRepository;
  @Mock private UserRepository userRepository;

  private MockEnvironment environment;

  private SnapshotQuotaGuard guard;

  private Logger guardLogger;

  private ListAppender<ILoggingEvent> guardLogEvents;

  @BeforeEach
  void setUp() {
    environment = new MockEnvironment();
    guard = new SnapshotQuotaGuard(snapshotRepository, userRepository, environment);
    lenient()
        .when(userRepository.findByIdForUpdate(anyString()))
        .thenReturn(Optional.of(new UserEntity()));
    guardLogger = (Logger) LoggerFactory.getLogger(SnapshotQuotaGuard.class);
    guardLogEvents = new ListAppender<>();
    guardLogEvents.start();
    guardLogger.addAppender(guardLogEvents);
  }

  @AfterEach
  void tearDown() {
    guardLogger.detachAppender(guardLogEvents);
  }

  @Test
  void defaultsUnconfigured_blockTwentyFirstSnapshot() {
    when(snapshotRepository.countByOwner("user-1")).thenReturn(20L);
    assertThatThrownBy(() -> guard.checkQuotaOnCreate("user-1"))
        .isInstanceOfSatisfying(
            BadRequestException.class,
            e -> assertThat(e.getErrorCode()).isEqualTo(SlotErrorCode.SNAPSHOT_QUOTA_EXCEEDED));

    assertThat(guardLogEvents.list)
        .anySatisfy(
            e -> {
              assertThat(e.getLevel()).isEqualTo(Level.WARN);
              assertThat(e.getFormattedMessage())
                  .contains("per-owner count quota exceeded")
                  .contains("owner=user-1")
                  .contains("current=20")
                  .contains("limit=20");
            });
  }

  @Test
  void defaultsUnconfigured_blockWhenTotalBytesOver20GB() {
    when(snapshotRepository.sumAllSizes()).thenReturn(TWENTY_GB + 1);
    assertThatThrownBy(() -> guard.checkQuotaOnCreate("user-1"))
        .isInstanceOfSatisfying(
            BadRequestException.class,
            e -> assertThat(e.getErrorCode()).isEqualTo(SlotErrorCode.SNAPSHOT_QUOTA_EXCEEDED));
  }

  @Test
  void defaultsUnconfigured_perOwnerBytesStayUnlimited() {

    lenient().when(snapshotRepository.sumSizeByOwner("user-1")).thenReturn(Long.MAX_VALUE);
    assertThatCode(() -> guard.checkQuotaOnCreate("user-1")).doesNotThrowAnyException();
  }

  @Test
  void explicitMaxPerOwnerOverridesDefault() {
    environment.withProperty("kailash.snapshot.max-per-owner", "999");
    when(snapshotRepository.countByOwner("user-1")).thenReturn(20L);
    assertThatCode(() -> guard.checkQuotaOnCreate("user-1")).doesNotThrowAnyException();

    assertThat(guardLogEvents.list)
        .noneMatch(e -> e.getFormattedMessage().contains("quota exceeded"));
  }

  @Test
  void countQuotaExceededThrows400() {
    environment.withProperty("kailash.snapshot.max-per-owner", "2");
    when(snapshotRepository.countByOwner("user-1")).thenReturn(2L);
    assertThatThrownBy(() -> guard.checkQuotaOnCreate("user-1"))
        .isInstanceOfSatisfying(
            BadRequestException.class,
            e -> assertThat(e.getErrorCode()).isEqualTo(SlotErrorCode.SNAPSHOT_QUOTA_EXCEEDED));

    assertThat(guardLogEvents.list)
        .anySatisfy(
            e -> {
              assertThat(e.getLevel()).isEqualTo(Level.WARN);
              assertThat(e.getFormattedMessage())
                  .contains("per-owner count quota exceeded")
                  .contains("owner=user-1")
                  .contains("current=2")
                  .contains("limit=2");
            });
  }

  @Test
  void bytesQuotaExceededThrows400() {
    environment.withProperty("kailash.snapshot.max-bytes-per-owner", "100");
    when(snapshotRepository.sumSizeByOwner("user-1")).thenReturn(101L);
    assertThatThrownBy(() -> guard.checkQuotaOnCreate("user-1"))
        .isInstanceOfSatisfying(
            BadRequestException.class,
            e -> assertThat(e.getErrorCode()).isEqualTo(SlotErrorCode.SNAPSHOT_QUOTA_EXCEEDED));

    assertThat(guardLogEvents.list)
        .anySatisfy(
            e -> {
              assertThat(e.getLevel()).isEqualTo(Level.WARN);
              assertThat(e.getFormattedMessage())
                  .contains("per-owner bytes quota exceeded")
                  .contains("owner=user-1")
                  .contains("current=101")
                  .contains("limit=100");
            });
  }

  @Test
  void totalBytesQuotaExceededThrows400() {
    environment.withProperty("kailash.snapshot.max-total-bytes", "1000");
    when(snapshotRepository.sumAllSizes()).thenReturn(1001L);
    assertThatThrownBy(() -> guard.checkQuotaOnCreate("user-1"))
        .isInstanceOfSatisfying(
            BadRequestException.class,
            e -> assertThat(e.getErrorCode()).isEqualTo(SlotErrorCode.SNAPSHOT_QUOTA_EXCEEDED));

    assertThat(guardLogEvents.list)
        .anySatisfy(
            e -> {
              assertThat(e.getLevel()).isEqualTo(Level.WARN);
              assertThat(e.getFormattedMessage())
                  .contains("total bytes quota exceeded")
                  .contains("current=1001")
                  .contains("limit=1000");
            });
  }

  @Test
  void missingOwnerRowSkipsCheck() {
    when(userRepository.findByIdForUpdate("ghost")).thenReturn(Optional.empty());
    assertThatCode(() -> guard.checkQuotaOnCreate("ghost")).doesNotThrowAnyException();
  }
}
