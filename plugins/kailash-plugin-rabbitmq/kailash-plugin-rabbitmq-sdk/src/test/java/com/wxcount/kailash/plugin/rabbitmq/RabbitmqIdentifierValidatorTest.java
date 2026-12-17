/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.rabbitmq;

import com.wxcount.common.exception.BadRequestException;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class RabbitmqIdentifierValidatorTest {

  @Test
  void validateSuffix_validForms_accepted() {
    assertThat(RabbitmqIdentifierValidator.validateSuffix("it_shared", "vhostName"))
        .isEqualTo("it_shared");
    assertThat(RabbitmqIdentifierValidator.validateSuffix("a", "vhostName")).isEqualTo("a");
    assertThat(RabbitmqIdentifierValidator.validateSuffix("e2e-rabbit_x1", "vhostName"))
        .isEqualTo("e2e-rabbit_x1");
  }

  @Test
  void validateSuffix_invalidForms_rejected() {
    assertThatThrownBy(() -> RabbitmqIdentifierValidator.validateSuffix(null, "vhostName"))
        .isInstanceOf(BadRequestException.class);
    assertThatThrownBy(() -> RabbitmqIdentifierValidator.validateSuffix("", "vhostName"))
        .isInstanceOf(BadRequestException.class);
    assertThatThrownBy(() -> RabbitmqIdentifierValidator.validateSuffix("1abc", "vhostName"))
        .isInstanceOf(BadRequestException.class);
    assertThatThrownBy(() -> RabbitmqIdentifierValidator.validateSuffix("UPPER", "vhostName"))
        .isInstanceOf(BadRequestException.class);
    assertThatThrownBy(() -> RabbitmqIdentifierValidator.validateSuffix("a b", "vhostName"))
        .isInstanceOf(BadRequestException.class);
    assertThatThrownBy(() -> RabbitmqIdentifierValidator.validateSuffix("a;b", "vhostName"))
        .isInstanceOf(BadRequestException.class);
    assertThatThrownBy(() -> RabbitmqIdentifierValidator.validateSuffix("a/b", "vhostName"))
        .isInstanceOf(BadRequestException.class);

    assertThatThrownBy(
            () -> RabbitmqIdentifierValidator.validateSuffix("a".repeat(52), "vhostName"))
        .isInstanceOf(BadRequestException.class);
  }

  @Test
  void validateSuffix_threePartMessage() {
    assertThatThrownBy(() -> RabbitmqIdentifierValidator.validateSuffix("a/b", "vhostName"))
        .isInstanceOf(BadRequestException.class)
        .hasMessage(
            "vhostName 'a/b' is invalid: rabbitmq vhost suffix must match"
                + " ^[a-z][a-z0-9_-]{0,50}$ (lowercase first, then lowercase/digits/_/-, <= 51);"
                + " use lowercase/digits/_/-");
    assertThatThrownBy(() -> RabbitmqIdentifierValidator.validateSuffix(null, "vhostName"))
        .isInstanceOf(BadRequestException.class)
        .hasMessage("vhostName must not be blank");
  }

  @Test
  void validateIdentifier_validAndInvalid() {
    assertThat(RabbitmqIdentifierValidator.validateIdentifier("kg-aaaabbbb-it_x", "resourceName"))
        .isEqualTo("kg-aaaabbbb-it_x");
    assertThatThrownBy(() -> RabbitmqIdentifierValidator.validateIdentifier(null, "resourceName"))
        .isInstanceOf(BadRequestException.class);
    assertThatThrownBy(() -> RabbitmqIdentifierValidator.validateIdentifier("kg/x", "resourceName"))
        .isInstanceOf(BadRequestException.class);

    assertThatThrownBy(
            () -> RabbitmqIdentifierValidator.validateIdentifier("a".repeat(64), "resourceName"))
        .isInstanceOf(BadRequestException.class);
  }
}
