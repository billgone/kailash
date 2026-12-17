/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.mcp;

import com.wxcount.kailash.sdk.api.InstancesApi;
import io.modelcontextprotocol.server.McpStatelessServerFeatures.SyncToolSpecification;
import io.modelcontextprotocol.spec.McpSchema;
import java.util.List;
import java.util.Map;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Component;
import tools.jackson.databind.ObjectMapper;

@Component
public class InstanceMcpTools implements McpToolProvider {

  private final InstancesApi instancesApi;
  private final ObjectMapper mapper;

  public InstanceMcpTools(
      @Qualifier("instanceFacade") InstancesApi instancesApi, ObjectMapper mapper) {
    this.instancesApi = instancesApi;
    this.mapper = mapper;
  }

  @Override
  public List<SyncToolSpecification> tools() {
    return List.of(listInstances());
  }

  private SyncToolSpecification listInstances() {
    McpSchema.Tool tool =
        McpSchema.Tool.builder(
                "list_instances",
                McpToolSupport.schema(
                    Map.of("category", McpToolSupport.str("Category discriminator name")),
                    List.of("category")))
            .description(
                "List all registered instances of one category (endpoint/version/health/capacity usage, "
                    + "lastProbedAt/lastProbeDetail for DOWN triage, and resource-watermark gauges "
                    + "such as PG connections/connections_limit; credentials redacted). Entry point "
                    + "for troubleshooting DOWN instances and connection-pool saturation.")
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
                            instancesApi.listInstances(
                                (String) request.arguments().get("category")))))
        .build();
  }
}
