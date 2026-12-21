/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.auth.controller;

import com.wxcount.common.exception.ForbiddenException;
import com.wxcount.common.exception.UnauthorizedException;
import com.wxcount.kailash.engine.audit.service.ClientIpContext;
import com.wxcount.kailash.engine.auth.AuthProperties;
import com.wxcount.kailash.engine.auth.provider.AuthProvider;
import com.wxcount.kailash.engine.auth.provider.LocalAuthProvider;
import com.wxcount.kailash.engine.auth.repository.UserEntity;
import com.wxcount.kailash.engine.auth.service.AuthTokenService;
import com.wxcount.kailash.sdk.auth.AuthContext;
import com.wxcount.kailash.sdk.auth.UserRole;
import com.wxcount.kailash.sdk.error.AuthErrorCode;
import jakarta.servlet.ServletException;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import tools.jackson.databind.ObjectMapper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class AuthFilterTest {

  private AuthTokenService authTokenService;
  private AuthFilter filter;

  private final AtomicReference<String> downstreamUser = new AtomicReference<>();

  private final AtomicReference<String> downstreamIp = new AtomicReference<>();

  private final RecordingServlet servlet = new RecordingServlet();

  private final class RecordingServlet extends jakarta.servlet.http.HttpServlet {
    @Override
    protected void service(
        jakarta.servlet.http.HttpServletRequest req,
        jakarta.servlet.http.HttpServletResponse resp) {
      downstreamUser.set(AuthContext.get().username());
    }
  }

  private final class IpRecordingServlet extends jakarta.servlet.http.HttpServlet {
    @Override
    protected void service(
        jakarta.servlet.http.HttpServletRequest req,
        jakarta.servlet.http.HttpServletResponse resp) {
      downstreamIp.set(ClientIpContext.get());
    }
  }

  private static AuthFilter seamFilter(AuthTokenService service, AuthProperties properties) {
    return new AuthFilter(new LocalAuthProvider(service, properties), new ObjectMapper());
  }

  @BeforeEach
  void setUp() {
    authTokenService = mock(AuthTokenService.class);

    filter = seamFilter(authTokenService, new AuthProperties());
    downstreamUser.set(null);
    downstreamIp.set(null);
  }

  @AfterEach
  void tearDown() {
    AuthContext.clear();
    ClientIpContext.clear();
  }

  private static UserEntity user() {
    UserEntity entity = new UserEntity();
    entity.setId("u1");
    entity.setUsername("e2e-runner");
    entity.setRole(UserRole.USER);
    return entity;
  }

  private static AuthContext.CurrentUser principal() {
    return new AuthContext.CurrentUser("1", "e2e-runner", UserRole.USER, null);
  }

  private MockHttpServletResponse run(MockHttpServletRequest request)
      throws ServletException, IOException {
    MockHttpServletResponse response = new MockHttpServletResponse();
    filter.doFilter(request, response, new MockFilterChain(servlet));
    return response;
  }

  @Test
  @DisplayName(
      "Basic header: password check passes -> downstream sees identity + BASIC channel attribute"
          + " + ThreadLocal cleared after return")
  void basicHeader_authenticates() throws Exception {
    AuthProperties basicEnabled = new AuthProperties();
    basicEnabled.setBasicEnabled(true);
    filter = seamFilter(authTokenService, basicEnabled);
    when(authTokenService.authenticateBasic("e2e-runner", "secret")).thenReturn(user());

    MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/slots");
    request.addHeader(
        "Authorization",
        "Basic "
            + Base64.getEncoder()
                .encodeToString("e2e-runner:secret".getBytes(StandardCharsets.UTF_8)));

    MockHttpServletResponse response = run(request);

    assertThat(response.getStatus()).isEqualTo(200);
    assertThat(downstreamUser.get()).isEqualTo("e2e-runner");
    assertThat(request.getAttribute(AuthProvider.CHANNEL_ATTRIBUTE))
        .isEqualTo(AuthProvider.CHANNEL_BASIC);
    assertThatThrownBy(AuthContext::get).isInstanceOf(UnauthorizedException.class);
  }

  @Test
  @DisplayName("Bearer header: token validation passes -> BEARER channel")
  void bearerHeader_authenticates() throws Exception {
    when(authTokenService.authenticateBearer("tok-header")).thenReturn(principal());

    MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/categories");
    request.addHeader("Authorization", "Bearer tok-header");

    MockHttpServletResponse response = run(request);

    assertThat(response.getStatus()).isEqualTo(200);
    assertThat(downstreamUser.get()).isEqualTo("e2e-runner");
    assertThat(request.getAttribute(AuthProvider.CHANNEL_ATTRIBUTE))
        .isEqualTo(AuthProvider.CHANNEL_BEARER);
  }

  @Test
  @DisplayName(
      "query fallback: header missing + ?token= -> authenticates as Bearer (entry point for stock"
          + " CDP clients like agent-browser)")
  void queryToken_fallsBackToBearer() throws Exception {
    when(authTokenService.authenticateBearer("tok-query")).thenReturn(principal());

    MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/slots/s1/cdp");
    request.setQueryString("token=tok-query");

    MockHttpServletResponse response = run(request);

    assertThat(response.getStatus()).isEqualTo(200);
    assertThat(downstreamUser.get()).isEqualTo("e2e-runner");
    assertThat(request.getAttribute(AuthProvider.CHANNEL_ATTRIBUTE))
        .isEqualTo(AuthProvider.CHANNEL_BEARER);
  }

  @Test
  @DisplayName("query fallback: URL-encoded token value still parses among multiple params")
  void queryToken_parsesAmongOtherParams() throws Exception {
    when(authTokenService.authenticateBearer("tok query+1")).thenReturn(principal());

    MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/slots/s1/cdp");
    request.setQueryString("flatten=true&token=tok%20query%2B1");

    MockHttpServletResponse response = run(request);

    assertThat(response.getStatus()).isEqualTo(200);
    assertThat(downstreamUser.get()).isEqualTo("e2e-runner");
  }

  @Test
  @DisplayName(
      "header precedence: when a Basic header is present, ?token= is not consumed (pure fallback channel)")
  void headerPresent_queryIgnored() throws Exception {
    AuthProperties basicEnabled = new AuthProperties();
    basicEnabled.setBasicEnabled(true);
    filter = seamFilter(authTokenService, basicEnabled);
    when(authTokenService.authenticateBasic("e2e-runner", "secret")).thenReturn(user());

    MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/slots");
    request.addHeader(
        "Authorization",
        "Basic "
            + Base64.getEncoder()
                .encodeToString("e2e-runner:secret".getBytes(StandardCharsets.UTF_8)));
    request.setQueryString("token=should-not-be-used");

    MockHttpServletResponse response = run(request);

    assertThat(response.getStatus()).isEqualTo(200);

    verify(authTokenService, never()).authenticateBearer( anyString());

    assertThat(request.getAttribute(AuthProvider.CHANNEL_ATTRIBUTE))
        .isEqualTo(AuthProvider.CHANNEL_BASIC);
  }

  @Test
  @DisplayName(
      "401: both header and query token missing -> in-place 401 + Bearer challenge + local auth mode"
          + " + chain not proceeding")
  void nothingPresent_unauthorized() throws Exception {
    MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/slots");

    MockHttpServletResponse response = run(request);

    assertThat(response.getStatus()).isEqualTo(401);
    assertThat(response.getHeader("WWW-Authenticate")).isEqualTo("Bearer realm=\"kailash\"");
    assertThat(response.getHeader("X-Kailash-Auth-Mode")).isEqualTo("local");
    assertThat(downstreamUser.get()).isNull();
  }

  @Test
  @DisplayName(
      "401: bad token (Bearer validation rejects) -> 401 + chain not proceeding + ThreadLocal cleared")
  void badToken_unauthorized() throws Exception {
    when(authTokenService.authenticateBearer("bad"))
        .thenThrow(new UnauthorizedException(AuthErrorCode.BAD_CREDENTIALS));

    MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/slots/s1/cdp");
    request.setQueryString("token=bad");

    MockHttpServletResponse response = run(request);

    assertThat(response.getStatus()).isEqualTo(401);
    assertThat(downstreamUser.get()).isNull();
    assertThatThrownBy(AuthContext::get).isInstanceOf(UnauthorizedException.class);
  }

  @Test
  @DisplayName("401: malformed percent-escaped token (% / %zz) -> 401 as invalid token, not 500")
  void malformedEncodedToken_unauthorized() throws Exception {

    for (String query : new String[] {"token=%", "token=%zz"}) {
      downstreamUser.set(null);
      MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/slots/s1/cdp");
      request.setQueryString(query);

      MockHttpServletResponse response = run(request);

      assertThat(response.getStatus())
          .as("malformed percent-escape (%s) must be rejected as 401, not 500", query)
          .isEqualTo(401);
      assertThat(downstreamUser.get()).as("chain must not proceed for %s", query).isNull();
      assertThat(response.getHeader("WWW-Authenticate"))
          .as("401 shape for %s", query)
          .isEqualTo("Bearer realm=\"kailash\"");
      assertThat(response.getHeader("X-Kailash-Auth-Mode"))
          .as("401 auth mode for %s", query)
          .isEqualTo("local");
    }
  }

  @Test
  @DisplayName(
      "401: unsupported auth scheme (not Basic/Bearer, e.g. Digest) -> 401 UNAUTHENTICATED")
  void unsupportedScheme_unauthorized() throws Exception {
    MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/slots");
    request.addHeader("Authorization", "Digest username=\"x\", realm=\"y\"");

    MockHttpServletResponse response = run(request);

    assertThat(response.getStatus()).isEqualTo(401);
    assertThat(downstreamUser.get()).isNull();
  }

  @Test
  @DisplayName(
      "401: with Basic disabled by default the Basic header is rejected as an unrecognized scheme"
          + " (does not reveal the toggle, does not verify the password)")
  void basicDisabled_rejectsBasic() throws Exception {
    AuthProperties disabled = new AuthProperties();
    disabled.setBasicEnabled(false);
    filter = seamFilter(authTokenService, disabled);

    MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/slots");
    request.addHeader(
        "Authorization",
        "Basic "
            + Base64.getEncoder()
                .encodeToString("e2e-runner:secret".getBytes(StandardCharsets.UTF_8)));

    MockHttpServletResponse response = run(request);

    assertThat(response.getStatus()).isEqualTo(401);
    assertThat(downstreamUser.get()).isNull();

    verify(authTokenService, never()).authenticateBasic( anyString(), anyString());

  }

  @Test
  @DisplayName(
      "with Basic disabled by default the Bearer channel is unaffected (login token exchange stays open)")
  void basicDisabled_bearerStillWorks() throws Exception {
    AuthProperties disabled = new AuthProperties();
    disabled.setBasicEnabled(false);
    filter = seamFilter(authTokenService, disabled);
    when(authTokenService.authenticateBearer("tok-header")).thenReturn(principal());

    MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/categories");
    request.addHeader("Authorization", "Bearer tok-header");

    MockHttpServletResponse response = run(request);

    assertThat(response.getStatus()).isEqualTo(200);
    assertThat(downstreamUser.get()).isEqualTo("e2e-runner");
    assertThat(request.getAttribute(AuthProvider.CHANNEL_ATTRIBUTE))
        .isEqualTo(AuthProvider.CHANNEL_BEARER);
  }

  @Test
  @DisplayName("401: query string has no token param (other params present, token absent) -> 401")
  void noTokenQueryParam_unauthorized() throws Exception {
    MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/slots/s1/cdp");
    request.setQueryString("flatten=true&foo=bar");

    MockHttpServletResponse response = run(request);

    assertThat(response.getStatus()).isEqualTo(401);
    assertThat(downstreamUser.get()).isNull();
  }

  @Test
  @DisplayName("401: Basic channel Base64 decode failure (invalid Base64) -> 401 UNAUTHENTICATED")
  void basicBadBase64_unauthorized() throws Exception {
    AuthProperties basicEnabled = new AuthProperties();
    basicEnabled.setBasicEnabled(true);
    filter = seamFilter(authTokenService, basicEnabled);
    MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/slots");
    request.addHeader("Authorization", "Basic !!!not-valid-base64!!!");

    MockHttpServletResponse response = run(request);

    assertThat(response.getStatus()).isEqualTo(401);
    assertThat(response.getHeader("WWW-Authenticate"))
        .isEqualTo("Basic realm=\"kailash\", Bearer realm=\"kailash\"");
    assertThat(response.getHeader("X-Kailash-Auth-Mode")).isEqualTo("local");
    assertThat(downstreamUser.get()).isNull();
  }

  @Test
  @DisplayName(
      "401: Basic channel decodes without a colon separator (not user:pass shape) -> 401 UNAUTHENTICATED")
  void basicNoColon_unauthorized() throws Exception {
    AuthProperties basicEnabled = new AuthProperties();
    basicEnabled.setBasicEnabled(true);
    filter = seamFilter(authTokenService, basicEnabled);
    MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/slots");
    request.addHeader(
        "Authorization",
        "Basic "
            + Base64.getEncoder().encodeToString("nocolonhere".getBytes(StandardCharsets.UTF_8)));

    MockHttpServletResponse response = run(request);

    assertThat(response.getStatus()).isEqualTo(401);
    assertThat(downstreamUser.get()).isNull();
  }

  @Test
  @DisplayName(
      "401: token expired (TOKEN_EXPIRED) -> 401 + fallback English Token expired or revoked")
  void tokenExpired_fallbackMessage() throws Exception {
    when(authTokenService.authenticateBearer("expired-tok"))
        .thenThrow(new UnauthorizedException(AuthErrorCode.TOKEN_EXPIRED));

    MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/slots");
    request.addHeader("Authorization", "Bearer expired-tok");

    MockHttpServletResponse response = run(request);

    assertThat(response.getStatus()).isEqualTo(401);
    assertThat(response.getContentAsString()).contains("Token expired or revoked");
    assertThat(downstreamUser.get()).isNull();
  }

  @Test
  @DisplayName(
      "query fallback: bare param (no = value) does not disturb token parsing (eq<0 branch)")
  void queryToken_bareParam_noEquals() throws Exception {
    when(authTokenService.authenticateBearer("tok-b")).thenReturn(principal());

    MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/slots/s1/cdp");
    request.setQueryString("flag&token=tok-b");

    MockHttpServletResponse response = run(request);

    assertThat(response.getStatus()).isEqualTo(200);
    assertThat(downstreamUser.get()).isEqualTo("e2e-runner");
  }

  @Test
  @DisplayName(
      "m4: non-CDP path (/api/categories) with a valid ?token= and no header -> 401"
          + " UNAUTHENTICATED + the token in the URL is not consumed")
  void m4_queryToken_nonCdpPath_rejected() throws Exception {

    when(authTokenService.authenticateBearer("tok-query")).thenReturn(principal());

    MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/categories");
    request.setQueryString("token=tok-query");

    MockHttpServletResponse response = run(request);

    assertThat(response.getStatus()).isEqualTo(401);
    assertThat(downstreamUser.get()).isNull();

    verify(authTokenService, never()).authenticateBearer( anyString());

    assertThat(response.getHeader("WWW-Authenticate")).isEqualTo("Bearer realm=\"kailash\"");
    assertThat(response.getHeader("X-Kailash-Auth-Mode")).isEqualTo("local");
  }

  @Test
  @DisplayName(
      "m4: /api/slots/{id} (prefix matches but no /cdp segment) with ?token= -> 401 (slot REST"
          + " surface does not use the query channel)")
  void m4_queryToken_slotRestPath_rejected() throws Exception {
    when(authTokenService.authenticateBearer("tok-query")).thenReturn(principal());

    MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/slots/s1");
    request.setQueryString("token=tok-query");

    MockHttpServletResponse response = run(request);

    assertThat(response.getStatus()).isEqualTo(401);
    assertThat(downstreamUser.get()).isNull();

    verify(authTokenService, never()).authenticateBearer( anyString());

  }

  @Test
  @DisplayName(
      "m4: /api/auth/logout with ?token= -> 401 (after the query channel was narrowed, logout"
          + " only works via the Bearer header)")
  void m4_queryToken_logoutPath_rejected() throws Exception {
    when(authTokenService.authenticateBearer("tok-query")).thenReturn(principal());

    MockHttpServletRequest request = new MockHttpServletRequest("POST", "/api/auth/logout");
    request.setQueryString("token=tok-query");

    MockHttpServletResponse response = run(request);

    assertThat(response.getStatus()).isEqualTo(401);
    assertThat(downstreamUser.get()).isNull();

    verify(authTokenService, never()).authenticateBearer( anyString());

  }

  @Test
  @DisplayName(
      "m4: CDP discovery paths /cdp/json/version|list with ?token= -> authenticates (stock"
          + " clients' discovery entry stays on the CDP surface)")
  void m4_queryToken_cdpDiscoveryPaths_accepted() throws Exception {
    when(authTokenService.authenticateBearer("tok-query")).thenReturn(principal());

    for (String path :
        new String[] {"/api/slots/s1/cdp/json/version", "/api/slots/s1/cdp/json/list"}) {
      downstreamUser.set(null);
      MockHttpServletRequest request = new MockHttpServletRequest("GET", path);
      request.setQueryString("token=tok-query");

      MockHttpServletResponse response = run(request);

      assertThat(response.getStatus())
          .as("CDP discovery path %s must still authenticate via ?token=", path)
          .isEqualTo(200);
      assertThat(downstreamUser.get())
          .as("chain must proceed for %s", path)
          .isEqualTo("e2e-runner");
      assertThat(request.getAttribute(AuthProvider.CHANNEL_ATTRIBUTE))
          .as("%s authenticates as BEARER channel", path)
          .isEqualTo(AuthProvider.CHANNEL_BEARER);
    }
  }

  @Test
  @DisplayName(
      "m4: CDP ws path /api/slots/{id}/cdp with ?token= -> authenticates (ws upgrade surface --"
          + " the only surface retained after narrowing)")
  void m4_queryToken_cdpWsPath_accepted() throws Exception {
    when(authTokenService.authenticateBearer("tok-query")).thenReturn(principal());

    MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/slots/s1/cdp");
    request.setQueryString("token=tok-query");

    MockHttpServletResponse response = run(request);

    assertThat(response.getStatus()).isEqualTo(200);
    assertThat(downstreamUser.get()).isEqualTo("e2e-runner");
  }

  @Test
  @DisplayName(
      "login path: passes through without authentication, but ClientIpContext has collected the"
          + " IP and clears at request end (rate-limit IP source keeps flowing)")
  void loginPath_skipsAuthenticationButCollectsClientIp() throws Exception {
    MockHttpServletRequest request = new MockHttpServletRequest("POST", "/api/auth/login");
    request.setRemoteAddr("10.9.9.9");
    MockHttpServletResponse response = new MockHttpServletResponse();
    filter.doFilter(request, response, new MockFilterChain(new IpRecordingServlet()));

    assertThat(response.getStatus()).isEqualTo(200);
    assertThat(downstreamIp.get()).isEqualTo("10.9.9.9");
    assertThat(ClientIpContext.get()).isNull();
    assertThatThrownBy(AuthContext::get).isInstanceOf(UnauthorizedException.class);

    verify(authTokenService, never()).authenticateBasic( anyString(), anyString());

    verify(authTokenService, never()).authenticateBearer( anyString());

  }

  @Test
  @DisplayName(
      "seam contract: stub provider returns identity -> Filter writes AuthContext and proceeds"
          + " + finally clear (delegates rather than deciding itself)")
  void stubProvider_returnsIdentity_filterDelegates() throws Exception {
    AuthFilter stubFilter =
        new AuthFilter(
            request -> {

              request.setAttribute(AuthProvider.CHANNEL_ATTRIBUTE, AuthProvider.CHANNEL_BASIC);
              return principal();
            },
            new ObjectMapper());

    MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/slots");
    MockHttpServletResponse response = new MockHttpServletResponse();
    stubFilter.doFilter(request, response, new MockFilterChain(servlet));

    assertThat(response.getStatus()).isEqualTo(200);
    assertThat(downstreamUser.get()).isEqualTo("e2e-runner");
    assertThat(request.getAttribute(AuthProvider.CHANNEL_ATTRIBUTE))
        .isEqualTo(AuthProvider.CHANNEL_BASIC);
    assertThatThrownBy(AuthContext::get).isInstanceOf(UnauthorizedException.class);
  }

  @Test
  @DisplayName(
      "seam contract: stub provider throws UnauthorizedException -> Filter writes a uniform 401"
          + " (writes the response in place, no local logic involved)")
  void stubProvider_throws_filterWrites401() throws Exception {
    AuthFilter stubFilter =
        new AuthFilter(
            request -> {
              throw new UnauthorizedException(AuthErrorCode.UNAUTHENTICATED);
            },
            new ObjectMapper());

    MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/slots");
    MockHttpServletResponse response = new MockHttpServletResponse();
    stubFilter.doFilter(request, response, new MockFilterChain(servlet));

    assertThat(response.getStatus()).isEqualTo(401);
    assertThat(response.getHeader("WWW-Authenticate")).isEqualTo("Bearer realm=\"kailash\"");
    assertThat(response.getHeader("X-Kailash-Auth-Mode")).isEqualTo("local");
    assertThat(downstreamUser.get()).isNull();
  }

  @Test
  @DisplayName(
      "seam contract: stub provider throws ForbiddenException (external tenant claim"
          + " fail-closed) -> Filter in-place 403 + messageKey + no WWW-Authenticate (403 is a"
          + " rejection with known identity; the challenge header belongs to 401 only) + chain not"
          + " proceeding")
  void stubProvider_throwsForbidden_filterWrites403() throws Exception {
    AuthFilter stubFilter =
        new AuthFilter(
            request -> {
              throw new ForbiddenException(
                  AuthErrorCode.FORBIDDEN,
                  "tenant claim references unregistered tenant (fail-closed)");
            },
            new ObjectMapper());

    MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/slots");
    MockHttpServletResponse response = new MockHttpServletResponse();
    stubFilter.doFilter(request, response, new MockFilterChain(servlet));

    assertThat(response.getStatus()).isEqualTo(403);
    assertThat(response.getContentAsString()).contains("kailash.auth.forbidden");
    assertThat(response.getContentAsString()).contains("AUTH-1004");
    assertThat(response.getHeader("WWW-Authenticate")).isNull();
    assertThat(response.getHeader("X-Kailash-Auth-Mode")).isNull();
    assertThat(downstreamUser.get()).isNull();
    assertThatThrownBy(AuthContext::get).isInstanceOf(UnauthorizedException.class);
  }

  @Test
  @DisplayName(
      "401 challenge header: provider overrides the challenge value and reports external mode -> the"
          + " Filter's 401 response uses the provider's Bearer challenge and external auth mode")
  void stubProvider_customChallenge_filterUsesIt() throws Exception {

    AuthProvider bearerChallengeProvider =
        new AuthProvider() {
          @Override
          public AuthContext.CurrentUser authenticate(
              jakarta.servlet.http.HttpServletRequest request) {
            throw new UnauthorizedException(AuthErrorCode.UNAUTHENTICATED);
          }

          @Override
          public String wwwAuthenticateChallenge() {
            return "Bearer realm=\"kailash\"";
          }

          @Override
          public String authMode() {
            return "external";
          }
        };
    AuthFilter filter = new AuthFilter(bearerChallengeProvider, new ObjectMapper());

    MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/slots");
    MockHttpServletResponse response = new MockHttpServletResponse();
    filter.doFilter(request, response, new MockFilterChain(servlet));

    assertThat(response.getStatus()).isEqualTo(401);
    assertThat(response.getHeader("WWW-Authenticate"))
        .as("external-mode 401 should advertise the provider's Bearer challenge")
        .isEqualTo("Bearer realm=\"kailash\"");
    assertThat(response.getHeader("X-Kailash-Auth-Mode")).isEqualTo("external");
  }
}
