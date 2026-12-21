/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: MIT
 */
package com.wxcount.kailash.client.api;

import com.wxcount.common.rest.ApiClient;
import com.wxcount.kailash.client.KailashClient;
import com.wxcount.kailash.sdk.dto.ChangeOwnPasswordRequest;
import com.wxcount.kailash.sdk.dto.ChangePasswordRequest;
import com.wxcount.kailash.sdk.dto.CreateUserRequest;
import com.wxcount.kailash.sdk.dto.UpdateOwnProfileRequest;
import java.util.List;
import tools.jackson.core.type.TypeReference;

@SuppressWarnings("PMD.ExcessiveParameterList")
public class UserControllerApi {

  private final ApiClient apiClient;

  public UserControllerApi(KailashClient client) {
    this(client.apiClient());
  }

  public UserControllerApi(ApiClient apiClient) {
    this.apiClient = apiClient;
  }

  public void changeOwnPassword(ChangeOwnPasswordRequest changeOwnPasswordRequest) {
    String path = "/api/users/me/password";

    apiClient.exchange().patch(path, changeOwnPasswordRequest, Void.class);
  }

  public void changePassword(String id, ChangePasswordRequest changePasswordRequest) {
    String path = "/api/users/{id}/password".replace("{" + "id" + "}", String.valueOf(id));

    apiClient.exchange().patch(path, changePasswordRequest, Void.class);
  }

  public com.wxcount.kailash.sdk.dto.UserResponse createUser(CreateUserRequest createUserRequest) {
    String path = "/api/users";

    return apiClient
        .exchange()
        .post(path, createUserRequest, com.wxcount.kailash.sdk.dto.UserResponse.class);
  }

  public void deleteUser(String id) {
    String path = "/api/users/{id}".replace("{" + "id" + "}", String.valueOf(id));

    apiClient.exchange().delete(path, Void.class);
  }

  public com.wxcount.kailash.sdk.dto.UserResponse getCurrentUser() {
    String path = "/api/users/me";

    return apiClient.exchange().get(path, com.wxcount.kailash.sdk.dto.UserResponse.class);
  }

  @SuppressWarnings("PMD.UseDiamondOperator")
  public List<com.wxcount.kailash.sdk.dto.UserResponse> listUsers() {
    String path = "/api/users";

    return apiClient
        .exchange()
        .get(path, new TypeReference<List<com.wxcount.kailash.sdk.dto.UserResponse>>() {});
  }

  public com.wxcount.kailash.sdk.dto.UserResponse updateOwnProfile(
      UpdateOwnProfileRequest updateOwnProfileRequest) {
    String path = "/api/users/me";

    return apiClient
        .exchange()
        .patch(path, updateOwnProfileRequest, com.wxcount.kailash.sdk.dto.UserResponse.class);
  }
}
