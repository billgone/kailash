/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.auth.service;

import com.wxcount.kailash.sdk.auth.AuthContext;
import com.wxcount.kailash.sdk.auth.UserRole;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

@DisplayName("Authz.tenantOf: role x effective-tenant semantics")
class AuthzTenantOfTest {

  @Test
  @DisplayName(
      "ROOT -> null (platform-level, cross-tenant; not narrowed even when the context carries a tenantId)")
  void root_isPlatformLevel() {
    assertNull(Authz.tenantOf(new AuthContext.CurrentUser("1", "root", UserRole.ROOT, "tenant-a")));
    assertNull(Authz.tenantOf(new AuthContext.CurrentUser("1", "root", UserRole.ROOT, null)));
  }

  @Test
  @DisplayName("USER -> passes through tenantId")
  void user_passesThroughTenant() {
    assertEquals(
        "tenant-a",
        Authz.tenantOf(new AuthContext.CurrentUser("2", "alice", UserRole.USER, "tenant-a")));
  }

  @Test
  @DisplayName("AGENT with tenantId (TENANT agent) -> passes through")
  void tenantAgent_passesThroughTenant() {
    assertEquals(
        "tenant-a",
        Authz.tenantOf(new AuthContext.CurrentUser("3", "agent-1", UserRole.AGENT, "tenant-a")));
  }

  @Test
  @DisplayName("AGENT without tenantId (cdp-relay service account / PROVIDER agent) -> null")
  void platformAgent_null() {
    assertNull(Authz.tenantOf(new AuthContext.CurrentUser("4", "relay", UserRole.AGENT, null)));
  }
}
