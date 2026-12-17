/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.cdprelay.remote;

import com.wxcount.common.exception.UnauthorizedException;
import com.wxcount.kailash.sdk.auth.AuthContext;
import com.wxcount.kailash.sdk.auth.UserRole;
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
import org.springframework.http.HttpHeaders;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class RelayCredentialFilterTest {

  private static final String CDP_PATH = "/api/slots/slot-1/cdp";

  private RelayCredentialFilter filter;

  @BeforeEach
  void setUp() {
    RelayCredentials.clear();
    AuthContext.clear();
    filter = new RelayCredentialFilter();
  }

  @AfterEach
  void tearDown() {
    RelayCredentials.clear();
    AuthContext.clear();
  }

  @Test
  @DisplayName("Authorization: Basic abc readable inside chain, cleared after chain ends")
  void basicHeaderIsPreservedAndClearedAfterChain() throws Exception {
    MockHttpServletRequest request = request(CDP_PATH);
    request.addHeader(HttpHeaders.AUTHORIZATION, "Basic abc");

    String duringChain = doFilterAndCapture(request);

    assertThat(duringChain).isEqualTo("Basic abc");
  }

  @Test
  @DisplayName("no Authorization header: ?token=t1 converted to Bearer t1")
  void queryTokenBecomesBearerCredentials() throws Exception {
    MockHttpServletRequest request = request(CDP_PATH);
    request.setQueryString("targetId=T1&token=t1");

    String duringChain = doFilterAndCapture(request);

    assertThat(duringChain).isEqualTo("Bearer t1");
  }

  @Test
  @DisplayName("malformed query token (%zz not decodable): treated as missing, chain still runs")
  void malformedQueryTokenTreatedAsMissing() throws Exception {
    MockHttpServletRequest request = request(CDP_PATH);
    request.setQueryString("token=%zz");

    String duringChain = doFilterAndCapture(request);

    assertThat(duringChain).as("解不了的 token 按缺失处理，凭证不设置").isNull();
  }

  @Test
  @DisplayName("empty Authorization header: falls back to ?token=t1 and converts to Bearer t1")
  void emptyAuthorizationHeaderFallsBackToQueryToken() throws Exception {
    MockHttpServletRequest request = request(CDP_PATH);
    request.addHeader(HttpHeaders.AUTHORIZATION, "");
    request.setQueryString("token=t1");

    String duringChain = doFilterAndCapture(request);

    assertThat(duringChain).isEqualTo("Bearer t1");
  }

  @Test
  @DisplayName("blank Authorization header: falls back to ?token=t1 and converts to Bearer t1")
  void blankAuthorizationHeaderFallsBackToQueryToken() throws Exception {
    MockHttpServletRequest request = request(CDP_PATH);
    request.addHeader(HttpHeaders.AUTHORIZATION, "   ");
    request.setQueryString("token=t1");

    String duringChain = doFilterAndCapture(request);

    assertThat(duringChain).isEqualTo("Bearer t1");
  }

  @Test
  @DisplayName("header and token query param both present: Authorization header wins")
  void authorizationHeaderTakesPrecedenceOverQueryToken() throws Exception {
    MockHttpServletRequest request = request(CDP_PATH);
    request.addHeader(HttpHeaders.AUTHORIZATION, "Basic abc");
    request.setQueryString("token=t1");

    String duringChain = doFilterAndCapture(request);

    assertThat(duringChain).isEqualTo("Basic abc");
  }

  @Test
  @DisplayName("query token is URL-decoded, consistent with the control plane query fallback rule")
  void queryTokenIsUrlDecoded() throws Exception {
    MockHttpServletRequest request = request(CDP_PATH);
    request.setQueryString("token=a%2Bb");

    String duringChain = doFilterAndCapture(request);

    assertThat(duringChain).isEqualTo("Bearer a+b");
  }

  @Test
  @DisplayName("cdp sub-paths are filtered; other paths merely sharing the cdp prefix are not")
  void onlyExactCdpPathAndItsChildrenAreFiltered() throws Exception {
    MockHttpServletRequest child = request(CDP_PATH + "/devtools/browser/1");
    child.addHeader(HttpHeaders.AUTHORIZATION, "Basic child");
    MockHttpServletRequest similar = request(CDP_PATH + "-extra");
    similar.addHeader(HttpHeaders.AUTHORIZATION, "Basic similar");

    assertThat(doFilterAndCapture(child)).isEqualTo("Basic child");
    assertThat(doFilterAndCapture(similar)).isNull();
  }

  @Test
  @DisplayName("chain throws: credentials still cleared in finally")
  void chainFailureStillClearsCredentials() {
    MockHttpServletRequest request = request(CDP_PATH);
    request.addHeader(HttpHeaders.AUTHORIZATION, "Basic abc");
    ServletException failure = new ServletException("chain failed");
    MockFilterChain chain =
        new MockFilterChain() {
          @Override
          public void doFilter(ServletRequest servletRequest, ServletResponse servletResponse)
              throws ServletException {
            assertThat(RelayCredentials.get()).isEqualTo("Basic abc");
            throw failure;
          }
        };

    assertThatThrownBy(() -> filter.doFilter(request, new MockHttpServletResponse(), chain))
        .isSameAs(failure);
    assertThat(RelayCredentials.get()).isNull();
  }

  @Test
  @DisplayName(
      "remote authorization identity written inside chain: AuthContext cleared after the filter returns")
  void remoteAuthorizationIsClearedAfterChain() throws Exception {
    MockHttpServletRequest request = request(CDP_PATH);
    request.addHeader(HttpHeaders.AUTHORIZATION, "Bearer user-token");
    AtomicBoolean chainCalled = new AtomicBoolean();
    MockFilterChain chain =
        new MockFilterChain() {
          @Override
          public void doFilter(ServletRequest servletRequest, ServletResponse servletResponse) {
            chainCalled.set(true);
            AuthContext.set("user-1", "relay-user", UserRole.AGENT);
            assertThat(AuthContext.get().username()).isEqualTo("relay-user");
          }
        };

    filter.doFilter(request, new MockHttpServletResponse(), chain);

    assertThat(chainCalled).isTrue();
    assertThatThrownBy(AuthContext::get).isInstanceOf(UnauthorizedException.class);
  }

  @Test
  @DisplayName(
      "remote authorization identity written then chain throws: filter still clears AuthContext")
  void remoteAuthorizationIsClearedWhenChainFails() {
    MockHttpServletRequest request = request(CDP_PATH);
    request.addHeader(HttpHeaders.AUTHORIZATION, "Bearer user-token");
    ServletException failure = new ServletException("chain failed");
    MockFilterChain chain =
        new MockFilterChain() {
          @Override
          public void doFilter(ServletRequest servletRequest, ServletResponse servletResponse)
              throws ServletException {
            AuthContext.set("user-1", "relay-user", UserRole.AGENT);
            assertThat(AuthContext.get().userId()).isEqualTo("user-1");
            throw failure;
          }
        };

    assertThatThrownBy(() -> filter.doFilter(request, new MockHttpServletResponse(), chain))
        .isSameAs(failure);
    assertThatThrownBy(AuthContext::get).isInstanceOf(UnauthorizedException.class);
  }

  private static MockHttpServletRequest request(String path) {
    return new MockHttpServletRequest("GET", path);
  }

  private String doFilterAndCapture(MockHttpServletRequest request)
      throws ServletException, IOException {
    AtomicBoolean chainCalled = new AtomicBoolean();
    AtomicReference<String> duringChain = new AtomicReference<>();
    MockFilterChain chain =
        new MockFilterChain() {
          @Override
          public void doFilter(ServletRequest servletRequest, ServletResponse servletResponse) {
            chainCalled.set(true);
            duringChain.set(RelayCredentials.get());
          }
        };

    filter.doFilter(request, new MockHttpServletResponse(), chain);

    assertThat(chainCalled).isTrue();
    assertThat(RelayCredentials.get()).isNull();
    return duringChain.get();
  }
}
