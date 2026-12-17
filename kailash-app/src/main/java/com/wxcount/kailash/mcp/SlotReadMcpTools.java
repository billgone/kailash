/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.mcp;

import com.wxcount.common.exception.BadRequestException;
import com.wxcount.kailash.engine.config.SlotSortWhitelist;
import com.wxcount.kailash.engine.slot.facade.SlotQueryApi;
import com.wxcount.kailash.engine.slot.service.SlotListQuery;
import com.wxcount.kailash.engine.slot.service.SnapshotListQuery;
import com.wxcount.kailash.sdk.dto.PageMetadata;
import com.wxcount.kailash.sdk.dto.PagedModelSlotView;
import com.wxcount.kailash.sdk.dto.PagedModelSnapshot;
import com.wxcount.kailash.sdk.dto.SlotStatus;
import com.wxcount.kailash.sdk.dto.SlotView;
import com.wxcount.kailash.sdk.dto.Snapshot;
import com.wxcount.kailash.sdk.error.KailashErrorCode;
import io.modelcontextprotocol.server.McpStatelessServerFeatures.SyncToolSpecification;
import io.modelcontextprotocol.spec.McpSchema;
import jakarta.validation.Validator;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.data.domain.Page;
import org.springframework.stereotype.Component;
import tools.jackson.databind.ObjectMapper;

@Component
public class SlotReadMcpTools implements McpToolProvider {

  static final String DEFAULT_SORT = "createdAt,desc";

  private final SlotQueryApi slotQueryApi;
  private final ObjectMapper mapper;
  private final Validator validator;

  public SlotReadMcpTools(
      @Qualifier("slotQueryFacade") SlotQueryApi slotQueryApi,
      ObjectMapper mapper,
      Validator validator) {
    this.slotQueryApi = slotQueryApi;
    this.mapper = mapper;
    this.validator = validator;
  }

  @Override
  public List<SyncToolSpecification> tools() {
    return List.of(listSlots(), listSnapshots());
  }

  private SyncToolSpecification listSlots() {
    McpSchema.Tool tool =
        McpSchema.Tool.builder(
                "list_slots", McpToolSupport.schema(slotFilterProperties(), List.of()))
            .description(
                "List slots with pagination (USER sees only slots they acquired; ROOT sees all). Each row "
                    + "carries connection (structured fields) + urls (ready-made connection strings; "
                    + "Auth-suffixed keys carry credentials) + credentials for connecting directly. First "
                    + "step for troubleshooting and cleaning up leftover slots: filter by "
                    + "callerApp/callerRun/status, then use the slotIds for follow-up operations.")
            .build();
    return SyncToolSpecification.builder()
        .tool(tool)
        .callHandler(
            (context, request) ->
                McpToolSupport.invoke(
                    context,
                    () -> {
                      Map<String, Object> args = request.arguments();
                      ParsedSort sort =
                          parseSort(args.get("sort"), SlotSortWhitelist.SLOT_SORT_FIELDS);
                      SlotListQuery query =
                          new SlotListQuery(
                              csv(args.get("category")),
                              parseStatuses(args.get("status")),
                              csv(args.get("ownerUsername")),
                              csv(args.get("callerApp")),
                              csv(args.get("callerRun")),
                              (String) args.get("q"),
                              intArg(args, "page", 0),
                              intArg(args, "size", 20),
                              sort.field(),
                              sort.asc());
                      McpToolSupport.validate(validator, query);
                      Page<SlotView> page = slotQueryApi.listSlots(query);
                      return McpToolSupport.ok(
                          mapper,
                          new PagedModelSlotView(
                              page.getContent(),
                              new PageMetadata(
                                  page.getSize(),
                                  page.getNumber(),
                                  page.getTotalElements(),
                                  page.getTotalPages())));
                    }))
        .build();
  }

