/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.sdk.error;

import com.wxcount.common.error.ErrorCodeRegistry;
import java.util.HashSet;
import java.util.Set;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AuthErrorCodeTest {

  @Test
  void unauthenticated_codeAndHttpStatus() {
    assertEquals("AUTH-1001", AuthErrorCode.UNAUTHENTICATED.code());
    assertEquals(401, AuthErrorCode.UNAUTHENTICATED.httpStatus());
    assertEquals("kailash.auth.unauthenticated", AuthErrorCode.UNAUTHENTICATED.messageKey());
  }

  @Test
  void badCredentials_codeAndHttpStatus() {
    assertEquals("AUTH-1002", AuthErrorCode.BAD_CREDENTIALS.code());
    assertEquals(401, AuthErrorCode.BAD_CREDENTIALS.httpStatus());
    assertEquals("kailash.auth.bad_credentials", AuthErrorCode.BAD_CREDENTIALS.messageKey());
  }

  @Test
  void tokenExpired_codeAndHttpStatus() {
    assertEquals("AUTH-1003", AuthErrorCode.TOKEN_EXPIRED.code());
    assertEquals(401, AuthErrorCode.TOKEN_EXPIRED.httpStatus());
    assertEquals("kailash.auth.token_expired", AuthErrorCode.TOKEN_EXPIRED.messageKey());
  }

  @Test
  void forbidden_codeAndHttpStatus() {
    assertEquals("AUTH-1004", AuthErrorCode.FORBIDDEN.code());
    assertEquals(403, AuthErrorCode.FORBIDDEN.httpStatus());
    assertEquals("kailash.auth.forbidden", AuthErrorCode.FORBIDDEN.messageKey());
  }

  @Test
  void userNotFound_codeAndHttpStatus() {
    assertEquals("AUTH-1005", AuthErrorCode.USER_NOT_FOUND.code());
    assertEquals(404, AuthErrorCode.USER_NOT_FOUND.httpStatus());
    assertEquals("kailash.auth.user_not_found", AuthErrorCode.USER_NOT_FOUND.messageKey());
  }

  @Test
  void usernameTaken_codeAndHttpStatus() {
    assertEquals("AUTH-1006", AuthErrorCode.USERNAME_TAKEN.code());
    assertEquals(409, AuthErrorCode.USERNAME_TAKEN.httpStatus());
    assertEquals("kailash.auth.username_taken", AuthErrorCode.USERNAME_TAKEN.messageKey());
  }

  @Test
  void userHasActiveSlots_codeAndHttpStatus() {
    assertEquals("AUTH-1007", AuthErrorCode.USER_HAS_ACTIVE_SLOTS.code());
    assertEquals(409, AuthErrorCode.USER_HAS_ACTIVE_SLOTS.httpStatus());
    assertEquals(
        "kailash.auth.user_has_active_slots", AuthErrorCode.USER_HAS_ACTIVE_SLOTS.messageKey());
  }

  @Test
  void invalidOldPassword_codeAndHttpStatus() {
    assertEquals("AUTH-1009", AuthErrorCode.INVALID_OLD_PASSWORD.code());
    assertEquals(400, AuthErrorCode.INVALID_OLD_PASSWORD.httpStatus());
    assertEquals(
        "kailash.auth.invalid_old_password", AuthErrorCode.INVALID_OLD_PASSWORD.messageKey());
  }

  @Test
  void nicknameTaken_codeAndHttpStatus() {
    assertEquals("AUTH-1010", AuthErrorCode.NICKNAME_TAKEN.code());
    assertEquals(409, AuthErrorCode.NICKNAME_TAKEN.httpStatus());
    assertEquals("kailash.auth.nickname_taken", AuthErrorCode.NICKNAME_TAKEN.messageKey());
  }

  @Test
  void allCodes_unique() {
    Set<String> codes = new HashSet<>();
    for (AuthErrorCode c : AuthErrorCode.values()) {
      assertTrue(codes.add(c.code()), "duplicate code: " + c.code());
    }
    assertEquals(AuthErrorCode.values().length, codes.size());
  }

  @Test
  void allMessageKeys_unique() {
    Set<String> keys = new HashSet<>();
    for (AuthErrorCode c : AuthErrorCode.values()) {
      assertTrue(keys.add(c.messageKey()), "duplicate messageKey: " + c.messageKey());
    }
  }

  @Test
  void modulePrefix_isAuth() {
    for (AuthErrorCode c : AuthErrorCode.values()) {
      assertEquals("AUTH", c.modulePrefix());
    }
  }

  @Test
  void allCodesRegisteredViaStaticBlock() {
    AuthErrorCode.values();
    for (AuthErrorCode c : AuthErrorCode.values()) {
      assertTrue(ErrorCodeRegistry.isRegistered(c.code()), c.code() + " must be registered");
    }
  }

  @Test
  void valueOf_roundTrip() {
    for (AuthErrorCode c : AuthErrorCode.values()) {
      assertEquals(c, AuthErrorCode.valueOf(c.name()));
    }
  }
}
