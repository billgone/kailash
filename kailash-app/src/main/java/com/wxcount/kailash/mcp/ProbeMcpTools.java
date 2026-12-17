/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.mcp;

import com.wxcount.common.exception.BadRequestException;
import com.wxcount.kailash.sdk.api.ProbeApi;
import com.wxcount.kailash.sdk.error.KailashErrorCode;
import io.modelcontextprotocol.server.McpStatelessServerFeatures.SyncToolSpecification;
import io.modelcontextprotocol.spec.McpSchema;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Component;
import tools.jackson.databind.ObjectMapper;

@Component
public class ProbeMcpTools implements McpToolProvider {

  private static final int MAX_PAGE_SIZE = 200;

  private final ProbeApi probeApi;
  private final ObjectMapper mapper;

  public ProbeMcpTools(@Qualifier("probeFacade") ProbeApi probeApi, ObjectMapper mapper) {
    this.probeApi = probeApi;
    this.mapper = mapper;
  }

  @Override
  public List<SyncToolSpecification> tools() {
    return List.of(health(), logs(), stats());
  }

  private static Map<String, Object> slotIdProperty() {
    return Map.of("slotId", McpToolSupport.str("Slot ID (the slotId returned by list_slots)"));
  }

  private SyncToolSpecification health() {
    McpSchema.Tool tool =
        McpSchema.Tool.builder(
                "get_slot_health", McpToolSupport.schema(slotIdProperty(), List.of("slotId")))
            .description("View a slot's health (status + healthDetail).")
            .build();
    return SyncToolSpecification.builder()
        .tool(tool)
        .callHandler(
            (context, request) ->
                McpToolSupport.invoke(
                    context,
                    () ->
                        McpToolSupport.ok(
                            mapper, probeApi.health((String) request.arguments().get("slotId")))))
        .build();
  }

  @SuppressWarnings("PMD.UseConcurrentHashMap")
  private SyncToolSpecification logs() {
    Map<String, Object> props = new HashMap<>(slotIdProperty());
    props.put("page", McpToolSupport.integer("Page number (0-based, default 0)"));
    props.put("size", McpToolSupport.integer("Page size (default 20, max 200)"));
    props.put("query", McpToolSupport.str("Log content filter string (optional)"));
    McpSchema.Tool tool =
        McpSchema.Tool.builder("get_slot_logs", McpToolSupport.schema(props, List.of("slotId")))
            .description("View a slot's logs (paged + filterable).")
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
                      int size = SlotReadMcpTools.intArg(args, "size", 20);
                      requirePage(page);
                      requireSize(size);
                      return McpToolSupport.ok(
                          mapper,
                          probeApi.logs(
                              (String) args.get("slotId"), page, size, (String) args.get("query")));
                    }))
        .build();
  }

  private SyncToolSpecification stats() {
    McpSchema.Tool tool =
        McpSchema.Tool.builder(
                "get_slot_stats", McpToolSupport.schema(slotIdProperty(), List.of("slotId")))
            .description("View a slot's stats (docCount/sizeBytes etc., category-specific).")
            .build();
    return SyncToolSpecification.builder()
        .tool(tool)
        .callHandler(
            (context, request) ->
                McpToolSupport.invoke(
                    context,
                    () ->
                        McpToolSupport.ok(
                            mapper, probeApi.stats((String) request.arguments().get("slotId")))))
        .build();
  }

  private static void requirePage(int page) {
    if (page < 0) {
      throw new BadRequestException(
          KailashErrorCode.INVALID_ARGUMENT, "page must be >= 0, got: " + page);
    }
  }

  private static void requireSize(int size) {
    if (size < 1 || size > MAX_PAGE_SIZE) {
      throw new BadRequestException(
          KailashErrorCode.INVALID_ARGUMENT,
          "size must be between 1 and " + MAX_PAGE_SIZE + ", got: " + size);
    }
  }
}
