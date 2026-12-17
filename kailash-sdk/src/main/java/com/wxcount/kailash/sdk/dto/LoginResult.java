/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.sdk.dto;

import java.time.Instant;

/**
 * login result (the token appears in plaintext only here; once returned with the response it is
 * stored as a hash).
 *
 * <p>2026-09-09: promoted from engine AuthTokenService.LoginResult to an sdk dto (the AuthApi
 * contract return type; JSON shape unchanged).
 */
public record LoginResult(String token, Instant expiresAt) {

  @Override
  public String toString() {
    return "LoginResult[token=" + (token == null ? null : "***") + ", expiresAt=" + expiresAt + "]";
  }
}
