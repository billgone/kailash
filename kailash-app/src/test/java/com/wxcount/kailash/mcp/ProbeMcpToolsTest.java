/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.mcp;

import com.wxcount.kailash.sdk.api.ProbeApi;
import com.wxcount.kailash.sdk.auth.AuthContext;
import com.wxcount.kailash.sdk.auth.UserRole;
import com.wxcount.kailash.sdk.dto.ProbeResult.LogsProbe;
import io.modelcontextprotocol.common.McpTransportContext;
import io.modelcontextprotocol.server.McpStatelessServerFeatures.SyncToolSpecification;
import io.modelcontextprotocol.spec.McpSchema.CallToolRequest;
import io.modelcontextprotocol.spec.McpSchema.CallToolResult;
import io.modelcontextprotocol.spec.McpSchema.TextContent;
import java.util.List;
import java.util.Map;
import java.util.function.BiFunction;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class ProbeMcpToolsTest {

  private ProbeApi probeApi;
  private McpTransportContext context;

  private final ObjectMapper mapper = JsonMapper.builder().build();

  @BeforeEach
  void setUp() {
    probeApi = mock(ProbeApi.class);
    context = mock(McpTransportContext.class);

    AuthContext.set("user-1", "tester", UserRole.USER);
  }

  @AfterEach
  void tearDown() {
    AuthContext.clear();
  }

  @Test
  void getSlotLogs_sizeOverCap_rejectedBeforeFacade() {
    ProbeMcpTools tools = new ProbeMcpTools(probeApi, mapper);
    SyncToolSpecification logs =
        tools.tools().stream()
            .filter(spec -> "get_slot_logs".equals(spec.tool().name()))
            .findFirst()
            .orElseThrow();

    CallToolResult result =
        logs.callHandler()
            .apply(
                context, new CallToolRequest("get_slot_logs", Map.of("slotId", "s1", "size", 201)));

    assertThat(result.isError()).isTrue();
    String text = ((TextContent) result.content().get(0)).text();
    assertThat(text)
        .isEqualTo(
            "ERROR KAILASH-4001 (kailash.invalid_argument): size must be between 1 and 200, got: 201");

    verifyNoInteractions(probeApi);
  }

  @Test
  void getSlotLogs_sizeZero_rejectedBeforeFacade() {
    ProbeMcpTools tools = new ProbeMcpTools(probeApi, mapper);

    CallToolResult result =
        logsHandler(tools)
            .apply(
                context, new CallToolRequest("get_slot_logs", Map.of("slotId", "s1", "size", 0)));

    assertThat(result.isError()).isTrue();
    assertThat(((TextContent) result.content().get(0)).text())
        .isEqualTo(
            "ERROR KAILASH-4001 (kailash.invalid_argument): size must be between 1 and 200, got: 0");
    verifyNoInteractions(probeApi);
  }

  @Test
  void getSlotLogs_negativePage_rejectedBeforeFacade() {
    ProbeMcpTools tools = new ProbeMcpTools(probeApi, mapper);

    CallToolResult result =
        logsHandler(tools)
            .apply(
                context,
                new CallToolRequest(
                    "get_slot_logs", Map.of("slotId", "s1", "page", -1, "size", 20)));

    assertThat(result.isError()).isTrue();
    assertThat(((TextContent) result.content().get(0)).text())
        .isEqualTo("ERROR KAILASH-4001 (kailash.invalid_argument): page must be >= 0, got: -1");
    verifyNoInteractions(probeApi);
  }

  @Test
  void getSlotLogs_boundaryPageAndSize_passThroughToFacade() {
    ProbeMcpTools tools = new ProbeMcpTools(probeApi, mapper);
    when(probeApi.logs("s1", 0, 200, "err")).thenReturn(new LogsProbe("s1", 0, 200, 0, List.of()));

    CallToolResult result =
        logsHandler(tools)
            .apply(
                context,
                new CallToolRequest(
                    "get_slot_logs",
                    Map.of("slotId", "s1", "page", 0, "size", 200, "query", "err")));

    assertThat(result.isError()).isFalse();
    verify(probeApi).logs("s1", 0, 200, "err");
  }

  @Test
  void getSlotLogs_defaultsApplied_whenPageAndSizeAbsent() {
    ProbeMcpTools tools = new ProbeMcpTools(probeApi, mapper);
    when(probeApi.logs("s1", 0, 20, null)).thenReturn(new LogsProbe("s1", 0, 20, 0, List.of()));

    CallToolResult result =
        logsHandler(tools)
            .apply(context, new CallToolRequest("get_slot_logs", Map.of("slotId", "s1")));

    assertThat(result.isError()).isFalse();
    verify(probeApi).logs("s1", 0, 20, null);
  }

  private static BiFunction<McpTransportContext, CallToolRequest, CallToolResult> logsHandler(
      ProbeMcpTools tools) {
    SyncToolSpecification logs =
        tools.tools().stream()
            .filter(spec -> "get_slot_logs".equals(spec.tool().name()))
            .findFirst()
            .orElseThrow();
    return logs.callHandler();
  }
}
