/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.auth.controller;

import com.wxcount.common.exception.BadRequestException;
import com.wxcount.kailash.engine.auth.facade.AuthFacade;
import com.wxcount.kailash.engine.auth.provider.AuthProvider;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.web.bind.annotation.RequestMethod;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

@DisplayName("AuthController.logout: channel matrix (header/query/Basic)")
class AuthControllerTest {

  private AuthFacade authFacade;
  private AuthController controller;

  @BeforeEach
  void setUp() {
    authFacade = org.mockito.Mockito.mock(AuthFacade.class);
    controller = new AuthController(authFacade);
  }

  @Test
  @DisplayName("Bearer header channel: revokes the token in the Authorization header")
  void logout_bearerHeaderChannel_revokesHeaderToken() {
    MockHttpServletRequest request =
        channelRequest(AuthProvider.CHANNEL_BEARER, RequestMethod.POST.name());
    request.addHeader("Authorization", "Bearer tok-from-header");

    controller.logoutEndpoint(request);

    verify(authFacade).logout("tok-from-header");
  }

  @Test
  @DisplayName(
      "?token= query channel (no Authorization header; defense-retained branch after m4):"
          + " revokes the query token -- no more NPE 500 (ledger fix 3)")
  void logout_queryTokenChannel_revokesQueryToken() {
    MockHttpServletRequest request =
        channelRequest(AuthProvider.CHANNEL_BEARER, RequestMethod.POST.name());
    request.setQueryString("token=tok-from-query");

    controller.logoutEndpoint(request);

    verify(authFacade).logout("tok-from-query");
  }

  @Test
  @DisplayName(
      "URL-encoded token in the query channel (defense-retained branch after m4) still parses"
          + " (same parsing as LocalAuthProvider)")
  void logout_queryTokenChannel_decodesEncodedToken() {
    MockHttpServletRequest request =
        channelRequest(AuthProvider.CHANNEL_BEARER, RequestMethod.POST.name());
    request.setQueryString("flatten=true&token=tok%20query%2B1");

    controller.logoutEndpoint(request);

    verify(authFacade).logout("tok query+1");
  }

  @Test
  @DisplayName("Basic channel: 400 INVALID_ARGUMENT (no token to revoke), facade not reached")
  void logout_basicChannel_gets400() {
    MockHttpServletRequest request =
        channelRequest(AuthProvider.CHANNEL_BASIC, RequestMethod.POST.name());
    request.addHeader(
        "Authorization", "Basic " + java.util.Base64.getEncoder().encodeToString("u:p".getBytes()));

    assertThatThrownBy(() -> controller.logoutEndpoint(request))
        .isInstanceOf(BadRequestException.class)
        .hasMessageContaining("bearer token");
    verifyNoInteractions(authFacade);
  }

  @Test
  @DisplayName(
      "defense branch: BEARER channel but both header and query token missing (unreachable in"
          + " theory) -> 400, not NPE 500")
  void logout_bearerChannelNoTokenAnywhere_gets400() {
    MockHttpServletRequest request =
        channelRequest(AuthProvider.CHANNEL_BEARER, RequestMethod.POST.name());

    assertThatThrownBy(() -> controller.logoutEndpoint(request))
        .isInstanceOf(BadRequestException.class);
    verifyNoInteractions(authFacade);
  }

  private static MockHttpServletRequest channelRequest(String channel, String method) {
    MockHttpServletRequest request = new MockHttpServletRequest(method, "/api/auth/logout");
    request.setAttribute(AuthProvider.CHANNEL_ATTRIBUTE, channel);
    return request;
  }
}
