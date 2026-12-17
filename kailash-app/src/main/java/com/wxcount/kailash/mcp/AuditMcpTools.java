/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.mcp;

import com.wxcount.common.exception.BadRequestException;
import com.wxcount.kailash.sdk.api.AuditApi;
import com.wxcount.kailash.sdk.error.KailashErrorCode;
import io.modelcontextprotocol.server.McpStatelessServerFeatures.SyncToolSpecification;
import io.modelcontextprotocol.spec.McpSchema;
import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Component;
import tools.jackson.databind.ObjectMapper;

@Component
public class AuditMcpTools implements McpToolProvider {

  private static final int MAX_SIZE = 200;

  private final AuditApi auditApi;
  private final ObjectMapper mapper;

  public AuditMcpTools(@Qualifier("auditFacade") AuditApi auditApi, ObjectMapper mapper) {
    this.auditApi = auditApi;
    this.mapper = mapper;
  }

  @Override
  public List<SyncToolSpecification> tools() {
    return List.of(slotHistory(), searchAuditEvents());
  }

  private SyncToolSpecification slotHistory() {
    McpSchema.Tool tool =
        McpSchema.Tool.builder(
                "get_slot_history",
                McpToolSupport.schema(
                    Map.of("slotId", McpToolSupport.str("Slot ID")), List.of("slotId")))
            .description(
                "Full event history of one slot (ascending, unpaged): the complete "
                    + "acquire/provision/release/snapshot trail. Only ROOT or the slot owner may call it "
                    + "(other USERs get AUTH-1004). Queryable even after the slot row is physically deleted "
                    + "(the audit table lives independently).")
            .build();
    return SyncToolSpecification.builder()
        .tool(tool)
        .callHandler(
            (context, request) ->
                McpToolSupport.invoke(
                    context,
                    () ->
                        McpToolSupport.ok(
                            mapper,
                            auditApi.auditSlotHistory((String) request.arguments().get("slotId")))))
        .build();
  }

  @SuppressWarnings("PMD.UseConcurrentHashMap")
  private SyncToolSpecification searchAuditEvents() {
    Map<String, Object> props = new HashMap<>();
    props.put("slotId", McpToolSupport.str("Filter by slotId"));
    props.put("callerApp", McpToolSupport.str("Filter by caller app, e.g. kailash-mcp"));
    props.put("callerRun", McpToolSupport.str("Filter by run identifier"));
    props.put("category", McpToolSupport.str("Filter by category (comma-separated for OR)"));
    props.put("operator", McpToolSupport.str("Filter by operator username"));
    props.put(
        "eventType",
        McpToolSupport.str("Event type (comma-separated for OR, e.g. ACQUIRE,RELEASE)"));
    props.put(
        "outcome", McpToolSupport.str("Outcome (comma-separated for OR, e.g. SUCCESS,FAILURE)"));
    props.put(
        "triggerSource",
        McpToolSupport.str("Trigger source (comma-separated for OR, e.g. API,SWEEPER)"));
    props.put("from", McpToolSupport.str("Start time (ISO-8601, e.g. 2026-09-23T00:00:00Z)"));
    props.put("to", McpToolSupport.str("End time (ISO-8601)"));
    props.put("page", McpToolSupport.integer("Page number (0-based, default 0)"));
    props.put("size", McpToolSupport.integer("Page size (default 50, max 200)"));
    props.put("sort", McpToolSupport.str("Sort, default occurredAt,desc"));
    McpSchema.Tool tool =
        McpSchema.Tool.builder("search_audit_events", McpToolSupport.schema(props, List.of()))
            .description(
                "Search audit events (all filters optional + pagination, ROOT only). For answering who "
                    + "acquired/released what and when.")
            .build();
    return SyncToolSpecification.builder()
        .tool(tool)
        .callHandler(
            (context, request) ->
                McpToolSupport.invoke(
                    context,
                    () -> {
                      Map<String, Object> args = request.arguments();
                      int page = SlotReadMcpTools.intArg(args, "page", 0);
                      int size = SlotReadMcpTools.intArg(args, "size", 50);
                      requirePage(page);
                      requireSize(size);
                      return McpToolSupport.ok(
                          mapper,
                          auditApi.auditEvents(
                              (String) args.get("slotId"),
                              (String) args.get("callerApp"),
                              (String) args.get("callerRun"),
                              (String) args.get("category"),
                              (String) args.get("operator"),
                              (String) args.get("eventType"),
                              (String) args.get("outcome"),
                              (String) args.get("triggerSource"),
                              instant("from", args.get("from")),
                              instant("to", args.get("to")),
                              page,
                              size,
                              (String) args.get("sort")));
                    }))
        .build();
  }

  private static Instant instant(String name, Object value) {
    if (value == null) {
      return null;
    }
    try {
      return Instant.parse(value.toString());
    } catch (DateTimeParseException e) {
      throw new BadRequestException(
          KailashErrorCode.INVALID_ARGUMENT, name + " must be ISO-8601 instant, got: " + value);
    }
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
}
