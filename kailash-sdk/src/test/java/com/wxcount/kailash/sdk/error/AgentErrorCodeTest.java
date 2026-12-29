/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.sdk.error;

import com.wxcount.common.error.ErrorCodeRegistry;
import java.util.HashSet;
import java.util.Set;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AgentErrorCodeTest {

  @Test
  void operationTimeout_codeAndHttpStatus() {
    assertEquals("AGENT-1001", AgentErrorCode.AGENT_OPERATION_TIMEOUT.code());
    assertEquals(503, AgentErrorCode.AGENT_OPERATION_TIMEOUT.httpStatus());
    assertEquals(
        "kailash.agent.operation_timeout", AgentErrorCode.AGENT_OPERATION_TIMEOUT.messageKey());
  }

  @Test
  void operationConflict_codeAndHttpStatus() {
    assertEquals("AGENT-1002", AgentErrorCode.AGENT_OPERATION_CONFLICT.code());
    assertEquals(409, AgentErrorCode.AGENT_OPERATION_CONFLICT.httpStatus());
  }

  @Test
  void disconnected_codeAndHttpStatus() {
    assertEquals("AGENT-1003", AgentErrorCode.DISCONNECTED.code());
    assertEquals(503, AgentErrorCode.DISCONNECTED.httpStatus());
    assertEquals("kailash.agent.disconnected", AgentErrorCode.DISCONNECTED.messageKey());
  }

  @Test
  void messageTooLarge_codeAndHttpStatus() {
    assertEquals("AGENT-1004", AgentErrorCode.AGENT_MESSAGE_TOO_LARGE.code());
    assertEquals(422, AgentErrorCode.AGENT_MESSAGE_TOO_LARGE.httpStatus());
    assertEquals(
        "kailash.agent.message_too_large", AgentErrorCode.AGENT_MESSAGE_TOO_LARGE.messageKey());
  }

  @Test
  void responseTooLarge_codeAndHttpStatus() {
    assertEquals("AGENT-1005", AgentErrorCode.AGENT_RESPONSE_TOO_LARGE.code());
    assertEquals(502, AgentErrorCode.AGENT_RESPONSE_TOO_LARGE.httpStatus());
    assertEquals(
        "kailash.agent.response_too_large", AgentErrorCode.AGENT_RESPONSE_TOO_LARGE.messageKey());
  }

  @Test
  void versionIncompatible_codeAndHttpStatus() {
    assertEquals("AGENT-1006", AgentErrorCode.AGENT_VERSION_INCOMPATIBLE.code());
    assertEquals(409, AgentErrorCode.AGENT_VERSION_INCOMPATIBLE.httpStatus());
    assertEquals(
        "kailash.agent.version_incompatible",
        AgentErrorCode.AGENT_VERSION_INCOMPATIBLE.messageKey());
  }

  @Test
  void allCodesAndMessageKeys_unique() {
    Set<String> codes = new HashSet<>();
    Set<String> keys = new HashSet<>();
    for (AgentErrorCode code : AgentErrorCode.values()) {
      assertTrue(codes.add(code.code()), "duplicate code: " + code.code());
      assertTrue(keys.add(code.messageKey()), "duplicate messageKey: " + code.messageKey());
      assertEquals("AGENT", code.modulePrefix());
    }
  }

  @Test
  void allCodesRegisteredViaStaticBlock() {
    for (AgentErrorCode code : AgentErrorCode.values()) {
      assertTrue(ErrorCodeRegistry.isRegistered(code.code()), code.code() + " must be registered");
    }
  }
}
