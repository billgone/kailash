/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.auth.scheduler;

import com.wxcount.kailash.engine.auth.AuthProperties;
import com.wxcount.kailash.engine.auth.facade.AuthFacade;
import java.time.Duration;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.scheduling.config.ScheduledTaskRegistrar;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class TokenSweeperTest {

  @Mock private AuthFacade authFacade;
  @Mock private AuthProperties properties;

  @Test
  @DisplayName("sweep: delegates to facade transactional sweep exactly once")
  void sweep_delegatesToFacade() {
    TokenSweeper sweeper = new TokenSweeper(authFacade, properties);

    sweeper.sweep();

    verify(authFacade).sweepExpiredTokens();
    verifyNoMoreInteractions(authFacade);
  }

  @Test
  @DisplayName("sweep: handles facade exception gracefully")
  void sweep_handlesException() {
    TokenSweeper sweeper = new TokenSweeper(authFacade, properties);
    doThrow(new RuntimeException("DB error")).when(authFacade).sweepExpiredTokens();

    sweeper.sweep();

    verify(authFacade).sweepExpiredTokens();
  }

  @Test
  @DisplayName("configureTasks: registers task with scan interval from properties")
  void configureTasks_registersWithInterval() {
    when(properties.getScanInterval()).thenReturn(Duration.ofSeconds(60));
    TokenSweeper sweeper = new TokenSweeper(authFacade, properties);

    ScheduledTaskRegistrar registrar = new ScheduledTaskRegistrar();

    sweeper.configureTasks(registrar);

    assertThat(registrar.hasTasks()).isTrue();
  }
}
