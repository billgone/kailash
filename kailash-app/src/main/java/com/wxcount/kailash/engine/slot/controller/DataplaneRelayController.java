/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.slot.controller;

import com.wxcount.kailash.cdprelay.remote.dto.RelayAliveRequest;
import com.wxcount.kailash.cdprelay.remote.dto.RelayAliveResponse;
import com.wxcount.kailash.cdprelay.remote.dto.RelayAuthorization;
import com.wxcount.kailash.cdprelay.remote.dto.RelayAuthorizeRequest;
import com.wxcount.kailash.engine.slot.facade.SlotFacade;
import com.wxcount.kailash.sdk.auth.AuthContext;
import io.swagger.v3.oas.annotations.Hidden;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/internal/dataplane/cdp-relay")
@Hidden
public class DataplaneRelayController {

  private final SlotFacade slotFacade;

  public DataplaneRelayController(SlotFacade slotFacade) {
    this.slotFacade = slotFacade;
  }

  @PostMapping("/authorize")
  public RelayAuthorization authorize(@Validated @RequestBody RelayAuthorizeRequest request) {
    return slotFacade.relayAuthorize(request.slotId(), AuthContext.get());
  }

  @PostMapping("/alive")
  public RelayAliveResponse alive(@Validated @RequestBody RelayAliveRequest request) {
    return new RelayAliveResponse(slotFacade.relayAliveSlots(request.slotIds(), AuthContext.get()));
  }
}
