/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.config;

import com.wxcount.common.error.SystemErrorCode;
import com.wxcount.common.exception.InternalErrorException;
import com.wxcount.kailash.engine.auth.AuthProperties;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.net.MalformedURLException;
import java.net.URI;
import java.net.URL;
import org.springframework.web.filter.OncePerRequestFilter;

public class SecurityHeadersFilter extends OncePerRequestFilter {

  public static final String CSP =
      "default-src 'self'; style-src 'self' 'unsafe-inline'; object-src 'none'; base-uri 'self';"
          + " frame-ancestors 'none'";

  private final String contentSecurityPolicy;

  public SecurityHeadersFilter(AuthProperties authProperties) {
    this.contentSecurityPolicy = cspFor(authProperties);
  }

  @Override
  protected void doFilterInternal(
      HttpServletRequest request, HttpServletResponse response, FilterChain chain)
      throws ServletException, IOException {
    response.setHeader("X-Content-Type-Options", "nosniff");
    response.setHeader("X-Frame-Options", "DENY");
    response.setHeader("Content-Security-Policy", contentSecurityPolicy);
    response.setHeader("Referrer-Policy", "no-referrer");
    response.setHeader("Permissions-Policy", "camera=(), microphone=(), geolocation=()");
    response.setHeader("Strict-Transport-Security", "max-age=31536000");
    String requestUri = request.getRequestURI();
    if (requestUri.startsWith("/api/") || requestUri.startsWith("/actuator/")) {
      response.setHeader("Cache-Control", "no-store");
    }
    chain.doFilter(request, response);
  }

  private static String cspFor(AuthProperties authProperties) {
    if (!"external".equals(authProperties.getMode())) {
      return CSP;
    }
    String webAuthority = authProperties.getExternal().getWebAuthority();
    if (webAuthority == null || webAuthority.isBlank()) {
      return CSP;
    }
    return CSP + "; connect-src 'self' " + originOf(webAuthority);
  }

  private static String originOf(String webAuthority) {

    URL url;
    try {
      url = URI.create(webAuthority).toURL();
    } catch (IllegalArgumentException | MalformedURLException e) {
      throw new InternalErrorException(
          SystemErrorCode.CONFIGURATION_ERROR,
          "kailash.auth.external.web-authority is not a valid URL: " + webAuthority,
          e);
    }
    if (url.getHost() == null || url.getHost().isBlank()) {
      throw new InternalErrorException(
          SystemErrorCode.CONFIGURATION_ERROR,
          "kailash.auth.external.web-authority missing host: " + webAuthority);
    }
    int port = url.getPort();
    return port == -1
        ? url.getProtocol() + "://" + url.getHost()
        : url.getProtocol() + "://" + url.getHost() + ":" + port;
  }
}
