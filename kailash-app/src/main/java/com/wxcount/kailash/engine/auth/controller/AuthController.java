/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.auth.controller;

import com.wxcount.common.exception.BadRequestException;
import com.wxcount.kailash.engine.auth.facade.AuthFacade;
import com.wxcount.kailash.engine.auth.provider.AuthProvider;
import com.wxcount.kailash.sdk.api.AuthApi;
import com.wxcount.kailash.sdk.dto.LoginRequest;
import com.wxcount.kailash.sdk.dto.LoginResult;
import com.wxcount.kailash.sdk.error.KailashErrorCode;
import io.swagger.v3.oas.annotations.Operation;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.springframework.http.HttpHeaders;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/auth")
public class AuthController implements AuthApi {

  private final AuthFacade authFacade;

  public AuthController(AuthFacade authFacade) {
    this.authFacade = authFacade;
  }

  @Operation(operationId = "login")
  @PostMapping("/login")
  public LoginResult loginEndpoint(
      @Valid @RequestBody LoginRequest request, HttpServletRequest httpRequest) {
    return authFacade.loginWithIp(
        request.username(), request.password(), httpRequest.getRemoteAddr());
  }

  @Operation(operationId = "logout")
  @PostMapping("/logout")
  public void logoutEndpoint(HttpServletRequest request) {
    if (!AuthProvider.CHANNEL_BEARER.equals(request.getAttribute(AuthProvider.CHANNEL_ATTRIBUTE))) {
      throw new BadRequestException(
          KailashErrorCode.INVALID_ARGUMENT, "logout requires a bearer token");
    }
    String header = request.getHeader(HttpHeaders.AUTHORIZATION);
    String token = header != null ? header.substring(7) : AuthProvider.queryToken(request);
    if (token == null) {
      throw new BadRequestException(
          KailashErrorCode.INVALID_ARGUMENT, "logout requires a bearer token");
    }
    logout(token);
  }

  @Override
  public LoginResult login(String username, String password) {
    return authFacade.login(username, password);
  }

  @Override
  public void logout(String token) {
    authFacade.logout(token);
  }
}
