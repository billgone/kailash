/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.slot.controller;

import com.wxcount.common.json.Jackson;
import com.wxcount.framework.tenant.TenantContext;
import com.wxcount.framework.web.FrameworkExceptionProperties;
import com.wxcount.kailash.engine.slot.facade.InstanceFacade;
import com.wxcount.kailash.sdk.dto.InstanceDescriptor;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(InstanceController.class)
@ContextConfiguration(classes = {EngineWebSliceConfig.class, InstanceController.class})
class InstanceControllerTest {

  @Autowired MockMvc mvc;

  @MockitoBean InstanceFacade facade;

  @MockitoBean Jackson jackson;
  @MockitoBean FrameworkExceptionProperties frameworkExceptionProperties;
  @MockitoBean TenantContext tenantContext;

  @Test
  void getListRedacted() throws Exception {

    when(facade.listInstances("postgresql"))
        .thenReturn(
            List.of(
                new InstanceDescriptor(
                    "pg-1",
                    "postgresql",
                    "17",
                    "jdbc:postgresql://pg:5432/kailash",
                    null,
                    true,
                    2L,
                    1,
                    null),
                new InstanceDescriptor(
                    "pg-2",
                    "postgresql",
                    "18",
                    "jdbc:postgresql://pg2:5432/kailash",
                    null,
                    false,
                    0L,
                    1,
                    null)));

    mvc.perform(get("/api/categories/{category}/instances", "postgresql"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$").isArray())
        .andExpect(jsonPath("$[0].name").value("pg-1"))
        .andExpect(jsonPath("$[0].version").value("17"))
        .andExpect(jsonPath("$[0].endpoint").value("jdbc:postgresql://pg:5432/kailash"))
        .andExpect(jsonPath("$[0].healthy").value(true))
        .andExpect(jsonPath("$[0].activeSlots").value(2))
        .andExpect(jsonPath("$[1].name").value("pg-2"))
        .andExpect(jsonPath("$[1].healthy").value(false))
        .andExpect(jsonPath("$[0].adminCredentials").doesNotExist())
        .andExpect(jsonPath("$[1].adminCredentials").doesNotExist());
  }
}
