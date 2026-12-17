/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.config;

import com.wxcount.common.exception.InternalErrorException;
import com.wxcount.kailash.engine.auth.AuthProperties;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@DisplayName(
    "SecurityHeadersFilter: hardened headers and mode-aware CSP (external adds the iam connect-src)")
class SecurityHeadersFilterTest {

  private static String contentSecurityPolicyOf(AuthProperties props) throws Exception {
    MockHttpServletResponse response = responseFor(props, "/assets/app.js");
    assertThat(response.getHeader("X-Content-Type-Options")).isEqualTo("nosniff");
    assertThat(response.getHeader("X-Frame-Options")).isEqualTo("DENY");
    assertThat(response.getHeader("Referrer-Policy")).isEqualTo("no-referrer");
    assertThat(response.getHeader("Permissions-Policy"))
        .isEqualTo("camera=(), microphone=(), geolocation=()");
    assertThat(response.getHeader("Strict-Transport-Security")).isEqualTo("max-age=31536000");
    assertThat(response.getHeader("Cache-Control")).isNull();
    String csp = response.getHeader("Content-Security-Policy");
    assertThat(csp)
        .contains("object-src 'none'")
        .contains("base-uri 'self'")
        .contains("frame-ancestors 'none'");
    return csp;
  }

  private static MockHttpServletResponse responseFor(AuthProperties props, String uri)
      throws Exception {
    SecurityHeadersFilter filter = new SecurityHeadersFilter(props);
    MockHttpServletRequest request = new MockHttpServletRequest("GET", uri);
    MockHttpServletResponse response = new MockHttpServletResponse();
    filter.doFilter(request, response, new MockFilterChain());
    return response;
  }

  @Test
  @DisplayName("API and actuator responses disable caching")
  void apiAndActuator_disableCaching() throws Exception {
    assertThat(responseFor(props("local", null), "/api/slots").getHeader("Cache-Control"))
        .isEqualTo("no-store");
    assertThat(responseFor(props("local", null), "/actuator/health").getHeader("Cache-Control"))
        .isEqualTo("no-store");
  }

  @Test
  @DisplayName("static resources and paths only sharing a prefix keep their normal cache policy")
  void nonApiPaths_doNotDisableCaching() throws Exception {
    for (String uri : new String[] {"/assets/app.js", "/apiary", "/actuatorish"}) {
      assertThat(responseFor(props("local", null), uri).getHeader("Cache-Control"))
          .as("Cache-Control for %s", uri)
          .isNull();
    }
  }

  private static AuthProperties props(String mode, String webAuthority) {
    AuthProperties props = new AuthProperties();
    props.setMode(mode);
    if (webAuthority != null) {
      props.getExternal().setWebAuthority(webAuthority);
    }
    return props;
  }

  @Test
  @DisplayName("local mode -> CSP uses the hardened base directives")
  void localMode_usesHardenedBaseCsp() throws Exception {
    assertThat(contentSecurityPolicyOf(props("local", null))).isEqualTo(SecurityHeadersFilter.CSP);
  }

  @Test
  @DisplayName("default mode (unset) -> CSP uses the hardened base directives")
  void defaultMode_usesHardenedBaseCsp() throws Exception {
    assertThat(contentSecurityPolicyOf(props(null, null))).isEqualTo(SecurityHeadersFilter.CSP);
  }

  @Test
  @DisplayName(
      "external + web-authority (explicit port) -> appends connect-src 'self' + origin (the main"
          + " assertion of the M3-P3 fix)")
  void externalWithWebAuthority_appendsConnectSrc() throws Exception {
    assertThat(contentSecurityPolicyOf(props("external", "http://127.0.0.1:28170")))
        .isEqualTo(SecurityHeadersFilter.CSP + "; connect-src 'self' http://127.0.0.1:28170");
  }

  @Test
  @DisplayName(
      "external + web-authority (no port) -> origin = scheme://host (an omitted port is not written as :-1)")
  void externalWithWebAuthorityNoPort_originOmitsPort() throws Exception {
    assertThat(contentSecurityPolicyOf(props("external", "https://iam.example.com")))
        .isEqualTo(SecurityHeadersFilter.CSP + "; connect-src 'self' https://iam.example.com");
  }

  @Test
  @DisplayName(
      "external + web-authority (with a path) -> origin drops the path (a CSP source takes scheme+host+port only)")
  void externalWithWebAuthorityPath_originDropsPath() throws Exception {
    assertThat(contentSecurityPolicyOf(props("external", "http://iam.example.com:28080/base/path")))
        .isEqualTo(SecurityHeadersFilter.CSP + "; connect-src 'self' http://iam.example.com:28080");
  }

  @Test
  @DisplayName(
      "external + web-authority unset -> CSP uses the hardened base (a legitimate state for pure-API"
          + " deployments)")
  void externalWithoutWebAuthority_usesHardenedBaseCsp() throws Exception {
    assertThat(contentSecurityPolicyOf(props("external", null)))
        .isEqualTo(SecurityHeadersFilter.CSP);
  }

  @Test
  @DisplayName(
      "local + web-authority configured -> CSP uses the hardened base without connect-src (the"
          + " key is consumed only under external)")
  void localModeWithWebAuthority_ignoresWebAuthority() throws Exception {
    assertThat(contentSecurityPolicyOf(props("local", "http://127.0.0.1:28170")))
        .isEqualTo(SecurityHeadersFilter.CSP);
  }

  @Test
  @DisplayName(
      "external + web-authority invalid URL -> filter-construction InternalErrorException"
          + " (defensive fail-fast -- the bind phase already intercepts)")
  void externalWithInvalidWebAuthority_failsFastAtConstruction() {

    assertThatThrownBy(() -> new SecurityHeadersFilter(props("external", "localhost:28080")))
        .isInstanceOf(InternalErrorException.class)
        .hasMessageContaining("kailash.auth.external.web-authority");
  }

  @Test
  @DisplayName(
      "external + web-authority valid URL but no host (http:///path) -> construction-time"
          + " fail-fast (missing-host branch)")
  void externalWithWebAuthorityMissingHost_failsFast() {

    assertThatThrownBy(() -> new SecurityHeadersFilter(props("external", "http:///base/path")))
        .isInstanceOf(InternalErrorException.class)
        .hasMessageContaining("missing host")
        .hasMessageContaining("kailash.auth.external.web-authority");
  }

  @Test
  @DisplayName(
      "external + web-authority relative path (no scheme) -> construction-time fail-fast (the"
          + " toURL IllegalArgumentException leg)")
  void externalWithRelativeWebAuthority_failsFast() {

    assertThatThrownBy(() -> new SecurityHeadersFilter(props("external", "/base/path")))
        .isInstanceOf(InternalErrorException.class)
        .hasMessageContaining("kailash.auth.external.web-authority");
  }
}
