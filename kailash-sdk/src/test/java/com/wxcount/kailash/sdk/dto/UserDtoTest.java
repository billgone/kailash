/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.sdk.dto;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;

class UserDtoTest {

  @Test
  void createUserRequest_components() {
    CreateUserRequest req =
        new CreateUserRequest("alice", "Alice", "password123", "USER", "tenant-a", null);
    assertEquals("alice", req.username());
    assertEquals("Alice", req.nickName());
    assertEquals("password123", req.password());
    assertEquals("USER", req.role());
    assertEquals("tenant-a", req.tenantId());
    assertEquals(null, req.agentPool());
  }

  @Test
  void createUserRequest_equality() {
    CreateUserRequest a =
        new CreateUserRequest("alice", "Alice", "password123", "USER", null, null);
    CreateUserRequest b =
        new CreateUserRequest("alice", "Alice", "password123", "USER", null, null);
    CreateUserRequest c =
        new CreateUserRequest("bob", "Bob", "password456", "ROOT", "tenant-a", "TENANT");
    assertEquals(a, b);
    assertNotEquals(a, c);
  }

  @Test
  void loginRequest_components() {
    LoginRequest req = new LoginRequest("alice", "secret");
    assertEquals("alice", req.username());
    assertEquals("secret", req.password());
  }

  @Test
  void loginResult_components() {
    java.time.Instant exp = java.time.Instant.parse("2026-09-10T12:00:00Z");
    LoginResult result = new LoginResult("tok-abc", exp);
    assertEquals("tok-abc", result.token());
    assertEquals(exp, result.expiresAt());
  }

  @Test
  void changePasswordRequest_components() {
    ChangePasswordRequest req = new ChangePasswordRequest("newpassword1");
    assertEquals("newpassword1", req.newPassword());
  }

  @Test
  void changeOwnPasswordRequest_components() {
    ChangeOwnPasswordRequest req = new ChangeOwnPasswordRequest("oldpass", "newpass123");
    assertEquals("oldpass", req.oldPassword());
    assertEquals("newpass123", req.newPassword());
  }

  @Test
  void updateOwnProfileRequest_components() {
    UpdateOwnProfileRequest req = new UpdateOwnProfileRequest("newname", "NewNick");
    assertEquals("newname", req.username());
    assertEquals("NewNick", req.nickName());
  }

  @Test
  void updateOwnProfileRequest_nullFields() {
    UpdateOwnProfileRequest req = new UpdateOwnProfileRequest(null, null);
    assertEquals(null, req.username());
    assertEquals(null, req.nickName());
  }
}
