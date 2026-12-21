/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.auth.provider;

import com.wxcount.common.exception.UnauthorizedException;
import com.wxcount.kailash.engine.auth.AuthProperties;
import com.wxcount.kailash.engine.auth.repository.UserEntity;
import com.wxcount.kailash.engine.auth.service.AuthTokenService;
import com.wxcount.kailash.sdk.auth.AuthContext;
import com.wxcount.kailash.sdk.error.AuthErrorCode;
import jakarta.servlet.http.HttpServletRequest;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.HttpHeaders;
import org.springframework.stereotype.Component;

@Component
@ConditionalOnProperty(name = "kailash.auth.mode", havingValue = "local", matchIfMissing = true)
public class LocalAuthProvider implements AuthProvider {

  private final AuthTokenService authTokenService;
  private final AuthProperties authProperties;

  public LocalAuthProvider(AuthTokenService authTokenService, AuthProperties authProperties) {
    this.authTokenService = authTokenService;
    this.authProperties = authProperties;
  }

  @Override
  public String authMode() {
    return "local";
  }

  @Override
  public String wwwAuthenticateChallenge() {
    if (authProperties.isBasicEnabled()) {
      return "Basic realm=\"kailash\", Bearer realm=\"kailash\"";
    }
    return "Bearer realm=\"kailash\"";
  }

  @Override
  public AuthContext.CurrentUser authenticate(HttpServletRequest request) {
    String header = request.getHeader(HttpHeaders.AUTHORIZATION);
    AuthContext.CurrentUser current;
    if (header != null && !header.isBlank()) {
      if (header.startsWith("Basic ")) {

        if (!authProperties.isBasicEnabled()) {
          throw new UnauthorizedException(AuthErrorCode.UNAUTHENTICATED);
        }
        UserEntity user = authenticateBasicHeader(header.substring(6));
        current =
            new AuthContext.CurrentUser(
                user.getId(), user.getUsername(), user.getRole(), user.getTenantId());
        request.setAttribute(CHANNEL_ATTRIBUTE, CHANNEL_BASIC);
      } else if (header.startsWith("Bearer ")) {
        current = authTokenService.authenticateBearer(header.substring(7));
        request.setAttribute(CHANNEL_ATTRIBUTE, CHANNEL_BEARER);
      } else {
        throw new UnauthorizedException(AuthErrorCode.UNAUTHENTICATED);
      }
    } else {

      if (!isCdpPath(request.getRequestURI())) {
        throw new UnauthorizedException(AuthErrorCode.UNAUTHENTICATED);
      }
      String queryToken = AuthProvider.queryToken(request);
      if (queryToken == null) {
        throw new UnauthorizedException(AuthErrorCode.UNAUTHENTICATED);
      }
      current = authTokenService.authenticateBearer(queryToken);
      request.setAttribute(CHANNEL_ATTRIBUTE, CHANNEL_BEARER);
    }
    return current;
  }

  static boolean isCdpPath(String uri) {
    return uri.startsWith("/api/slots/") && uri.contains("/cdp");
  }

  private UserEntity authenticateBasicHeader(String base64Credentials) {
    String decoded;
    try {
      decoded = new String(Base64.getDecoder().decode(base64Credentials), StandardCharsets.UTF_8);
    } catch (IllegalArgumentException e) {
      throw new UnauthorizedException(AuthErrorCode.UNAUTHENTICATED);
    }
    int colon = decoded.indexOf(':');
    if (colon < 0) {
      throw new UnauthorizedException(AuthErrorCode.UNAUTHENTICATED);
    }
    return authTokenService.authenticateBasic(
        decoded.substring(0, colon), decoded.substring(colon + 1));
  }
}
