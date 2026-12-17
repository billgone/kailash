/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.cdprelay.remote;

import com.wxcount.common.exception.BaseException;
import com.wxcount.common.exception.ForbiddenException;
import com.wxcount.common.exception.UnauthorizedException;
import com.wxcount.kailash.cdprelay.core.RelayManager;
import java.util.Set;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.web.client.ResourceAccessException;

@Slf4j
public final class RelayAlivePoller {

  private final RelayManager relayManager;
  private final DataplaneClient dataplaneClient;

  public RelayAlivePoller(RelayManager relayManager, DataplaneClient dataplaneClient) {
    this.relayManager = relayManager;
    this.dataplaneClient = dataplaneClient;
  }

  @Scheduled(
      fixedDelayString = "${kailash.cdp-relay.remote.alive-poll-interval:30s}",
      initialDelayString = "${kailash.cdp-relay.remote.alive-poll-interval:30s}")
  public void pollOnce() {
    Set<String> slotIds = relayManager.activeSlotIds();
    if (slotIds.isEmpty()) {
      return;
    }
    try {
      Set<String> alive = dataplaneClient.alive(slotIds);
      for (String slotId : slotIds) {
        if (!alive.contains(slotId)) {
          relayManager.closeSlot(slotId, "slot released");
        }
      }
    } catch (UnauthorizedException | ForbiddenException e) {
      log.warn(
          "[cdp-relay] alive poll rejected, check control plane service credentials; "
              + "keep existing bridges and retry next round: {}",
          e.toString());
    } catch (BaseException | ResourceAccessException e) {
      log.warn(
          "[cdp-relay] alive poll failed, keep existing bridges and retry next round: {}",
          e.toString());
    }
  }
}
