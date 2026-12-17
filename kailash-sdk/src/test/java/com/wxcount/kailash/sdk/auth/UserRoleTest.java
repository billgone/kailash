/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.sdk.auth;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class UserRoleTest {

  @Test
  void values_countIs3() {
    assertEquals(3, UserRole.values().length);
  }

  @Test
  void valueOf_roundTrip() {
    for (UserRole r : UserRole.values()) {
      assertEquals(r, UserRole.valueOf(r.name()));
    }
  }

  @Test
  void allRoles_present() {
    assertEquals(UserRole.ROOT, UserRole.valueOf("ROOT"));
    assertEquals(UserRole.USER, UserRole.valueOf("USER"));
    assertEquals(UserRole.AGENT, UserRole.valueOf("AGENT"));
  }
}
