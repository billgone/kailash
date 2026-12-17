/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.slot.controller;

import com.wxcount.common.exception.BadRequestException;
import com.wxcount.kailash.engine.slot.facade.UsageFacade;
import com.wxcount.kailash.sdk.api.UsageApi;
import com.wxcount.kailash.sdk.dto.UsageSummaryPage;
import com.wxcount.kailash.sdk.error.KailashErrorCode;
import io.swagger.v3.oas.annotations.Operation;
import java.time.Instant;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api")
public class UsageController implements UsageApi {

  private static final int MAX_SIZE = 100;

  private final UsageFacade usageFacade;

  public UsageController(UsageFacade usageFacade) {
    this.usageFacade = usageFacade;
  }

  @Operation(operationId = "usageSummary")
  @GetMapping("/usage/summary")
  public UsageSummaryPage summaryEndpoint(
      @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME)
          Instant from,
      @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME)
          Instant to,
      @RequestParam(defaultValue = "0") int page,
      @RequestParam(defaultValue = "20") int size,
      @RequestParam(required = false) String owner) {
    requirePage(page);
    requireSize(size);
    requireWindow(from, to);
    return usageSummary(from, to, page, size, owner);
  }

  @Override
  public UsageSummaryPage usageSummary(Instant from, Instant to, int page, int size, String owner) {
    return usageFacade.usageSummary(from, to, page, size, owner);
  }

  private static void requirePage(int page) {
    if (page < 0) {
      throw new BadRequestException(
          KailashErrorCode.INVALID_ARGUMENT, "page must be >= 0, got: " + page);
    }
  }

  private static void requireSize(int size) {
    if (size < 1 || size > MAX_SIZE) {
      throw new BadRequestException(
          KailashErrorCode.INVALID_ARGUMENT,
          "size must be between 1 and " + MAX_SIZE + ", got: " + size);
    }
  }

  private static void requireWindow(Instant from, Instant to) {
    if (from != null && to != null && from.isAfter(to)) {
      throw new BadRequestException(
          KailashErrorCode.INVALID_ARGUMENT, "from must not be after to: " + from + " > " + to);
    }
  }
}
