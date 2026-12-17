/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.slot.controller;

import com.wxcount.common.exception.BadRequestException;
import com.wxcount.kailash.engine.slot.facade.ProbeFacade;
import com.wxcount.kailash.sdk.api.ProbeApi;
import com.wxcount.kailash.sdk.dto.ProbeResult;
import com.wxcount.kailash.sdk.error.KailashErrorCode;
import io.swagger.v3.oas.annotations.Operation;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api")
public class ProbeController implements ProbeApi {

  private static final int MAX_PAGE_SIZE = 200;

  private final ProbeFacade facade;

  public ProbeController(ProbeFacade facade) {
    this.facade = facade;
  }

  @Operation(operationId = "health")
  @GetMapping("/slots/{slotId}/health")
  public ProbeResult.HealthProbe healthEndpoint(@PathVariable String slotId) {
    return health(slotId);
  }

  @Operation(operationId = "logs")
  @GetMapping("/slots/{slotId}/logs")
  public ProbeResult.LogsProbe logsEndpoint(
      @PathVariable String slotId,
      @RequestParam(defaultValue = "0") int page,
      @RequestParam(defaultValue = "50") int size,
      @RequestParam(required = false) String query) {
    return logs(slotId, requirePage(page), requireSize(size), query);
  }

  @Operation(operationId = "stats")
  @GetMapping("/slots/{slotId}/stats")
  public ProbeResult.StatsProbe statsEndpoint(@PathVariable String slotId) {
    return stats(slotId);
  }

  @Override
  public ProbeResult.HealthProbe health(String slotId) {
    return facade.health(slotId);
  }

  @Override
  public ProbeResult.LogsProbe logs(String slotId, int page, int size, String query) {
    return facade.logs(slotId, page, size, query);
  }

  @Override
  public ProbeResult.StatsProbe stats(String slotId) {
    return facade.stats(slotId);
  }

  private static int requirePage(int page) {
    if (page < 0) {
      throw badArgument("page must be >= 0, got: " + page);
    }
    return page;
  }

  private static int requireSize(int size) {
    if (size < 1 || size > MAX_PAGE_SIZE) {
      throw badArgument("size must be between 1 and " + MAX_PAGE_SIZE + ", got: " + size);
    }
    return size;
  }

  private static BadRequestException badArgument(String message) {
    return new BadRequestException(KailashErrorCode.INVALID_ARGUMENT, message);
  }
}