  @SuppressWarnings("PMD.UseConcurrentHashMap")
  private static Map<String, Object> slotFilterProperties() {
    Map<String, Object> props = new HashMap<>();
    props.put(
        "category",
        McpToolSupport.str(
            "Filter by category (comma-separated multi-value, OR), e.g. postgresql,demo"));
    props.put(
        "status",
        McpToolSupport.str(
            "Filter by status (comma-separated): ALLOCATING,ALLOCATED,PROVISIONING,PROVISIONED,FAILED,"
                + "RELEASING,SNAPSHOTTING,RESTORING"));
    props.put(
        "ownerUsername",
        McpToolSupport.str("Filter by owner username (comma-separated, ROOT view only)"));
    props.put(
        "callerApp",
        McpToolSupport.str(
            "Filter by caller app (comma-separated), e.g. kailash-mcp (slots acquired via AI sessions)"));
    props.put(
        "callerRun",
        McpToolSupport.str(
            "Filter by run identifier (comma-separated); date prefixes like 2026-09-23 work"));
    props.put("q", McpToolSupport.str("Fuzzy search (slotId/resourceName/callerApp/callerRun)"));
    props.put("page", McpToolSupport.integer("Page number (0-based, default 0)"));
    props.put("size", McpToolSupport.integer("Page size (default 20, max 100)"));
    props.put("sort", McpToolSupport.str("Sort, like createdAt,desc (default) / expiresAt,asc"));
    return props;
  }

  @SuppressWarnings("PMD.UseConcurrentHashMap")
  private SyncToolSpecification listSnapshots() {
    Map<String, Object> props = new HashMap<>();
    props.put("slotId", McpToolSupport.str("Filter by slotId"));
    props.put("q", McpToolSupport.str("Fuzzy search (snapshotId/slotId)"));
    props.put("page", McpToolSupport.integer("Page number (0-based, default 0)"));
    props.put("size", McpToolSupport.integer("Page size (default 20, max 100)"));
    props.put(
        "sort",
        McpToolSupport.str(
            "Sort, like createdAt,desc (default); whitelist: snapshotId/slotId/createdAt"));
    McpSchema.Tool tool =
        McpSchema.Tool.builder("list_snapshots", McpToolSupport.schema(props, List.of()))
            .description(
                "List snapshots with pagination (same ownership isolation as list_slots: USER sees only "
                    + "snapshots of their own slots).")
            .build();
    return SyncToolSpecification.builder()
        .tool(tool)
        .callHandler(
            (context, request) ->
                McpToolSupport.invoke(
                    context,
                    () -> {
                      Map<String, Object> args = request.arguments();
                      ParsedSort sort =
                          parseSort(args.get("sort"), SlotSortWhitelist.SNAPSHOT_SORT_FIELDS);
                      SnapshotListQuery query =
                          new SnapshotListQuery(
                              (String) args.get("slotId"),
                              (String) args.get("q"),
                              intArg(args, "page", 0),
                              intArg(args, "size", 20),
                              sort.field(),
                              sort.asc());
                      McpToolSupport.validate(validator, query);
                      Page<Snapshot> page = slotQueryApi.listSnapshots(query);
                      return McpToolSupport.ok(
                          mapper,
                          new PagedModelSnapshot(
                              page.getContent(),
                              new PageMetadata(
                                  page.getSize(),
                                  page.getNumber(),
                                  page.getTotalElements(),
                                  page.getTotalPages())));
                    }))
        .build();
  }

  static List<String> csv(Object value) {
    if (value == null || value.toString().isBlank()) {
      return List.of();
    }
    return Arrays.stream(value.toString().split(","))
        .map(String::trim)
        .filter(s -> !s.isEmpty())
        .toList();
  }

  static int intArg(Map<String, Object> args, String key, int defaultValue) {
    Object value = args.get(key);
    return value instanceof Number number ? number.intValue() : defaultValue;
  }

  static List<String> parseStatuses(Object value) {
    List<String> statuses = csv(value);
    for (String status : statuses) {
      try {
        SlotStatus.valueOf(status);
      } catch (IllegalArgumentException e) {
        throw badArgument(
            "status must be one of " + Arrays.toString(SlotStatus.values()) + ", got: " + status);
      }
    }
    return statuses;
  }

  static ParsedSort parseSort(Object value, Set<String> whitelist) {
    String sort = value == null ? DEFAULT_SORT : value.toString();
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
    String field = SlotSortWhitelist.validateSort(parts[0].trim(), whitelist);
    return new ParsedSort(field, asc);
  }

  record ParsedSort(String field, boolean asc) {}

  private static BadRequestException badArgument(String message) {
    return new BadRequestException(KailashErrorCode.INVALID_ARGUMENT, message);
  }
}
