/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.pool.controller;

import com.wxcount.common.json.Jackson;
import com.wxcount.framework.tenant.TenantContext;
import com.wxcount.framework.web.FrameworkExceptionProperties;
import com.wxcount.kailash.engine.slot.controller.EngineWebSliceConfig;
import com.wxcount.kailash.engine.slot.facade.PoolFacade;
import com.wxcount.kailash.sdk.dto.PgPoolInstanceView;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(PoolAdminController.class)
@ContextConfiguration(classes = {EngineWebSliceConfig.class, PoolAdminController.class})
class PoolAdminControllerTest {

  @Autowired MockMvc mvc;
  @MockitoBean PoolFacade facade;
  @MockitoBean Jackson jackson;
  @MockitoBean FrameworkExceptionProperties frameworkExceptionProperties;
  @MockitoBean TenantContext tenantContext;

  @Test
  void listUsesAdminRouteAndReturnsPoolView() throws Exception {
    when(facade.listPgPoolResources())
        .thenReturn(List.of(new PgPoolInstanceView("pg-a", 50, 2, Map.of("READY", 2L), 0.0, null)));

    mvc.perform(get("/api/admin/pg-pool/resources"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$[0].instanceName").value("pg-a"))
        .andExpect(jsonPath("$[0].capacity").value(50))
        .andExpect(jsonPath("$[0].poolCapacity").value(2))
        .andExpect(jsonPath("$[0].stateCounts.READY").value(2));
  }

  @Test
  void discardUsesPostRouteAndDelegatesToFacade() throws Exception {
    mvc.perform(post("/api/admin/pg-pool/resources/{id}/discard", "pool-1"))
        .andExpect(status().isOk());

    verify(facade).discardAsAdmin("pool-1");
  }
}
