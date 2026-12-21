/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.auth.controller;

import com.wxcount.common.error.ErrorResponse;
import com.wxcount.common.exception.ForbiddenException;
import com.wxcount.common.exception.UnauthorizedException;
import com.wxcount.kailash.engine.audit.service.ClientIpContext;
import com.wxcount.kailash.engine.auth.provider.AuthProvider;
import com.wxcount.kailash.sdk.auth.AuthContext;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.web.filter.OncePerRequestFilter;
import tools.jackson.databind.ObjectMapper;

@Slf4j
public class AuthFilter extends OncePerRequestFilter {

  private static final String LOGIN_PATH = "/api/auth/login";

  private final AuthProvider authProvider;
  private final ObjectMapper objectMapper;

  public AuthFilter(AuthProvider authProvider, ObjectMapper objectMapper) {
    this.authProvider = authProvider;
    this.objectMapper = objectMapper;
  }

  @Override
  protected void doFilterInternal(
      HttpServletRequest request, HttpServletResponse response, FilterChain chain)
      throws ServletException, IOException {
    try {

      ClientIpContext.set(request.getRemoteAddr());
      if (LOGIN_PATH.equals(request.getRequestURI())) {

        chain.doFilter(request, response);
        return;
      }
      AuthContext.CurrentUser current = authProvider.authenticate(request);
      AuthContext.set(current);
      chain.doFilter(request, response);
    } catch (UnauthorizedException e) {

      log.warn(
          "[auth] 401: errorCode={}, channel={}, remoteAddr={}, path={}",
          e.getErrorCode().messageKey(),
          request.getAttribute(AuthProvider.CHANNEL_ATTRIBUTE),
          request.getRemoteAddr(),
          request.getRequestURI());
      writeUnauthorized(response, e);
    } catch (ForbiddenException e) {

      log.warn(
          "[auth] 403: errorCode={}, channel={}, remoteAddr={}, path={}",
          e.getErrorCode().messageKey(),
          request.getAttribute(AuthProvider.CHANNEL_ATTRIBUTE),
          request.getRemoteAddr(),
          request.getRequestURI());
      writeForbidden(response, e);
    } finally {
      AuthContext.clear();
      ClientIpContext.clear();
    }
  }

  private void writeForbidden(HttpServletResponse response, ForbiddenException e)
      throws IOException {
    response.setStatus(HttpServletResponse.SC_FORBIDDEN);
    response.setContentType(MediaType.APPLICATION_JSON_VALUE);

    ErrorResponse body =
        new ErrorResponse(e.getCode(), "Forbidden", e.getErrorCode().messageKey(), null);
    response.getWriter().write(objectMapper.writeValueAsString(body));
  }

  private void writeUnauthorized(HttpServletResponse response, UnauthorizedException e)
      throws IOException {
    response.setStatus(HttpServletResponse.SC_UNAUTHORIZED);
    response.setHeader(HttpHeaders.WWW_AUTHENTICATE, authProvider.wwwAuthenticateChallenge());
    response.setHeader(AuthProvider.AUTH_MODE_HEADER, authProvider.authMode());
    response.setContentType(MediaType.APPLICATION_JSON_VALUE);
    ErrorResponse body =
        new ErrorResponse(e.getCode(), fallbackMessage(e), e.getErrorCode().messageKey(), null);
    response.getWriter().write(objectMapper.writeValueAsString(body));
  }

  private static String fallbackMessage(UnauthorizedException e) {
    return switch (e.getErrorCode().messageKey()) {
      case "kailash.auth.bad_credentials" -> "Invalid username or password";
      case "kailash.auth.token_expired" -> "Token expired or revoked";
      default -> "Unauthenticated";
    };
  }
}
