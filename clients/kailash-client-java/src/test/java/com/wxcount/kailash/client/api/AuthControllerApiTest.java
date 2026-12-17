/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: MIT
 */
package com.wxcount.kailash.client.api;

import com.wxcount.common.rest.ApiClient;
import com.wxcount.common.rest.HttpExchange;
import com.wxcount.kailash.sdk.dto.LoginRequest;
import com.wxcount.kailash.sdk.dto.LoginResult;
import java.time.Instant;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@DisplayName("AuthControllerApi")
class AuthControllerApiTest {

  private static final Instant EXPIRES_AT = Instant.parse("2026-09-09T12:00:00Z");

  @Test
  @DisplayName("login: POST /api/auth/login + LoginResult passthrough")
  void login_posts_and_returns_login_result() {
    ApiClient apiClient = mock(ApiClient.class);
    HttpExchange exchange = mock(HttpExchange.class);
    when(apiClient.exchange()).thenReturn(exchange);
    LoginResult stub = new LoginResult("tok-1", EXPIRES_AT);
    LoginRequest request = new LoginRequest("e2e-runner", "pw");
    when(exchange.post(eq("/api/auth/login"), eq(request), eq(LoginResult.class))).thenReturn(stub);

    LoginResult result = new AuthControllerApi(apiClient).login(request);

    assertThat(result.token()).isEqualTo("tok-1");
    assertThat(result.expiresAt()).isEqualTo(EXPIRES_AT);
  }

  @Test
  @DisplayName("logout: POST /api/auth/logout with Void response")
  void logout_posts_void() {
    ApiClient apiClient = mock(ApiClient.class);
    HttpExchange exchange = mock(HttpExchange.class);
    when(apiClient.exchange()).thenReturn(exchange);

    new AuthControllerApi(apiClient).logout();

    verify(exchange).post(eq("/api/auth/logout"), isNull(), eq(Void.class));
  }
}
