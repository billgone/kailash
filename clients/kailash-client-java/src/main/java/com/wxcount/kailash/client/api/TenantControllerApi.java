/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: MIT
 */
package com.wxcount.kailash.client.api;

import com.wxcount.common.rest.ApiClient;
import com.wxcount.kailash.client.KailashClient;
import com.wxcount.kailash.sdk.dto.CreateTenantRequest;
import com.wxcount.kailash.sdk.dto.UpdateTenantRequest;
import java.util.List;
import tools.jackson.core.type.TypeReference;

@SuppressWarnings("PMD.ExcessiveParameterList")
public class TenantControllerApi {

  private final ApiClient apiClient;

  public TenantControllerApi(KailashClient client) {
    this(client.apiClient());
  }

  public TenantControllerApi(ApiClient apiClient) {
    this.apiClient = apiClient;
  }

  public com.wxcount.kailash.sdk.dto.TenantResponse createTenant(
      CreateTenantRequest createTenantRequest) {
    String path = "/api/tenants";

    return apiClient
        .exchange()
        .post(path, createTenantRequest, com.wxcount.kailash.sdk.dto.TenantResponse.class);
  }

  @SuppressWarnings("PMD.UseDiamondOperator")
  public List<com.wxcount.kailash.sdk.dto.TenantResponse> listTenants() {
    String path = "/api/tenants";

    return apiClient
        .exchange()
        .get(path, new TypeReference<List<com.wxcount.kailash.sdk.dto.TenantResponse>>() {});
  }

  public com.wxcount.kailash.sdk.dto.TenantResponse updateTenant(
      String tenantId, UpdateTenantRequest updateTenantRequest) {
    String path =
        "/api/tenants/{tenantId}".replace("{" + "tenantId" + "}", String.valueOf(tenantId));

    return apiClient
        .exchange()
        .put(path, updateTenantRequest, com.wxcount.kailash.sdk.dto.TenantResponse.class);
  }
}
