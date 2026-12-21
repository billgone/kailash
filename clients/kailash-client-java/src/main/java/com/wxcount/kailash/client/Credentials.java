/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: MIT
 */
package com.wxcount.kailash.client;

import com.wxcount.common.error.SystemErrorCode;
import com.wxcount.common.exception.BadRequestException;

public final class Credentials {

  private enum Kind {
    PASSWORD,
    TOKEN,
    NONE
  }

  private final Kind kind;
  private final String username;
  private final String password;
  private final String token;

  private Credentials(Kind kind, String username, String password, String token) {
    this.kind = kind;
    this.username = username;
    this.password = password;
    this.token = token;
  }

  public static Credentials password(String username, String password) {
    return new Credentials(Kind.PASSWORD, username, password, null);
  }

  public static Credentials token(String token) {
    if (token == null || token.isBlank()) {
      throw new BadRequestException(
          SystemErrorCode.INVALID_ARGUMENT, "kailash token must not be null or blank");
    }
    return new Credentials(Kind.TOKEN, null, null, token);
  }

  public static Credentials none() {
    return new Credentials(Kind.NONE, null, null, null);
  }

  public String kind() {
    return switch (kind) {
      case PASSWORD -> "password";
      case TOKEN -> "token";
      case NONE -> "none";
    };
  }

  String username() {
    return username;
  }

  String password() {
    return password;
  }

  String token() {
    return token;
  }
}
