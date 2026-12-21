/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: MIT
 */
package com.wxcount.kailash.client.api;

import com.wxcount.common.rest.ApiClient;
import com.wxcount.kailash.client.KailashClient;
import com.wxcount.kailash.sdk.dto.LoginRequest;

@SuppressWarnings("PMD.ExcessiveParameterList")
public class AuthControllerApi {

  private final ApiClient apiClient;

  public AuthControllerApi(KailashClient client) {
    this(client.apiClient());
  }

  public AuthControllerApi(ApiClient apiClient) {
    this.apiClient = apiClient;
  }

  public com.wxcount.kailash.sdk.dto.LoginResult login(LoginRequest loginRequest) {
    String path = "/api/auth/login";

    return apiClient
        .exchange()
        .post(path, loginRequest, com.wxcount.kailash.sdk.dto.LoginResult.class);
  }

  public void logout() {
    String path = "/api/auth/logout";

    apiClient.exchange().post(path, null, Void.class);
  }
}
