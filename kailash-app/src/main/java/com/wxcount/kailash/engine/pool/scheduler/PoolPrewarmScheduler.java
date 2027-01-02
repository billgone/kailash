/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.pool.scheduler;

import com.wxcount.kailash.engine.slot.facade.PoolFacade;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
public class PoolPrewarmScheduler {

  private final PoolFacade poolFacade;

  public PoolPrewarmScheduler(PoolFacade poolFacade) {
    this.poolFacade = poolFacade;
  }

  @Scheduled(fixedDelayString = "${kailash.pool.prewarm-scan-interval:1s}")
  public void prewarmPending() {
    poolFacade.prewarmPendingAgents();
  }
}
