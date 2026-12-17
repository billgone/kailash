/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.slot.controller;

import com.wxcount.common.exception.NotFoundException;
import com.wxcount.framework.tenant.TenantContext;
import com.wxcount.framework.web.FrameworkExceptionProperties;
import com.wxcount.kailash.engine.slot.facade.ProbeFacade;
import com.wxcount.kailash.sdk.dto.ProbeResult;
import com.wxcount.kailash.sdk.dto.SlotStatus;
import com.wxcount.kailash.sdk.error.SlotErrorCode;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(ProbeController.class)
@ContextConfiguration(classes = {EngineWebSliceConfig.class, ProbeController.class})
class ProbeControllerWebTest {

  @Autowired MockMvc mvc;

  @MockitoBean ProbeFacade facade;
  @MockitoBean FrameworkExceptionProperties frameworkExceptionProperties;
  @MockitoBean TenantContext tenantContext;

  @Test
  void health_returnsProbe() throws Exception {
    ProbeResult.HealthProbe probe =
        new ProbeResult.HealthProbe("s1", SlotStatus.PROVISIONED, "green", Instant.now());
    when(facade.health("s1")).thenReturn(probe);

    mvc.perform(get("/api/slots/{slotId}/health", "s1"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.slotId").value("s1"))
        .andExpect(jsonPath("$.healthDetail").value("green"));
  }

  @Test
  void logs_forwardsQueryParams() throws Exception {
    ProbeResult.LogsProbe probe =
        new ProbeResult.LogsProbe("s1", 0, 50, 2L, List.of(Map.of("message", "hi")));
    when(facade.logs(eq("s1"), eq(0), eq(50), eq("error"))).thenReturn(probe);

    mvc.perform(
            get("/api/slots/{slotId}/logs", "s1")
                .param("page", "0")
                .param("size", "50")
                .param("query", "error"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.total").value(2));
  }

  @Test
  void logs_sizeAboveMax_returns400() throws Exception {
    mvc.perform(get("/api/slots/{slotId}/logs", "s1").param("size", "201"))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.messageKey").value("kailash.invalid_argument"))
        .andExpect(jsonPath("$.code").value("KAILASH-4001"));
    verifyNoInteractions(facade);
  }

  @Test
  void logs_sizeZero_returns400() throws Exception {
    mvc.perform(get("/api/slots/{slotId}/logs", "s1").param("size", "0"))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.messageKey").value("kailash.invalid_argument"));
    verifyNoInteractions(facade);
  }

  @Test
  void logs_negativePage_returns400() throws Exception {
    mvc.perform(get("/api/slots/{slotId}/logs", "s1").param("page", "-1"))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.messageKey").value("kailash.invalid_argument"));
    verifyNoInteractions(facade);
  }

  @Test
  void logs_sizeAtMax_forwardsToFacade() throws Exception {

    ProbeResult.LogsProbe probe = new ProbeResult.LogsProbe("s1", 0, 200, 0L, List.of());
    when(facade.logs(eq("s1"), eq(0), eq(200), isNull())).thenReturn(probe);

    mvc.perform(get("/api/slots/{slotId}/logs", "s1").param("size", "200"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.size").value(200));
  }

  @Test
  void health_notFound_returns404() throws Exception {
    when(facade.health("missing")).thenThrow(new NotFoundException(SlotErrorCode.SLOT_NOT_FOUND));

    mvc.perform(get("/api/slots/{slotId}/health", "missing")).andExpect(status().isNotFound());
  }
}
