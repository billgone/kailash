/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.sdk.auth;

import com.wxcount.common.exception.UnauthorizedException;
import com.wxcount.kailash.sdk.error.AuthErrorCode;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

class AuthContextTest {

  @AfterEach
  void cleanup() {
    AuthContext.clear();
  }

  @Test
  void setAndGet_returnsCurrentUser() {
    AuthContext.set("1", "root", UserRole.ROOT);
    AuthContext.CurrentUser user = AuthContext.get();
    assertEquals("1", user.userId());
    assertEquals("root", user.username());
    assertEquals(UserRole.ROOT, user.role());
  }

  @Test
  @DisplayName(
      "three-arg set (system identity / test assembly form) -> tenantId=null (platform level)")
  void threeArgSet_tenantIsNull() {
    AuthContext.set("1", "root", UserRole.ROOT);
    assertNull(AuthContext.get().tenantId());
  }

  @Test
  @DisplayName(
      "set(CurrentUser) writes the whole record -> tenantId preserved (request main path form)")
  void recordSet_preservesTenant() {
    AuthContext.set(new AuthContext.CurrentUser("2", "alice", UserRole.USER, "tenant-a"));
    AuthContext.CurrentUser user = AuthContext.get();
    assertEquals("2", user.userId());
    assertEquals(UserRole.USER, user.role());
    assertEquals("tenant-a", user.tenantId());
  }

  @Test
  void get_withoutSet_throwsUnauthorized() {
    UnauthorizedException ex = assertThrows(UnauthorizedException.class, AuthContext::get);
    assertEquals(AuthErrorCode.UNAUTHENTICATED.code(), ex.getErrorCode().code());
  }

  @Test
  void clear_afterSet_getThrows() {
    AuthContext.set("2", "alice", UserRole.USER);
    AuthContext.clear();
    assertThrows(UnauthorizedException.class, AuthContext::get);
  }

  @Test
  void set_overwritesPrevious() {
    AuthContext.set("1", "root", UserRole.ROOT);
    AuthContext.set("2", "alice", UserRole.USER);
    AuthContext.CurrentUser user = AuthContext.get();
    assertEquals("2", user.userId());
    assertEquals("alice", user.username());
    assertEquals(UserRole.USER, user.role());
  }

  @Test
  void currentUser_recordEquality() {
    AuthContext.CurrentUser a = new AuthContext.CurrentUser("1", "root", UserRole.ROOT, null);
    AuthContext.CurrentUser b = new AuthContext.CurrentUser("1", "root", UserRole.ROOT, null);
    assertEquals(a, b);
    assertEquals(a.hashCode(), b.hashCode());
  }

  @Test
  @DisplayName("record equality includes the tenantId dimension (different tenant = not equal)")
  void currentUser_tenantParticipatesInEquality() {
    AuthContext.CurrentUser plain = new AuthContext.CurrentUser("2", "alice", UserRole.USER, null);
    AuthContext.CurrentUser tenanted =
        new AuthContext.CurrentUser("2", "alice", UserRole.USER, "tenant-a");
    assertEquals(plain, new AuthContext.CurrentUser("2", "alice", UserRole.USER, null));
    assertEquals(false, plain.equals(tenanted));
  }
}
