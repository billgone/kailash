/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.test;

import com.wxcount.common.exception.InternalErrorException;
import com.wxcount.kailash.sdk.dto.LoginRequest;
import com.wxcount.kailash.sdk.dto.LoginResult;
import java.time.Instant;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.boot.resttestclient.TestRestTemplate;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class AbstractKailashRestITTest {

  private static final String USERNAME = "login-user";
  private static final String PASSWORD = "login-secret";

  private final TestRestTemplate anonRest = mock(TestRestTemplate.class);
  private final LoginFixture fixture = new LoginFixture();

  @BeforeEach
  void injectAnonymousClient() {
    fixture.configureAuth(anonRest, null);
  }

  @Test
  void loginToken_non200_throwsInternalErrorWithoutCredentials() {
    stubLogin(ResponseEntity.status(HttpStatus.UNAUTHORIZED).body(null));

    assertThatThrownBy(() -> fixture.login(USERNAME, PASSWORD))
        .isInstanceOf(InternalErrorException.class)
        .hasMessageContaining(USERNAME)
        .hasMessageContaining("401")
        .hasMessageNotContaining(PASSWORD);
  }

  @Test
  void loginToken_emptyBody_throwsInternalErrorWithoutCredentials() {
    stubLogin(ResponseEntity.ok(null));

    assertThatThrownBy(() -> fixture.login(USERNAME, PASSWORD))
        .isInstanceOf(InternalErrorException.class)
        .hasMessageContaining(USERNAME)
        .hasMessageContaining("200")
        .hasMessageNotContaining(PASSWORD);
  }

  @Test
  void loginToken_missingToken_throwsInternalErrorWithoutTokenEcho() {
    stubLogin(ResponseEntity.ok(new LoginResult(null, Instant.now())));

    assertThatThrownBy(() -> fixture.login(USERNAME, PASSWORD))
        .isInstanceOf(InternalErrorException.class)
        .hasMessageContaining(USERNAME)
        .hasMessageContaining("token")
        .hasMessageNotContaining(PASSWORD);
  }

  @Test
  void loginToken_success_returnsToken() {
    stubLogin(ResponseEntity.ok(new LoginResult("token-value", Instant.now())));

    assertThat(fixture.login(USERNAME, PASSWORD)).isEqualTo("token-value");
  }

  private void stubLogin(ResponseEntity<LoginResult> response) {
    when(anonRest.postForEntity(
            eq("/api/auth/login"), any(LoginRequest.class), eq(LoginResult.class)))
        .thenReturn(response);
  }

  private static final class LoginFixture extends AbstractKailashRestIT {
    String login(String username, String password) {
      return loginToken(username, password);
    }
  }
}
