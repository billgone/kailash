/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.slot.controller;

import com.wxcount.framework.tenant.TenantContext;
import com.wxcount.framework.web.FrameworkExceptionProperties;
import com.wxcount.kailash.engine.slot.facade.SlotFacade;
import com.wxcount.kailash.sdk.auth.AuthContext;
import com.wxcount.kailash.sdk.auth.UserRole;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(SlotController.class)
@ContextConfiguration(classes = {EngineWebSliceConfig.class, SlotController.class})
class UnknownFieldRestAdviceWebTest {

  @Autowired MockMvc mvc;

  @MockitoBean SlotFacade facade;
  @MockitoBean FrameworkExceptionProperties frameworkExceptionProperties;
  @MockitoBean TenantContext tenantContext;

  @BeforeEach
  void setUpAuthContext() {
    AuthContext.set("1", "advice-test-user", UserRole.USER);
  }

  @AfterEach
  void tearDownAuthContext() {
    AuthContext.clear();
  }

  @Test
  @DisplayName("acquire spec unknown field -> 400 SYS-3007, message names the field + category")
  void specUnknownField_namesFieldInMessage() throws Exception {

    mvc.perform(
            post("/api/slots")
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    "{\"spec\": {\"category\": \"engine-test\", \"timeoutSeconds\": 600,"
                        + " \"callerApp\": \"kailash-it\", \"callerRun\": \"advice-test\","
                        + " \"idempotencyKey\": \"k1\"}}"))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("SYS-3007"))
        .andExpect(jsonPath("$.messageKey").value("sys.invalid_argument"))
        .andExpect(jsonPath("$.message", containsString("unknown field \"idempotencyKey\"")))
        .andExpect(jsonPath("$.message", containsString("for category \"engine-test\"")))

        .andExpect(jsonPath("$.message", containsString("timeoutSeconds")))

        .andExpect(jsonPath("$.message", not(containsString("Unrecognized"))))
        .andExpect(jsonPath("$.message", not(containsString("is the category correct"))));
  }

  @Test
  @DisplayName("acquire top-level unknown field -> 400 SYS-3007, names it without category")
  void topLevelUnknownField_namesFieldWithoutCategory() throws Exception {

    mvc.perform(
            post("/api/slots")
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    "{\"spec\": {\"category\": \"engine-test\", \"timeoutSeconds\": 600,"
                        + " \"callerApp\": \"kailash-it\", \"callerRun\": \"advice-test\"},"
                        + " \"idempotencyKeys\": \"typo\"}"))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("SYS-3007"))
        .andExpect(jsonPath("$.messageKey").value("sys.invalid_argument"))
        .andExpect(jsonPath("$.message", containsString("unknown field \"idempotencyKeys\"")))
        .andExpect(jsonPath("$.message", not(containsString("for category"))));
  }

  @Test
  @DisplayName("pure JSON syntax error -> 400 SYS-3007, framework generic message kept")
  void syntaxError_keepsFrameworkGenericMessage() throws Exception {

    mvc.perform(post("/api/slots").contentType(MediaType.APPLICATION_JSON).content("{\"spec\": "))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("SYS-3007"))
        .andExpect(jsonPath("$.messageKey").value("sys.invalid_argument"))
        .andExpect(jsonPath("$.message", not(containsString("unknown field"))));
  }
}
