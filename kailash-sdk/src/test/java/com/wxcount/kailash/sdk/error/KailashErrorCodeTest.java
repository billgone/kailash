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

class KailashErrorCodeTest {

  @Test
  void invalidArgument_codeAndHttpStatus() {
    assertEquals("KAILASH-4001", KailashErrorCode.INVALID_ARGUMENT.code());
    assertEquals(400, KailashErrorCode.INVALID_ARGUMENT.httpStatus());
    assertEquals("kailash.invalid_argument", KailashErrorCode.INVALID_ARGUMENT.messageKey());
  }

  @Test
  void tenantNotFound_codeAndHttpStatus() {
    assertEquals("KAILASH-4002", KailashErrorCode.TENANT_NOT_FOUND.code());
    assertEquals(404, KailashErrorCode.TENANT_NOT_FOUND.httpStatus());
    assertEquals("kailash.tenant.not_found", KailashErrorCode.TENANT_NOT_FOUND.messageKey());
  }

  @Test
  void tenantAlreadyExists_codeAndHttpStatus() {
    assertEquals("KAILASH-4005", KailashErrorCode.TENANT_ALREADY_EXISTS.code());
    assertEquals(409, KailashErrorCode.TENANT_ALREADY_EXISTS.httpStatus());
    assertEquals(
        "kailash.tenant.already_exists", KailashErrorCode.TENANT_ALREADY_EXISTS.messageKey());
  }

  @Test
  void serviceUnavailable_codeAndHttpStatus() {
    assertEquals("KAILASH-4003", KailashErrorCode.SERVICE_UNAVAILABLE.code());
    assertEquals(503, KailashErrorCode.SERVICE_UNAVAILABLE.httpStatus());
    assertEquals("kailash.service_unavailable", KailashErrorCode.SERVICE_UNAVAILABLE.messageKey());
  }

  @Test
  void internalError_codeAndHttpStatus() {
    assertEquals("KAILASH-4004", KailashErrorCode.INTERNAL_ERROR.code());
    assertEquals(500, KailashErrorCode.INTERNAL_ERROR.httpStatus());
    assertEquals("kailash.internal_error", KailashErrorCode.INTERNAL_ERROR.messageKey());
  }

  @Test
  void allCodes_unique() {
    Set<String> codes = new HashSet<>();
    for (KailashErrorCode c : KailashErrorCode.values()) {
      assertTrue(codes.add(c.code()), "duplicate code: " + c.code());
    }
    assertEquals(KailashErrorCode.values().length, codes.size());
  }

  @Test
  void allMessageKeys_unique() {
    Set<String> keys = new HashSet<>();
    for (KailashErrorCode c : KailashErrorCode.values()) {
      assertTrue(keys.add(c.messageKey()), "duplicate messageKey: " + c.messageKey());
    }
  }

  @Test
  void modulePrefix_isKailash() {
    for (KailashErrorCode c : KailashErrorCode.values()) {
      assertEquals("KAILASH", c.modulePrefix());
    }
  }

  @Test
  void allCodesRegisteredViaStaticBlock() {
    KailashErrorCode.values();
    for (KailashErrorCode c : KailashErrorCode.values()) {
      assertTrue(ErrorCodeRegistry.isRegistered(c.code()), c.code() + " must be registered");
    }
  }
}
