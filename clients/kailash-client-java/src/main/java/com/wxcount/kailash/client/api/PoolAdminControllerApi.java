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
public class PoolAdminControllerApi implements com.wxcount.kailash.sdk.api.PoolAdminApi {

  private final ApiClient apiClient;

  public PoolAdminControllerApi(KailashClient client) {
    this(client.apiClient());
  }

  public PoolAdminControllerApi(ApiClient apiClient) {
    this.apiClient = apiClient;
  }

  @Override
  public void discardPgPoolResource(String id) {
    String path =
        "/api/admin/pg-pool/resources/{id}/discard".replace("{" + "id" + "}", String.valueOf(id));

    apiClient.exchange().post(path, null, Void.class);
  }

  @Override

  @SuppressWarnings("PMD.UseDiamondOperator")
  public List<com.wxcount.kailash.sdk.dto.PgPoolInstanceView> listPgPoolResources() {
    String path = "/api/admin/pg-pool/resources";

    return apiClient
        .exchange()
        .get(path, new TypeReference<List<com.wxcount.kailash.sdk.dto.PgPoolInstanceView>>() {});
  }
}
