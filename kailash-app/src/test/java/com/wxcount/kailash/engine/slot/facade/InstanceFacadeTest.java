/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.slot.facade;

import com.wxcount.kailash.engine.slot.pool.InstanceService;
import com.wxcount.kailash.sdk.auth.AuthContext;
import com.wxcount.kailash.sdk.auth.UserRole;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class InstanceFacadeTest {

  private InstanceService instanceService;
  private InstanceFacade facade;

  @BeforeEach
  void setUp() {
    instanceService = mock(InstanceService.class);
    facade = new InstanceFacade(instanceService);
    AuthContext.set("1", "root", UserRole.ROOT);
  }

  @AfterEach
  void clearAuth() {
    AuthContext.clear();
  }

  @Test
  @DisplayName("listInstances as ROOT -> no gate, platform scope (tenantOf=null) to service.list")
  void listDelegatesWithoutGate() {
    when(instanceService.list("mysql", null)).thenReturn(List.of());

    assertThat(facade.listInstances("mysql")).isEmpty();

    verify(instanceService).list("mysql", null);
  }

  @Test
  @DisplayName(
      "listInstances tenant scopes: USER passes own tenant, tenant-null AGENT passes null (platform)")
  void listInstances_tenantScopesFollowTenantOf() {
    when(instanceService.list("mysql", "tenant-a")).thenReturn(List.of());
    when(instanceService.list("mysql", null)).thenReturn(List.of());

    AuthContext.set(new AuthContext.CurrentUser("2", "alice", UserRole.USER, "tenant-a"));
    facade.listInstances("mysql");
    verify(instanceService).list("mysql", "tenant-a");

    AuthContext.set(new AuthContext.CurrentUser("3", "relay", UserRole.AGENT, null));
    facade.listInstances("mysql");
    verify(instanceService).list("mysql", null);
  }
}
