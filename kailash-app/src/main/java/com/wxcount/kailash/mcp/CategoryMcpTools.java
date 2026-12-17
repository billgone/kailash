/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.mcp;

import com.wxcount.kailash.sdk.api.CategoriesApi;
import io.modelcontextprotocol.server.McpStatelessServerFeatures.SyncToolSpecification;
import io.modelcontextprotocol.spec.McpSchema;
import java.util.List;
import java.util.Map;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Component;
import tools.jackson.databind.ObjectMapper;

@Component
public class CategoryMcpTools implements McpToolProvider {

  private final CategoriesApi categoriesApi;
  private final ObjectMapper mapper;

  public CategoryMcpTools(
      @Qualifier("categoryFacade") CategoriesApi categoriesApi, ObjectMapper mapper) {
    this.categoriesApi = categoriesApi;
    this.mapper = mapper;
  }

  @Override
  public List<SyncToolSpecification> tools() {
    return List.of(listCategories(), describeCategory());
  }

  private SyncToolSpecification listCategories() {
    McpSchema.Tool tool =
        McpSchema.Tool.builder("list_categories", McpToolSupport.schema(Map.of(), List.of()))
            .description(
                "List all resources (categories) kailash supports with their runtime state: enabled, "
                    + "supported versions, instance/healthy counts, and capacity usage.")
            .build();
    return SyncToolSpecification.builder()
        .tool(tool)
        .callHandler(
            (context, request) ->
                McpToolSupport.invoke(
                    context, () -> McpToolSupport.ok(mapper, categoriesApi.listCategories())))
        .build();
  }

  private SyncToolSpecification describeCategory() {
    McpSchema.Tool tool =
        McpSchema.Tool.builder(
                "describe_category",
                McpToolSupport.schema(
                    Map.of(
                        "category",
                        McpToolSupport.str(
                            "Category discriminator name, e.g. postgresql / elasticsearch / redis / "
                                + "hatchet / minio / mysql / chrome / demo")),
                    List.of("category")))
            .description(
                "Full documentation for one resource: spec field list (name/type/required/description), "
                    + "seed fields, supported versions, plus the plugin self-description "
                    + "(what it is + how to call it, with a copy-paste acquire JSON example and credential usage).")
            .build();
    return SyncToolSpecification.builder()
        .tool(tool)
        .callHandler(
            (context, request) ->
                McpToolSupport.invoke(
                    context,
                    () -> {
                      String category = (String) request.arguments().get("category");
                      return McpToolSupport.ok(mapper, categoriesApi.getCategoryDetail(category));
                    }))
        .build();
  }
}
