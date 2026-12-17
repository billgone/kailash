/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.slot.controller;

import com.wxcount.common.exception.BadRequestException;
import com.wxcount.kailash.engine.config.SlotSortWhitelist;
import com.wxcount.kailash.engine.slot.facade.SlotQueryApi;
import com.wxcount.kailash.engine.slot.facade.SlotQueryFacade;
import com.wxcount.kailash.engine.slot.service.SlotListQuery;
import com.wxcount.kailash.engine.slot.service.SnapshotListQuery;
import com.wxcount.kailash.sdk.dto.SlotStatus;
import com.wxcount.kailash.sdk.dto.SlotView;
import com.wxcount.kailash.sdk.dto.Snapshot;
import com.wxcount.kailash.sdk.error.KailashErrorCode;
import io.swagger.v3.oas.annotations.Operation;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import org.springframework.data.domain.Page;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api")
public class SlotListController implements SlotQueryApi {

  private static final int MAX_SIZE = 100;

  private static final String DEFAULT_SORT = "createdAt,desc";

  private final SlotQueryFacade slotQueryFacade;

  public SlotListController(SlotQueryFacade slotQueryFacade) {
    this.slotQueryFacade = slotQueryFacade;
  }

  @Operation(operationId = "listSlots")
  @GetMapping("/slots")
  public Page<SlotView> listSlotsEndpoint(
      @RequestParam(required = false) String category,
      @RequestParam(required = false) String status,
      @RequestParam(required = false) String ownerUsername,
      @RequestParam(required = false) String callerApp,
      @RequestParam(required = false) String callerRun,
      @RequestParam(required = false) String q,
      @RequestParam(defaultValue = "0") int page,
      @RequestParam(defaultValue = "20") int size,
      @RequestParam(defaultValue = DEFAULT_SORT) String sort) {
    ParsedSort parsed = parsedSort(sort, SlotSortWhitelist.SLOT_SORT_FIELDS);
    return listSlots(
        new SlotListQuery(
            csvList(category),
            parseStatuses(status),
            csvList(ownerUsername),
            csvList(callerApp),
            csvList(callerRun),
            q,
            requirePage(page),
            requireSize(size),
            parsed.field(),
            parsed.asc()));
  }

  @Operation(operationId = "listSnapshots")
  @GetMapping("/snapshots")
  public Page<Snapshot> listSnapshotsEndpoint(
      @RequestParam(required = false) String slotId,
      @RequestParam(required = false) String q,
      @RequestParam(defaultValue = "0") int page,
      @RequestParam(defaultValue = "20") int size,
      @RequestParam(defaultValue = DEFAULT_SORT) String sort) {
    ParsedSort parsed = parsedSort(sort, SlotSortWhitelist.SNAPSHOT_SORT_FIELDS);
    return listSnapshots(
        new SnapshotListQuery(
            slotId, q, requirePage(page), requireSize(size), parsed.field(), parsed.asc()));
  }

  @Override
  public Page<SlotView> listSlots(SlotListQuery query) {
    return slotQueryFacade.listSlots(query);
  }

  @Override
  public Page<Snapshot> listSnapshots(SnapshotListQuery query) {
    return slotQueryFacade.listSnapshots(query);
  }

  private static List<String> csvList(String raw) {
    if (raw == null) {
      return List.of();
    }
    return Arrays.stream(raw.split(",")).map(String::trim).filter(s -> !s.isEmpty()).toList();
  }

  private static List<String> parseStatuses(String raw) {
    List<String> statuses = csvList(raw);
    for (String value : statuses) {
      try {
        SlotStatus.valueOf(value);
      } catch (IllegalArgumentException e) {
        throw badArgument(
            "status must be one of " + Arrays.toString(SlotStatus.values()) + ", got: " + value);
      }
    }
    return statuses;
  }

  private static int requirePage(int page) {
    if (page < 0) {
      throw badArgument("page must be >= 0, got: " + page);
    }
    return page;
  }

  private static int requireSize(int size) {
    if (size < 1 || size > MAX_SIZE) {
      throw badArgument("size must be between 1 and " + MAX_SIZE + ", got: " + size);
    }
    return size;
  }

  private static ParsedSort parsedSort(String sort, Set<String> whitelist) {
    String[] parts = sort.split(",");
    if (parts.length > 2 || parts[0].isBlank()) {
      throw badArgument("sort must be 'field' or 'field,asc|desc', got: " + sort);
    }
    boolean asc = true;
    if (parts.length == 2) {
      String direction = parts[1].trim().toLowerCase(Locale.ROOT);
      if ("asc".equals(direction)) {
        asc = true;
      } else if ("desc".equals(direction)) {
        asc = false;
      } else {
        throw badArgument("sort direction must be asc or desc, got: " + parts[1]);
      }
    }
    String field = parts[0].trim();
    SlotSortWhitelist.validateSort(field, whitelist);
    return new ParsedSort(field, asc);
  }

  private record ParsedSort(String field, boolean asc) {}

  private static BadRequestException badArgument(String message) {
    return new BadRequestException(KailashErrorCode.INVALID_ARGUMENT, message);
  }
}
