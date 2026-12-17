/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.sdk.api;

import com.wxcount.kailash.sdk.dto.LoginResult;

/**
 * Authentication contract (POST /api/auth/login, POST /api/auth/logout).
 *
 * <p><b>Three-party implementation contract</b> (aligned with {@link SlotApi}): Server Facade
 * (AuthFacade implements, transaction boundary) / Server Controller (AuthController implements,
 * REST entry point) / Generated Client (OpenAPI generated).
 */
public interface AuthApi {

  /**
   * Verifies the password → issues a token (the raw password appears exactly once; it is persisted
   * as SHA-256 after the response).
   */
  LoginResult login(String username, String password);

  /** Revokes the current Bearer token (sets revokedAt; idempotent). */
  void logout(String token);
}
