/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.pg;

import com.wxcount.common.exception.BadRequestException;
import com.wxcount.kailash.sdk.error.SlotErrorCode;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PgIdentifierValidatorTest {

  @Test
  void validate_simpleName_passes() {
    assertThatCode(() -> PgIdentifierValidator.validate("tenant_demo", "schemaSuffix"))
        .doesNotThrowAnyException();
  }

  @Test
  void validate_singleLetterUnderscore_passes() {
    assertThatCode(() -> PgIdentifierValidator.validate("a", "schemaSuffix"))
        .doesNotThrowAnyException();
  }

  @Test
  void validate_startsWithUnderscore_passes() {
    assertThatCode(() -> PgIdentifierValidator.validate("_abc", "schemaSuffix"))
        .doesNotThrowAnyException();
  }

  @Test
  void validate_uppercaseAndDigits_passes() {
    assertThatCode(() -> PgIdentifierValidator.validate("Tenant_Demo_123", "schemaSuffix"))
        .doesNotThrowAnyException();
  }

  @Test
  void validate_at63CharsBoundary_passes() {

    String name63 = "a".repeat(63);
    assertThatCode(() -> PgIdentifierValidator.validate(name63, "schemaSuffix"))
        .doesNotThrowAnyException();
  }

  @Test
  void validate_at64CharsOverflow_rejects() {

    String name64 = "a".repeat(64);
    assertThatThrownBy(() -> PgIdentifierValidator.validate(name64, "schemaSuffix"))
        .isInstanceOf(BadRequestException.class)
        .extracting("errorCode")
        .isEqualTo(SlotErrorCode.SPEC_FIELD_INVALID);
  }

  @Test
  void validate_sqlInjection_rejects() {

    assertThatThrownBy(() -> PgIdentifierValidator.validate("' OR 1=1", "schemaSuffix"))
        .isInstanceOf(BadRequestException.class)
        .extracting("errorCode")
        .isEqualTo(SlotErrorCode.SPEC_FIELD_INVALID);
  }

  @Test
  void validate_multiStatementSeparator_rejects() {

    assertThatThrownBy(() -> PgIdentifierValidator.validate("a;b", "schemaSuffix"))
        .isInstanceOf(BadRequestException.class)
        .extracting("errorCode")
        .isEqualTo(SlotErrorCode.SPEC_FIELD_INVALID);
  }

  @Test
  void validate_emptyString_rejectsWithBlankMessage() {
    assertThatThrownBy(() -> PgIdentifierValidator.validate("", "schemaSuffix"))
        .isInstanceOf(BadRequestException.class)
        .hasMessage("schemaSuffix must not be blank")
        .extracting("errorCode")
        .isEqualTo(SlotErrorCode.SPEC_FIELD_INVALID);
  }

  @Test
  void validate_null_rejectsWithBlankMessage() {
    assertThatThrownBy(() -> PgIdentifierValidator.validate(null, "schemaSuffix"))
        .isInstanceOf(BadRequestException.class)
        .hasMessage("schemaSuffix must not be blank")
        .extracting("errorCode")
        .isEqualTo(SlotErrorCode.SPEC_FIELD_INVALID);
  }

  @Test
  void validate_startsWithDigit_rejects() {

    assertThatThrownBy(() -> PgIdentifierValidator.validate("1abc", "schemaSuffix"))
        .isInstanceOf(BadRequestException.class)
        .extracting("errorCode")
        .isEqualTo(SlotErrorCode.SPEC_FIELD_INVALID);
  }

  @Test
  void validate_containsHyphen_rejectsWithThreePartMessage() {

    assertThatThrownBy(() -> PgIdentifierValidator.validate("relay-cp-it", "schemaSuffix"))
        .isInstanceOf(BadRequestException.class)
        .hasMessage(
            "schemaSuffix 'relay-cp-it' is invalid: PG unquoted identifiers must match"
                + " ^[a-zA-Z_][a-zA-Z0-9_]{0,62}$; use underscores")
        .extracting("errorCode")
        .isEqualTo(SlotErrorCode.SPEC_FIELD_INVALID);
  }

  @Test
  void validate_fieldNameFlowsIntoMessage() {

    assertThatThrownBy(() -> PgIdentifierValidator.validate("tenant-demo", "suffix"))
        .isInstanceOf(BadRequestException.class)
        .hasMessageContaining("suffix 'tenant-demo' is invalid:");
  }
}
