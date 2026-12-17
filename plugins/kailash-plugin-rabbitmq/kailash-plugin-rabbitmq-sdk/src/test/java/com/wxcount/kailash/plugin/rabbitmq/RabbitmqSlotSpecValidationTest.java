/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.rabbitmq;

import jakarta.validation.Validation;
import jakarta.validation.Validator;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class RabbitmqSlotSpecValidationTest {

  private final Validator validator = Validation.buildDefaultValidatorFactory().getValidator();

  @Test
  void blankExchangeName_violation() {
    RabbitmqSeedSpec seed =
        new RabbitmqSeedSpec(
            List.of(new RabbitmqSeedSpec.ExchangeDecl("", "topic", true, Map.of())), null, null);
    RabbitmqSlotSpec spec = new RabbitmqSlotSpec(null, seed);
    spec.setCallerApp("kailash-it");
    spec.setTimeoutSeconds(600);
    spec.setCallerRun("RabbitmqSlotSpecValidationTest");

    assertThat(validator.validate(spec)).isNotEmpty();
  }

  @Test
  void blankBindingSource_violation() {
    RabbitmqSeedSpec seed =
        new RabbitmqSeedSpec(
            null, null, List.of(new RabbitmqSeedSpec.BindingDecl("", "q", "rk", Map.of())));
    RabbitmqSlotSpec spec = new RabbitmqSlotSpec(null, seed);
    spec.setCallerApp("kailash-it");
    spec.setTimeoutSeconds(600);
    spec.setCallerRun("RabbitmqSlotSpecValidationTest");

    assertThat(validator.validate(spec)).isNotEmpty();
  }

  @Test
  void validSeed_noViolation() {
    RabbitmqSeedSpec seed =
        new RabbitmqSeedSpec(
            List.of(new RabbitmqSeedSpec.ExchangeDecl("ex", "topic", true, Map.of())),
            List.of(new RabbitmqSeedSpec.QueueDecl("q", true, false, false, Map.of())),
            List.of(new RabbitmqSeedSpec.BindingDecl("ex", "q", "k.#", Map.of())));
    RabbitmqSlotSpec spec = new RabbitmqSlotSpec("it_ok", seed);
    spec.setCallerApp("kailash-it");
    spec.setTimeoutSeconds(600);
    spec.setCallerRun("RabbitmqSlotSpecValidationTest");

    assertThat(validator.validate(spec)).isEmpty();
  }

  @Test
  void emptySeed_noViolation() {
    RabbitmqSlotSpec spec = new RabbitmqSlotSpec(null, null);
    spec.setCallerApp("kailash-it");
    spec.setTimeoutSeconds(600);
    spec.setCallerRun("RabbitmqSlotSpecValidationTest");

    assertThat(validator.validate(spec)).isEmpty();
  }
}
