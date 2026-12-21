/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.config;

import com.wxcount.common.exception.ForbiddenException;
import com.wxcount.common.exception.UnauthorizedException;
import com.wxcount.kailash.engine.KailashEngineAutoConfiguration;
import com.wxcount.kailash.engine.audit.service.ClientIpContext;
import com.wxcount.kailash.engine.auth.controller.AuthFilter;
import com.wxcount.kailash.engine.auth.provider.AuthProvider;
import com.wxcount.kailash.sdk.auth.AuthContext;
import com.wxcount.kailash.sdk.auth.UserRole;
import com.wxcount.kailash.sdk.error.AuthErrorCode;
import jakarta.servlet.DispatcherType;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.ServletRequest;
import jakarta.servlet.ServletResponse;
import java.io.IOException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class ObservabilityAuthFilterTest {

  private AuthProvider authProvider;
  private ObjectMapper objectMapper;
  private ObservabilityAuthFilter filter;

  @BeforeEach
  void setUp() {
    authProvider = mock(AuthProvider.class);
    objectMapper = new ObjectMapper();
    filter = new ObservabilityAuthFilter(authProvider, objectMapper);
    when(authProvider.wwwAuthenticateChallenge()).thenReturn("Bearer realm=\"kailash\"");
    when(authProvider.authMode()).thenReturn("external");
  }

  @AfterEach
  void tearDown() {
    AuthContext.clear();
    ClientIpContext.clear();
  }

  @Test
  @DisplayName("无凭证：401 + provider 挑战头 + AuthFilter 同形 JSON，chain 不放行且上下文清空")
  void missingCredentials_returnsUnauthorized() throws Exception {
    MockHttpServletRequest request = request("/actuator/prometheus");
    when(authProvider.authenticate(request))
        .thenThrow(new UnauthorizedException(AuthErrorCode.UNAUTHENTICATED));
    AtomicBoolean proceeded = new AtomicBoolean();

    MockHttpServletResponse response = run(request, proceeded);

    assertThat(response.getStatus()).isEqualTo(401);
    assertThat(response.getHeader("WWW-Authenticate")).isEqualTo("Bearer realm=\"kailash\"");
    assertThat(response.getHeader("X-Kailash-Auth-Mode")).isEqualTo("external");
    assertThat(response.getContentType()).startsWith("application/json");
    JsonNode body = objectMapper.readTree(response.getContentAsString());
    assertThat(body.get("code").asText()).isEqualTo("AUTH-1001");
    assertThat(body.get("message").asText()).isEqualTo("Unauthenticated");
    assertThat(body.get("messageKey").asText()).isEqualTo("kailash.auth.unauthenticated");
    assertThat(body.get("args") == null || body.get("args").isNull()).isTrue();
    assertThat(proceeded).isFalse();
    assertContextsCleared();
    verify(authProvider).authenticate(request);
  }

  @Test
  @DisplayName("USER：认证成功并写入 AuthContext，但非 ROOT 返回 403，chain 不放行")
  void user_returnsForbidden() throws Exception {
    assertNonRootForbidden(UserRole.USER);
  }

  @Test
  @DisplayName("AGENT：认证成功并写入 AuthContext，但非 ROOT 返回 403，chain 不放行")
  void agent_returnsForbidden() throws Exception {
    assertNonRootForbidden(UserRole.AGENT);
  }

  @Test
  @DisplayName("ROOT：放行，下游可读完整 CurrentUser 与来源 IP，返回后两个上下文清空")
  void root_proceedsWithContextAndClearsIt() throws Exception {
    MockHttpServletRequest request = request("/actuator/metrics");
    AuthContext.CurrentUser root = current(UserRole.ROOT);
    when(authProvider.authenticate(request)).thenReturn(root);
    AtomicReference<AuthContext.CurrentUser> downstreamUser = new AtomicReference<>();
    AtomicReference<String> downstreamIp = new AtomicReference<>();
    AtomicBoolean proceeded = new AtomicBoolean();

    MockHttpServletResponse response =
        run(
            request,
            (req, resp) -> {
              proceeded.set(true);
              downstreamUser.set(AuthContext.get());
              downstreamIp.set(ClientIpContext.get());
            });

    assertThat(response.getStatus()).isEqualTo(200);
    assertThat(proceeded).isTrue();
    assertThat(downstreamUser.get()).isEqualTo(root);
    assertThat(downstreamIp.get()).isEqualTo("10.9.9.9");
    assertContextsCleared();
    verify(authProvider).authenticate(request);
  }

  @Test
  @DisplayName("provider 拒绝租户：403 响应与 AuthFilter 同形，不带 WWW-Authenticate")
  void providerForbidden_returnsForbiddenWithoutChallenge() throws Exception {
    MockHttpServletRequest request = request("/actuator/metrics");
    when(authProvider.authenticate(request))
        .thenThrow(
            new ForbiddenException(
                AuthErrorCode.FORBIDDEN, "tenant claim references unregistered tenant"));
    AtomicBoolean proceeded = new AtomicBoolean();

    MockHttpServletResponse response = run(request, proceeded);

    assertThat(response.getStatus()).isEqualTo(403);
    assertThat(response.getHeader("WWW-Authenticate")).isNull();
    assertThat(response.getHeader("X-Kailash-Auth-Mode")).isNull();
    JsonNode body = objectMapper.readTree(response.getContentAsString());
    assertThat(body.get("code").asText()).isEqualTo("AUTH-1004");
    assertThat(body.get("message").asText()).isEqualTo("Forbidden");
    assertThat(body.get("messageKey").asText()).isEqualTo("kailash.auth.forbidden");
    assertThat(body.get("args") == null || body.get("args").isNull()).isTrue();
    assertThat(proceeded).isFalse();
    assertContextsCleared();
  }

  @Test
  @DisplayName("token 过期：401 使用 AuthFilter 同款英文兜底文案")
  void expiredToken_usesAuthFilterFallbackMessage() throws Exception {
    MockHttpServletRequest request = request("/actuator/prometheus");
    when(authProvider.authenticate(request))
        .thenThrow(new UnauthorizedException(AuthErrorCode.TOKEN_EXPIRED));
    AtomicBoolean proceeded = new AtomicBoolean();

    MockHttpServletResponse response = run(request, proceeded);

    assertThat(response.getStatus()).isEqualTo(401);
    JsonNode body = objectMapper.readTree(response.getContentAsString());
    assertThat(body.get("code").asText()).isEqualTo("AUTH-1003");
    assertThat(body.get("message").asText()).isEqualTo("Token expired or revoked");
    assertThat(body.get("messageKey").asText()).isEqualTo("kailash.auth.token_expired");
    assertThat(proceeded).isFalse();
    assertContextsCleared();
  }

  @Test
  @DisplayName("下游抛异常：异常继续上抛，AuthContext 与 ClientIpContext 仍在 finally 清空")
  void downstreamFailure_stillClearsContexts() {
    MockHttpServletRequest request = request("/actuator/prometheus");
    when(authProvider.authenticate(request)).thenReturn(current(UserRole.ROOT));
    ServletException failure = new ServletException("downstream failed");

    assertThatThrownBy(
            () ->
                filter.doFilter(
                    request,
                    new MockHttpServletResponse(),
                    (ServletRequest req, ServletResponse resp) -> {
                      throw failure;
                    }))
        .isSameAs(failure);
    assertContextsCleared();
  }

  @Test
  @DisplayName("注册器只拦 metrics/prometheus，order 紧随 AuthFilter，health/api-docs 不受影响")
  void registration_isNarrowAndImmediatelyAfterAuthFilter() {
    KailashEngineAutoConfiguration configuration = new KailashEngineAutoConfiguration();
    FilterRegistrationBean<AuthFilter> authRegistration =
        configuration.authFilter(authProvider, objectMapper);
    FilterRegistrationBean<ObservabilityAuthFilter> registration =
        configuration.observabilityAuthFilter(authProvider, objectMapper);

    assertThat(registration.getUrlPatterns())
        .containsExactlyInAnyOrder("/actuator/metrics", "/actuator/prometheus")
        .doesNotContain("/actuator/health", "/v3/api-docs", "/actuator/*");
    assertThat(registration.getOrder()).isEqualTo(authRegistration.getOrder() + 1);
    assertThat(registration.determineDispatcherTypes()).containsExactly(DispatcherType.REQUEST);
    assertThat(registration.getFilter()).isInstanceOf(ObservabilityAuthFilter.class);
  }

  private void assertNonRootForbidden(UserRole role) throws Exception {
    MockHttpServletRequest request = request("/actuator/metrics");
    AuthContext.CurrentUser user = current(role);
    when(authProvider.authenticate(request)).thenReturn(user);
    AtomicBoolean proceeded = new AtomicBoolean();

    MockHttpServletResponse response = run(request, proceeded);

    assertThat(response.getStatus()).isEqualTo(403);
    assertThat(response.getHeader("WWW-Authenticate")).isNull();
    assertThat(response.getHeader("X-Kailash-Auth-Mode")).isNull();
    JsonNode body = objectMapper.readTree(response.getContentAsString());
    assertThat(body.get("code").asText()).isEqualTo("AUTH-1004");
    assertThat(body.get("message").asText()).isEqualTo("Forbidden");
    assertThat(body.get("messageKey").asText()).isEqualTo("kailash.auth.forbidden");
    assertThat(body.get("args") == null || body.get("args").isNull()).isTrue();
    assertThat(proceeded).isFalse();
    assertContextsCleared();
  }

  private static AuthContext.CurrentUser current(UserRole role) {
    return new AuthContext.CurrentUser("u1", "observability-user", role, null);
  }

  private static MockHttpServletRequest request(String path) {
    MockHttpServletRequest request = new MockHttpServletRequest("GET", path);
    request.setRemoteAddr("10.9.9.9");
    return request;
  }

  private MockHttpServletResponse run(MockHttpServletRequest request, AtomicBoolean proceeded)
      throws ServletException, IOException {
    return run(
        request,
        (req, resp) -> {
          proceeded.set(true);
        });
  }

  private MockHttpServletResponse run(MockHttpServletRequest request, FilterChain chain)
      throws ServletException, IOException {
    MockHttpServletResponse response = new MockHttpServletResponse();
    filter.doFilter(request, response, chain);
    return response;
  }

  private static void assertContextsCleared() {
    assertThat(ClientIpContext.get()).isNull();
    assertThatThrownBy(AuthContext::get).isInstanceOf(UnauthorizedException.class);
  }
}
