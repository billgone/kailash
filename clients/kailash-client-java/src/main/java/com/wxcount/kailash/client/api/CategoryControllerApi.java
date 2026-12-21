/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: MIT
 */
package com.wxcount.kailash.client.api;

import com.wxcount.common.rest.ApiClient;
import com.wxcount.kailash.client.KailashClient;
import java.util.List;
import tools.jackson.core.type.TypeReference;

@SuppressWarnings("PMD.ExcessiveParameterList")
public class CategoryControllerApi implements com.wxcount.kailash.sdk.api.CategoriesApi {

  private final ApiClient apiClient;

  public CategoryControllerApi(KailashClient client) {
    this(client.apiClient());
  }

  public CategoryControllerApi(ApiClient apiClient) {
    this.apiClient = apiClient;
  }

  @Override
  public void disable(String category) {
    String path =
        "/api/categories/{category}/disable"
            .replace("{" + "category" + "}", String.valueOf(category));

    apiClient.exchange().post(path, null, Void.class);
  }

  @Override
  public void enable(String category) {
    String path =
        "/api/categories/{category}/enable"
            .replace("{" + "category" + "}", String.valueOf(category));

    apiClient.exchange().post(path, null, Void.class);
  }

  @Override
  public com.wxcount.kailash.sdk.dto.CategoryDetail getCategoryDetail(String category) {
    String path =
        "/api/categories/{category}".replace("{" + "category" + "}", String.valueOf(category));

    return apiClient.exchange().get(path, com.wxcount.kailash.sdk.dto.CategoryDetail.class);
  }

  @Override

  @SuppressWarnings("PMD.UseDiamondOperator")
  public List<com.wxcount.kailash.sdk.dto.CategoryInfo> listCategories() {
    String path = "/api/categories";

    return apiClient
        .exchange()
        .get(path, new TypeReference<List<com.wxcount.kailash.sdk.dto.CategoryInfo>>() {});
  }
}
