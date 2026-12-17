/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.slot.controller;

import com.wxcount.kailash.engine.slot.facade.CategoryFacade;
import com.wxcount.kailash.sdk.api.CategoriesApi;
import com.wxcount.kailash.sdk.dto.CategoryDetail;
import com.wxcount.kailash.sdk.dto.CategoryInfo;
import io.swagger.v3.oas.annotations.Operation;
import java.util.List;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api")
public class CategoryController implements CategoriesApi {

  private final CategoryFacade facade;

  public CategoryController(CategoryFacade facade) {
    this.facade = facade;
  }

  @Operation(operationId = "listCategories")
  @GetMapping("/categories")
  public List<CategoryInfo> listCategoriesEndpoint() {
    return listCategories();
  }

  @Operation(operationId = "getCategoryDetail")
  @GetMapping("/categories/{category}")
  public CategoryDetail getCategoryDetailEndpoint(@PathVariable String category) {
    return getCategoryDetail(category);
  }

  @Operation(operationId = "enable")
  @PostMapping("/categories/{category}/enable")
  public void enableEndpoint(@PathVariable String category) {
    enable(category);
  }

  @Operation(operationId = "disable")
  @PostMapping("/categories/{category}/disable")
  public void disableEndpoint(@PathVariable String category) {
    disable(category);
  }

  @Override
  public List<CategoryInfo> listCategories() {
    return facade.listCategories();
  }

  @Override
  public CategoryDetail getCategoryDetail(String category) {
    return facade.getCategoryDetail(category);
  }

  @Override
  public void enable(String category) {
    facade.enable(category);
  }

  @Override
  public void disable(String category) {
    facade.disable(category);
  }
}
