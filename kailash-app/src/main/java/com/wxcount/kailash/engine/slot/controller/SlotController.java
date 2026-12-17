/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.slot.controller;

import com.wxcount.kailash.engine.slot.facade.SlotFacade;
import com.wxcount.kailash.sdk.api.SlotApi;
import com.wxcount.kailash.sdk.auth.AuthContext;
import com.wxcount.kailash.sdk.dto.AcquireRequest;
import com.wxcount.kailash.sdk.dto.ProvisionRequest;
import com.wxcount.kailash.sdk.dto.Slot;
import com.wxcount.kailash.sdk.dto.Snapshot;
import com.wxcount.kailash.sdk.dto.SnapshotCreateRequest;
import io.swagger.v3.oas.annotations.Operation;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api")
public class SlotController implements SlotApi {

  private final SlotFacade facade;

  public SlotController(SlotFacade facade) {
    this.facade = facade;
  }

  @Operation(operationId = "acquire")
  @PostMapping("/slots")
  public Slot acquireEndpoint(@Valid @RequestBody AcquireRequest request) {
    return acquire(request);
  }

  @Operation(operationId = "release")
  @DeleteMapping("/slots/{slotId}")
  public void releaseEndpoint(@PathVariable String slotId) {
    release(slotId);
  }

  @Operation(operationId = "provision")
  @PostMapping("/slots/{slotId}/provision")
  public void provisionEndpoint(@PathVariable String slotId, @RequestBody ProvisionRequest body) {
    provision(slotId, body);
  }

  @Operation(operationId = "snapshot")
  @PostMapping("/slots/{slotId}/snapshot")
  public Snapshot snapshotEndpoint(
      @PathVariable String slotId, @RequestBody(required = false) SnapshotCreateRequest body) {
    return snapshot(slotId, body);
  }

  @Override
  public Slot acquire(AcquireRequest request) {

    return facade.acquireWithWait(request, AuthContext.get().userId());
  }

  @Override
  public void release(String slotId) {
    facade.release(slotId);
  }

  @Override
  public void provision(String slotId, ProvisionRequest body) {
    facade.provision(slotId, body);
  }

  @Override
  public Snapshot snapshot(String slotId, SnapshotCreateRequest body) {
    return facade.snapshot(slotId, body);
  }
}
