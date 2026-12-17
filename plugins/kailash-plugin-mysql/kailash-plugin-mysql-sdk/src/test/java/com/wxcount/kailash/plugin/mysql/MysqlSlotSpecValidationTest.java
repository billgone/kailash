/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.mysql;

import jakarta.validation.Validation;
import jakarta.validation.Validator;
import jakarta.validation.ValidatorFactory;
import java.util.Set;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertTrue;

class MysqlSlotSpecValidationTest {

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
  void mysqlSlotSpec_nullDatabaseName_noViolations() {
    MysqlSlotSpec spec = new MysqlSlotSpec(null, null, null);
    spec.setCallerApp("kailash-it");
    spec.setTimeoutSeconds(600);
    spec.setCallerRun("MysqlSlotSpecValidationTest-" + System.currentTimeMillis());
    Set<jakarta.validation.ConstraintViolation<MysqlSlotSpec>> violations =
        validator.validate(spec);
    assertTrue(violations.isEmpty(), "null databaseName must be valid, got " + violations);
  }

  @Test
  void mysqlSlotSpec_emptyDatabaseName_noViolations() {
    MysqlSlotSpec spec = new MysqlSlotSpec("", null, null);
    spec.setCallerApp("kailash-it");
    spec.setTimeoutSeconds(600);
    spec.setCallerRun("MysqlSlotSpecValidationTest-" + System.currentTimeMillis());
    Set<jakarta.validation.ConstraintViolation<MysqlSlotSpec>> violations =
        validator.validate(spec);
    assertTrue(violations.isEmpty(), "empty databaseName must be valid, got " + violations);
  }

  @Test
  void mysqlSlotSpec_nestedSeedCascadesValidation() {

    MysqlSlotSpec spec = new MysqlSlotSpec("it_x", new MysqlSeedSpec(null), null);
    spec.setCallerApp("kailash-it");
    spec.setTimeoutSeconds(600);
    spec.setCallerRun("MysqlSlotSpecValidationTest-" + System.currentTimeMillis());
    Set<jakarta.validation.ConstraintViolation<MysqlSlotSpec>> violations =
        validator.validate(spec);
    assertTrue(violations.isEmpty(), "valid spec must produce 0 violations, got " + violations);
  }
}
