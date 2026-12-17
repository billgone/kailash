/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.slot.controller;

import com.wxcount.common.exception.NotFoundException;
import com.wxcount.framework.tenant.TenantContext;
import com.wxcount.framework.web.FrameworkExceptionProperties;
import com.wxcount.kailash.engine.slot.facade.SnapshotFacade;
import com.wxcount.kailash.sdk.error.SlotErrorCode;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.doThrow;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(SnapshotController.class)
@ContextConfiguration(classes = {EngineWebSliceConfig.class, SnapshotController.class})
class SnapshotControllerWebTest {

  @Autowired MockMvc mvc;

  @MockitoBean SnapshotFacade facade;
  @MockitoBean FrameworkExceptionProperties frameworkExceptionProperties;
  @MockitoBean TenantContext tenantContext;

  @Test
  void restore_noContent() throws Exception {
    doNothing().when(facade).restore("snap-1");

    mvc.perform(post("/api/snapshots/{snapshotId}/restore", "snap-1")).andExpect(status().isOk());
  }

  @Test
  void restore_notFound_returns404() throws Exception {
    doThrow(new NotFoundException(SlotErrorCode.SNAPSHOT_NOT_FOUND))
        .when(facade)
        .restore("missing");

    mvc.perform(post("/api/snapshots/{snapshotId}/restore", "missing"))
        .andExpect(status().isNotFound());
  }
}
