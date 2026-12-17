/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.auth.controller;

import com.wxcount.common.error.ErrorResponse;
import com.wxcount.kailash.sdk.auth.AuthContext;
import com.wxcount.kailash.sdk.auth.UserRole;
import com.wxcount.kailash.sdk.error.AuthErrorCode;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.web.filter.OncePerRequestFilter;
import tools.jackson.databind.ObjectMapper;

public class AgentScopeFilter extends OncePerRequestFilter {

  private static final String AUTH_PATH = "/api/auth";
  private static final String DATAPLANE_PATH = "/api/internal/dataplane";
  private static final String CATEGORIES_PATH = "/api/categories";

  private final ObjectMapper objectMapper;

  public AgentScopeFilter(ObjectMapper objectMapper) {
    this.objectMapper = objectMapper;
  }

  @Override
  protected void doFilterInternal(
      HttpServletRequest request, HttpServletResponse response, FilterChain chain)
      throws ServletException, IOException {
    String path = request.getRequestURI();
    if (isPathOrDescendant(path, AUTH_PATH)) {
      chain.doFilter(request, response);
      return;
    }

    AuthContext.CurrentUser current = AuthContext.get();
    if (current.role() != UserRole.AGENT || isAgentAllowed(request, path)) {
      chain.doFilter(request, response);
      return;
    }

    writeForbidden(response);
  }

  private static boolean isAgentAllowed(HttpServletRequest request, String path) {
    return isPathOrDescendant(path, DATAPLANE_PATH)
        || (HttpMethod.GET.matches(request.getMethod())
            && isPathOrDescendant(path, CATEGORIES_PATH));
  }

  private static boolean isPathOrDescendant(String path, String root) {
    return path.equals(root) || path.startsWith(root + "/");
  }

  private void writeForbidden(HttpServletResponse response) throws IOException {
    response.setStatus(HttpServletResponse.SC_FORBIDDEN);
    response.setContentType(MediaType.APPLICATION_JSON_VALUE);
    ErrorResponse body =
        new ErrorResponse(
            AuthErrorCode.FORBIDDEN.code(),
            "Forbidden",
            AuthErrorCode.FORBIDDEN.messageKey(),
            null);
    response.getWriter().write(objectMapper.writeValueAsString(body));
  }
}
