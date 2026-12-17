/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: MIT
 */
package com.wxcount.kailash.client.api;

import com.wxcount.common.rest.ApiClient;
import com.wxcount.common.rest.HttpExchange;
import com.wxcount.kailash.sdk.dto.CreateUserRequest;
import com.wxcount.kailash.sdk.dto.UserResponse;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import tools.jackson.core.type.TypeReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@DisplayName("UserControllerApi")
class UserControllerApiTest {

  private static final Instant CREATED_AT = Instant.parse("2026-09-09T08:00:00Z");

  private static UserResponse user(String id, String username) {
    return new UserResponse(id, username, username, "USER", null, null, CREATED_AT);
  }

  @Test
  @DisplayName("createUser: POST /api/users + UserResponse passthrough")
  void createUser_posts_and_returns_user_response() {
    ApiClient apiClient = mock(ApiClient.class);
    HttpExchange exchange = mock(HttpExchange.class);
    when(apiClient.exchange()).thenReturn(exchange);
    CreateUserRequest request =
        new CreateUserRequest("u1", "nick", "password1", "USER", null, null);
    UserResponse stub = user("u7", "u1");
    when(exchange.post(eq("/api/users"), eq(request), eq(UserResponse.class))).thenReturn(stub);

    UserResponse result = new UserControllerApi(apiClient).createUser(request);

    assertThat(result.id()).isEqualTo("u7");
    assertThat(result.username()).isEqualTo("u1");
  }

  @Test
  @DisplayName("getCurrentUser: GET /api/users/me")
  void getCurrentUser_gets_me() {
    ApiClient apiClient = mock(ApiClient.class);
    HttpExchange exchange = mock(HttpExchange.class);
    when(apiClient.exchange()).thenReturn(exchange);
    when(exchange.get("/api/users/me", UserResponse.class)).thenReturn(user("u1", "me"));

    UserResponse result = new UserControllerApi(apiClient).getCurrentUser();

    assertThat(result.username()).isEqualTo("me");
  }

  @Test
  @DisplayName("listUsers: GET /api/users with List TypeReference")
  void listUsers_gets_list() {
    ApiClient apiClient = mock(ApiClient.class);
    HttpExchange exchange = mock(HttpExchange.class);
    when(apiClient.exchange()).thenReturn(exchange);
    List<UserResponse> stub = List.of(user("u1", "u1"), user("u2", "u2"));
    when(exchange.get(
            eq("/api/users"),
            org.mockito.ArgumentMatchers.<TypeReference<List<UserResponse>>>any()))
        .thenReturn(stub);

    List<UserResponse> result = new UserControllerApi(apiClient).listUsers();

    assertThat(result).hasSize(2);
  }

  @Test
  @DisplayName("deleteUser: DELETE /api/users/{id} with path substitution")
  void deleteUser_substitutes_path() {
    ApiClient apiClient = mock(ApiClient.class);
    HttpExchange exchange = mock(HttpExchange.class);
    when(apiClient.exchange()).thenReturn(exchange);

    new UserControllerApi(apiClient).deleteUser("u42");

    verify(exchange).delete(eq("/api/users/u42"), eq(Void.class));
  }
}
