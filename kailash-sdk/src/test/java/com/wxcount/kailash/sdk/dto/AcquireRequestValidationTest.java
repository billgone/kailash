/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.sdk.dto;

import jakarta.validation.Validation;
import jakarta.validation.Validator;
import jakarta.validation.ValidatorFactory;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class AcquireRequestValidationTest {

  private static ValidatorFactory factory;
  private static Validator validator;

  @BeforeAll
  static void setUp() {
    factory = Validation.buildDefaultValidatorFactory();
    validator = factory.getValidator();
  }

  @AfterAll
  static void tearDown() {
    factory.close();
  }

  private static int keyViolations(String key) {
    return (int)
        validator.validate(new AcquireRequest(null, null, null, null, key)).stream()
            .filter(v -> "idempotencyKey".equals(v.getPropertyPath().toString()))
            .count();
  }

  private static int clientIdViolations(String clientId) {
    return (int)
        validator.validate(new AcquireRequest(null, null, null, clientId, null)).stream()
            .filter(v -> "clientId".equals(v.getPropertyPath().toString()))
            .count();
  }

  @Test
  @DisplayName("idempotencyKey：null 过（可选）、空串拒、1/128 过、129 拒")
  void idempotencyKeyBounds() {
    assertEquals(0, keyViolations(null), "null = 未带键，必须放行");
    assertEquals(1, keyViolations(""), "空串会撞成同一个键，必须拒");
    assertEquals(0, keyViolations("k"), "1 字符 = 下边界，放行");
    assertEquals(0, keyViolations("k".repeat(128)), "128 字符 = 上边界，放行");
    assertEquals(1, keyViolations("k".repeat(129)), "129 字符拒");
  }

  @Test
  @DisplayName("idempotencyKey：控制字符与非 ASCII 拒（ASCII 可打印集）")
  void idempotencyKeyCharset() {
    assertEquals(1, keyViolations("bad\u0007key"), "控制字符拒");
    assertEquals(1, keyViolations("café"), "非 ASCII（é）拒");
    assertEquals(0, keyViolations("run-2026:pg-main~._-"), "ASCII 可打印全放行");
  }

  @Test
  @DisplayName("clientId：字符集同收紧（空串仍放行——无下限），超长拒")
  void clientIdCharsetTightened() {
    assertEquals(0, clientIdViolations(null));
    assertEquals(0, clientIdViolations(""), "clientId 维持无下限（本次只收紧字符集）");
    assertEquals(1, clientIdViolations("bad\u0007id"), "控制字符拒");
    assertEquals(1, clientIdViolations("café"), "非 ASCII 拒");
    assertEquals(1, clientIdViolations("c".repeat(129)), "超长拒");
  }
}
