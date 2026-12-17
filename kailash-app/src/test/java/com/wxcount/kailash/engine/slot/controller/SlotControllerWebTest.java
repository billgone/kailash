/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.slot.controller;

import com.wxcount.common.exception.NotFoundException;
import com.wxcount.framework.tenant.TenantContext;
import com.wxcount.framework.web.FrameworkExceptionProperties;
import com.wxcount.kailash.engine.slot.EngineTestConnection;
import com.wxcount.kailash.engine.slot.EngineTestSeedSpec;
import com.wxcount.kailash.engine.slot.EngineTestSlotSpec;
import com.wxcount.kailash.engine.slot.facade.SlotFacade;
import com.wxcount.kailash.sdk.auth.AuthContext;
import com.wxcount.kailash.sdk.auth.UserRole;
import com.wxcount.kailash.sdk.dto.AcquireRequest;
import com.wxcount.kailash.sdk.dto.ProvisionRequest;
import com.wxcount.kailash.sdk.dto.Slot;
import com.wxcount.kailash.sdk.dto.SlotCredentials;
import com.wxcount.kailash.sdk.dto.SlotStatus;
import com.wxcount.kailash.sdk.dto.Snapshot;
import com.wxcount.kailash.sdk.error.SlotErrorCode;
import java.time.Instant;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(SlotController.class)
@ContextConfiguration(classes = {EngineWebSliceConfig.class, SlotController.class})
class SlotControllerWebTest {

  @Autowired MockMvc mvc;

  @MockitoBean SlotFacade facade;

  @MockitoBean FrameworkExceptionProperties frameworkExceptionProperties;
  @MockitoBean TenantContext tenantContext;

  @BeforeEach
  void setUpAuthContext() {
    AuthContext.set("1", "test-user", UserRole.USER);
  }

  @AfterEach
  void tearDownAuthContext() {
    AuthContext.clear();
  }

  private final tools.jackson.databind.ObjectMapper mapper =
      new tools.jackson.databind.ObjectMapper();

  @Test
  void acquire_returnsSlot() throws Exception {
    Slot slot = slotOf("s1", "tenant_demo_knowledge", SlotStatus.PROVISIONED);
    when(facade.acquireWithWait(any(), any())).thenReturn(slot);

    AcquireRequest req =
        new AcquireRequest(buildSpec("tenant_demo_knowledge", new EngineTestSeedSpec(true)));
    mvc.perform(
            post("/api/slots")
                .contentType(MediaType.APPLICATION_JSON)
                .content(mapper.writeValueAsString(req)))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.slotId").value("s1"))
        .andExpect(jsonPath("$.resourceName").value("tenant_demo_knowledge"));
  }

  @Test
  void acquire_blankSpecResourceName_returns400() throws Exception {

    AcquireRequest req = new AcquireRequest(buildSpec("", new EngineTestSeedSpec(true)));
    mvc.perform(
            post("/api/slots")
                .contentType(MediaType.APPLICATION_JSON)
                .content(mapper.writeValueAsString(req)))
        .andExpect(status().isBadRequest());
  }

  @Test
  void acquire_missingTimeoutSeconds_returns400() throws Exception {

    EngineTestSlotSpec spec =
        new EngineTestSlotSpec("idx-no-timeout", new EngineTestSeedSpec(true));
    spec.setCallerApp("kailash-test");
    spec.setCallerRun("slot-controller-test-" + System.currentTimeMillis());
    AcquireRequest req = new AcquireRequest(spec);
    mvc.perform(
            post("/api/slots")
                .contentType(MediaType.APPLICATION_JSON)
                .content(mapper.writeValueAsString(req)))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.messageKey").value("wxcount.validation.failed"))
        .andExpect(jsonPath("$.code").value("WXCOUNT-4000"));
  }

  @Test
  void acquire_emptySeedSpec_returnsAllocatedSlot() throws Exception {

    Slot slot = slotOf("s2", null, SlotStatus.ALLOCATED);
    when(facade.acquireWithWait(any(), any())).thenReturn(slot);

    AcquireRequest req = new AcquireRequest(buildSpec("idx-empty", new EngineTestSeedSpec(true)));
    mvc.perform(
            post("/api/slots")
                .contentType(MediaType.APPLICATION_JSON)
                .content(mapper.writeValueAsString(req)))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.slotId").value("s2"));
  }

  @Test
  void release_noParam_callsFacadeRelease() throws Exception {

    doNothing().when(facade).release("s1");

    mvc.perform(delete("/api/slots/{slotId}", "s1")).andExpect(status().isOk());
  }

  @Test
  void provision_noContent_withBody() throws Exception {

    ProvisionRequest body = new ProvisionRequest(new EngineTestSeedSpec(true));
    doNothing().when(facade).provision(any(), any());

    mvc.perform(
            post("/api/slots/{slotId}/provision", "s1")
                .contentType(MediaType.APPLICATION_JSON)
                .content(mapper.writeValueAsString(body)))
        .andExpect(status().isOk());
  }

  @Test
  void snapshot_returnsSnapshot() throws Exception {
    Snapshot snap =
        new Snapshot(
            "snap-1", "s1", Instant.parse("2026-08-05T00:00:00Z"), true, 42L, "redis", null, null);
    when(facade.snapshot(eq("s1"), any())).thenReturn(snap);

    mvc.perform(post("/api/slots/{slotId}/snapshot", "s1"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.snapshotId").value("snap-1"))
        .andExpect(jsonPath("$.slotId").value("s1"));
  }

  @Test
  void snapshot_notFound_returns404() throws Exception {
    when(facade.snapshot(eq("missing"), any()))
        .thenThrow(new NotFoundException(SlotErrorCode.SLOT_NOT_FOUND));

    mvc.perform(post("/api/slots/{slotId}/snapshot", "missing")).andExpect(status().isNotFound());
  }

  private EngineTestSlotSpec buildSpec(String resourceName, EngineTestSeedSpec seed) {
    EngineTestSlotSpec spec = new EngineTestSlotSpec(resourceName, seed);
    spec.setTimeoutSeconds(600);
    spec.setCallerApp("kailash-test");
    spec.setCallerRun("slot-controller-test-" + System.currentTimeMillis());
    return spec;
  }

  private static Slot slotOf(String slotId, String resourceName, SlotStatus status) {
    return new Slot(
        slotId,
        "engine-test",
        resourceName,
        new EngineTestConnection(),
        java.util.Map.of(),
        new SlotCredentials("elastic", "pw", null),
        status,
        Instant.parse("2026-08-05T01:00:00Z"),
        null,
        null,
        Boolean.FALSE,
        null);
  }
}
