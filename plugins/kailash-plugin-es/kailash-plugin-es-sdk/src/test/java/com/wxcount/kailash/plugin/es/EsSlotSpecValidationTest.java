/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.es;

import com.wxcount.kailash.sdk.dto.AcquireRequest;
import jakarta.validation.ConstraintViolation;
import jakarta.validation.Validation;
import jakarta.validation.Validator;
import jakarta.validation.ValidatorFactory;
import java.util.Set;
import java.util.stream.Collectors;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.ObjectMapper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertTrue;

class EsSlotSpecValidationTest {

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
  void indexSuffixNull_isValid() {
    EsSlotSpec spec = new EsSlotSpec(null, null, null);
    spec.setCallerApp("kailash-it");
    spec.setTimeoutSeconds(600);
    spec.setCallerRun("EsSlotSpecValidationTest-" + System.currentTimeMillis());
    Set<ConstraintViolation<EsSlotSpec>> violations = validator.validate(spec);
    assertThat(violations).isEmpty();
  }

  @Test
  void esSlotSpec_blankIndexSuffix_passesBeanValidation() {
    EsSlotSpec spec = new EsSlotSpec("   ", null, null);
    spec.setCallerApp("kailash-it");
    spec.setTimeoutSeconds(600);
    spec.setCallerRun("EsSlotSpecValidationTest-" + System.currentTimeMillis());
    Set<ConstraintViolation<EsSlotSpec>> violations = validator.validate(spec);
    assertTrue(
        violations.isEmpty(), "blank indexSuffix must produce 0 violations, got " + violations);
  }

  @Test
  void esSlotSpec_nullIndexConfig_isAllowed() {

    EsSlotSpec spec = new EsSlotSpec("idx", null, null);
    spec.setCallerApp("kailash-it");
    spec.setTimeoutSeconds(600);
    spec.setCallerRun("EsSlotSpecValidationTest-" + System.currentTimeMillis());
    Set<ConstraintViolation<EsSlotSpec>> violations = validator.validate(spec);
    assertTrue(
        violations.isEmpty(), "null indexConfig must produce 0 violations, got " + violations);
  }

  @Test
  void acquireRequest_nestedValidSpecCascadesToEsSlotSpec() {

    AcquireRequest req =
        new AcquireRequest(new EsSlotSpec(null, new ObjectMapper().createObjectNode(), null));
    Set<ConstraintViolation<AcquireRequest>> violations = validator.validate(req);
    Set<String> paths =
        violations.stream().map(v -> v.getPropertyPath().toString()).collect(Collectors.toSet());
    assertTrue(
        paths.contains("spec.callerApp"),
        "expected violation on spec.callerApp, got paths=" + paths);
  }
}
