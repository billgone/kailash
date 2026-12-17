/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.cdprelay.remote;

import com.wxcount.kailash.sdk.auth.AuthContext;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpHeaders;
import org.springframework.util.AntPathMatcher;
import org.springframework.util.StringUtils;
import org.springframework.web.filter.OncePerRequestFilter;

@Slf4j
public final class RelayCredentialFilter extends OncePerRequestFilter {

  private static final String CDP_PATH = "/api/slots/*/cdp";
  private static final String CDP_CHILDREN_PATH = "/api/slots/*/cdp/**";
  private static final AntPathMatcher PATH_MATCHER = new AntPathMatcher();

  @Override
  protected boolean shouldNotFilter(HttpServletRequest request) {
    String path = request.getRequestURI();
    return !PATH_MATCHER.match(CDP_PATH, path) && !PATH_MATCHER.match(CDP_CHILDREN_PATH, path);
  }

  @Override
  protected void doFilterInternal(
      HttpServletRequest request, HttpServletResponse response, FilterChain chain)
      throws ServletException, IOException {
    String raw = request.getHeader(HttpHeaders.AUTHORIZATION);
    if (!StringUtils.hasText(raw)) {
      raw = bearerCredentials(request.getQueryString());
    }
    try {
      if (StringUtils.hasText(raw)) {
        RelayCredentials.set(raw);
      }
      chain.doFilter(request, response);
    } finally {
      RelayCredentials.clear();
      AuthContext.clear();
    }
  }

  private static String bearerCredentials(String query) {
    if (query == null || query.isEmpty()) {
      return null;
    }
    String token = null;
    for (String pair : query.split("&")) {
      int equals = pair.indexOf('=');
      String name = equals < 0 ? pair : pair.substring(0, equals);
      String rawValue = equals < 0 ? "" : pair.substring(equals + 1);
      if ("token".equals(name) && !rawValue.isEmpty()) {
        try {
          token = URLDecoder.decode(rawValue, StandardCharsets.UTF_8);
        } catch (IllegalArgumentException e) {
          if (log.isDebugEnabled()) {
            log.debug("[cdp-relay] malformed token query parameter; treating it as missing", e);
          }
          return null;
        }
      }
    }
    return token == null ? null : "Bearer " + token;
  }
}
