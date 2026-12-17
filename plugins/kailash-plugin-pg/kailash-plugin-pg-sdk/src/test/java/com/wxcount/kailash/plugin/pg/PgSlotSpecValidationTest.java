/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.pg;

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

class PgSlotSpecValidationTest {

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

  @Test
  void pgSlotSpec_nullSchemaSuffix_violatesNotBlank() {
    PgSlotSpec spec = new PgSlotSpec(null, null, null);
    spec.setCallerApp("kailash-it");
    spec.setTimeoutSeconds(600);
    spec.setCallerRun("PgSlotSpecValidationTest-" + System.currentTimeMillis());
    Set<ConstraintViolation<PgSlotSpec>> violations = validator.validate(spec);
    assertEquals(1, violations.size());
    assertEquals("schemaSuffix", violations.iterator().next().getPropertyPath().toString());
  }

  @Test
  void pgSlotSpec_nestedSeedCascadesValidation() {

    PgSlotSpec spec = new PgSlotSpec("s1", new PgSeedSpec(null), null);
    spec.setCallerApp("kailash-it");
    spec.setTimeoutSeconds(600);
    spec.setCallerRun("PgSlotSpecValidationTest-" + System.currentTimeMillis());
    Set<ConstraintViolation<PgSlotSpec>> violations = validator.validate(spec);
    assertTrue(violations.isEmpty(), "valid spec must produce 0 violations, got " + violations);
  }
}
