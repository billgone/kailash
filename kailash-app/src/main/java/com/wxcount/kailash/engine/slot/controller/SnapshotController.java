/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.slot.controller;

import com.wxcount.kailash.engine.slot.facade.SnapshotFacade;
import com.wxcount.kailash.sdk.api.SnapshotApi;
import io.swagger.v3.oas.annotations.Operation;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api")
public class SnapshotController implements SnapshotApi {

  private final SnapshotFacade facade;

  public SnapshotController(SnapshotFacade facade) {
    this.facade = facade;
  }

  @Operation(operationId = "restore")
  @PostMapping("/snapshots/{snapshotId}/restore")
  public void restoreEndpoint(@PathVariable String snapshotId) {
    restore(snapshotId);
  }

  @Operation(operationId = "deleteSnapshot")
  @DeleteMapping("/snapshots/{snapshotId}")
  public void deleteSnapshotEndpoint(@PathVariable String snapshotId) {
    deleteSnapshot(snapshotId);
  }

  @Override
  public void restore(String snapshotId) {
    facade.restore(snapshotId);
  }

  @Override
  public void deleteSnapshot(String snapshotId) {
    facade.deleteSnapshot(snapshotId);
  }
}
