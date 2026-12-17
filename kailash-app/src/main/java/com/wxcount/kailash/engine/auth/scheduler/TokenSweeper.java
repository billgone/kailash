/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.auth.scheduler;

import com.wxcount.kailash.engine.auth.AuthProperties;
import com.wxcount.kailash.engine.auth.facade.AuthFacade;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.SchedulingConfigurer;
import org.springframework.scheduling.config.ScheduledTaskRegistrar;
import org.springframework.stereotype.Component;

@Slf4j
@Component
public class TokenSweeper implements SchedulingConfigurer {

  private final AuthFacade authFacade;
  private final AuthProperties properties;

  public TokenSweeper(AuthFacade authFacade, AuthProperties properties) {
    this.authFacade = authFacade;
    this.properties = properties;
  }

  @Override
  public void configureTasks(ScheduledTaskRegistrar taskRegistrar) {
    taskRegistrar.addFixedDelayTask(this::sweep, properties.getScanInterval());
  }

  void sweep() {
    try {
      authFacade.sweepExpiredTokens();
    } catch (Exception e) {
      log.error("[token-sweeper] sweep round failed unexpectedly", e);
    }
  }
}
