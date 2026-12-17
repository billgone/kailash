/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.sdk.dto;

import jakarta.validation.ConstraintViolation;
import jakarta.validation.Validation;
import jakarta.validation.Validator;
import jakarta.validation.ValidatorFactory;
import java.util.Set;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SlotSpecCallerValidationTest {

  private static ValidatorFactory factory;
  private static Validator validator;

  @BeforeAll
  static void setUp() {
    factory = Validation.buildDefaultValidatorFactory();
    validator = factory.getValidator();
  }

  @AfterAll
  static void tearDown() {
    if (factory != null) {
      factory.close();
    }
  }

  static final class TestSpec extends SlotSpec {
    @Override
    public String category() {
      return "test";
    }

    @Override
    public String resourceName(String slotId) {
      return "test-" + slotId;
    }
  }

  private static Set<ConstraintViolation<TestSpec>> validate(String callerApp, String callerRun) {
    TestSpec spec = new TestSpec();
    spec.setTimeoutSeconds(600);
    spec.setCallerApp(callerApp);
    spec.setCallerRun(callerRun);
    return validator.validate(spec);
  }

  @Test
  void callerMissing_rejected() {
    Set<ConstraintViolation<TestSpec>> violations = validate("qc-e2e", null);
    assertEquals(1, violations.size());
    assertEquals("callerRun", violations.iterator().next().getPropertyPath().toString());
  }

  @Test
  void callerBlank_rejected() {
    Set<ConstraintViolation<TestSpec>> violations = validate(" ", "run-1");
    assertEquals(1, violations.size());
    assertEquals("callerApp", violations.iterator().next().getPropertyPath().toString());
  }

  @Test
  void callerTooLong_rejected() {
    Set<ConstraintViolation<TestSpec>> violations = validate("x".repeat(65), "run-1");
    assertEquals(1, violations.size());
    assertEquals("callerApp", violations.iterator().next().getPropertyPath().toString());
  }

  @Test
  void callerPresent_valid() {
    Set<ConstraintViolation<TestSpec>> violations = validate("qc-e2e", "20260905-123");
    assertTrue(violations.isEmpty());
  }

  @Test
  void timeoutMissing_rejected() {
    TestSpec spec = new TestSpec();
    spec.setCallerApp("qc-e2e");
    spec.setCallerRun("run-1");
    Set<ConstraintViolation<TestSpec>> violations = validator.validate(spec);
    assertEquals(1, violations.size());
    assertEquals("timeoutSeconds", violations.iterator().next().getPropertyPath().toString());
  }
}
