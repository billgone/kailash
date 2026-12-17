/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.sdk.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/**
 * login request ({@code POST /api/auth/login}): username + plaintext password (the standard form
 * assuming HTTPS at the transport layer, aligned with the tangka-sdk auth request pattern).
 *
 * <p>Validation (jakarta.validation): both fields are {@code @NotBlank} — empty strings/null are
 * mapped to 400 by {@code GlobalExceptionHandler} and never reach the service password-verification
 * path. {@code username} is additionally constrained to {@code [A-Za-z0-9_.@-]{1,64}} (blocking
 * control characters, whitespace, and oversized inputs before password verification and audit
 * logging).
 *
 * <p>{@link #toString()} redaction (the password is always printed as ***): Spring's
 * RequestResponseBodyMethodProcessor prints {@code Read "application/json" to [<object toString>]}
 * at DEBUG log level — a record's automatic toString would write the login password in plaintext
 * into the container log (2026-11-22 redis-pinned redaction e2e evidence: the cdp-relay
 * registration login's helper password leaked through that line). Same pattern as {@link
 * SlotCredentials}.
 *
 * @param username username (1–64 chars matching {@code [A-Za-z0-9_.@-]+})
 * @param password plaintext password
 * @author kailash-sdk
 * @since 1.0
 */
public record LoginRequest(
    @NotBlank
        @Size(max = LoginRequest.USERNAME_MAX_LENGTH, message = LoginRequest.USERNAME_MESSAGE)
        @Pattern(regexp = LoginRequest.USERNAME_PATTERN, message = LoginRequest.USERNAME_MESSAGE)
        String username,
    @NotBlank String password) {

  /** Maximum allowed length of a username across login, user creation, and profile updates. */
  public static final int USERNAME_MAX_LENGTH = 64;

  /** Allowed character set for usernames across login, user creation, and profile updates. */
  public static final String USERNAME_PATTERN = "[A-Za-z0-9_.@-]+";

  /** Standard validation error message shared by username DTO constraints. */
  public static final String USERNAME_MESSAGE = "username must match [A-Za-z0-9_.@-]{1,64}";

  @Override
  public String toString() {
    return "LoginRequest[username="
        + (username == null ? null : username)
        + ", password="
        + (password == null ? null : "***")
        + "]";
  }
}
