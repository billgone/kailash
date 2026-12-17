/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.cdprelay.remote;

import com.wxcount.kailash.cdprelay.core.RelayManager;
import java.time.Instant;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;

@Slf4j
public final class RelayExpirySweeper {

  private final RelayManager relayManager;

  public RelayExpirySweeper(RelayManager relayManager) {
    this.relayManager = relayManager;
  }

  @Scheduled(
      fixedDelayString = "${kailash.cdp-relay.remote.expiry-sweep-interval:5s}",
      initialDelayString = "${kailash.cdp-relay.remote.expiry-sweep-interval:5s}")
  public void sweepOnce() {
    int closed = relayManager.closeExpired(Instant.now());
    if (closed > 0) {
      log.info("[cdp-relay] closed {} expired slots by local TTL", closed);
    }
  }
}
