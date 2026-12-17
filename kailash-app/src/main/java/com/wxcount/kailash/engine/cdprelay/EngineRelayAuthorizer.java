/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.cdprelay;

import com.wxcount.kailash.cdprelay.seam.RelayAuthorizer;
import com.wxcount.kailash.engine.slot.facade.SlotFacade;
import com.wxcount.kailash.engine.slot.repository.SlotEntity;
import com.wxcount.kailash.sdk.auth.AuthContext;

public final class EngineRelayAuthorizer implements RelayAuthorizer {

  private final SlotFacade slotFacade;

  public EngineRelayAuthorizer(SlotFacade slotFacade) {
    this.slotFacade = slotFacade;
  }

  @Override
  public SlotView authorize(String slotId) {

    return slotFacade.relaySlotView(slotFacade.relayCheckConnect(slotId, AuthContext.get()));
  }
}
