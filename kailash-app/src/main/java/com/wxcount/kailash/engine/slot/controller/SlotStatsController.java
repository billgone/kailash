/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.slot.controller;

import com.wxcount.common.exception.BadRequestException;
import com.wxcount.kailash.engine.slot.facade.SlotStatsFacade;
import com.wxcount.kailash.sdk.api.SlotStatsApi;
import com.wxcount.kailash.sdk.dto.SlotStatsHourlyPage;
import com.wxcount.kailash.sdk.dto.SlotStatsSamplePage;
import com.wxcount.kailash.sdk.error.KailashErrorCode;
import io.swagger.v3.oas.annotations.Operation;
import java.time.Instant;
import java.util.List;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api")
public class SlotStatsController implements SlotStatsApi {

  private static final int MAX_SIZE = 100;

  private final SlotStatsFacade slotStatsFacade;

  public SlotStatsController(SlotStatsFacade slotStatsFacade) {
    this.slotStatsFacade = slotStatsFacade;
  }

  @Operation(operationId = "listSamples")
  @GetMapping("/slot-stats/samples")
  public SlotStatsSamplePage listSamplesEndpoint(
      @RequestParam(required = false) String slotId,
      @RequestParam(required = false) List<String> category,
      @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME)
          Instant from,
      @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME)
          Instant to,
      @RequestParam(defaultValue = "0") int page,
      @RequestParam(defaultValue = "20") int size,
      @RequestParam(required = false) String sort,
      @RequestParam(required = false) String owner) {
    requirePage(page);
    requireSize(size);
    requireWindow(from, to);
    return listSamples(slotId, cleanCategories(category), from, to, page, size, sort, owner);
  }

  @Operation(operationId = "listHourly")
  @GetMapping("/slot-stats/hourly")
  public SlotStatsHourlyPage listHourlyEndpoint(
      @RequestParam(required = false) List<String> category,
      @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME)
          Instant from,
      @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME)
          Instant to,
      @RequestParam(defaultValue = "0") int page,
      @RequestParam(defaultValue = "20") int size,
      @RequestParam(required = false) String sort,
      @RequestParam(required = false) String owner) {
    requirePage(page);
    requireSize(size);
    requireWindow(from, to);
    return listHourly(cleanCategories(category), from, to, page, size, sort, owner);
  }

  @Override
  public SlotStatsSamplePage listSamples(
      String slotId,
      List<String> category,
      Instant from,
      Instant to,
      int page,
      int size,
      String sort,
      String owner) {
    return slotStatsFacade.listSamples(slotId, category, from, to, page, size, sort, owner);
  }

  @Override
  public SlotStatsHourlyPage listHourly(
      List<String> category,
      Instant from,
      Instant to,
      int page,
      int size,
      String sort,
      String owner) {
    return slotStatsFacade.listHourly(category, from, to, page, size, sort, owner);
  }

  private static List<String> cleanCategories(List<String> raw) {
    if (raw == null) {
      return List.of();
    }
    return raw.stream().map(String::trim).filter(s -> !s.isEmpty()).toList();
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
