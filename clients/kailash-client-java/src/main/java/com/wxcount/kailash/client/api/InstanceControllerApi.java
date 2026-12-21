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
public class InstanceControllerApi implements com.wxcount.kailash.sdk.api.InstancesApi {

  private final ApiClient apiClient;

  public InstanceControllerApi(KailashClient client) {
    this(client.apiClient());
  }

  public InstanceControllerApi(ApiClient apiClient) {
    this.apiClient = apiClient;
  }

  @Override

  @SuppressWarnings("PMD.UseDiamondOperator")
  public List<com.wxcount.kailash.sdk.dto.InstanceDescriptor> listInstances(String category) {
    String path =
        "/api/categories/{category}/instances"
            .replace("{" + "category" + "}", String.valueOf(category));

    return apiClient
        .exchange()
        .get(path, new TypeReference<List<com.wxcount.kailash.sdk.dto.InstanceDescriptor>>() {});
  }
}
