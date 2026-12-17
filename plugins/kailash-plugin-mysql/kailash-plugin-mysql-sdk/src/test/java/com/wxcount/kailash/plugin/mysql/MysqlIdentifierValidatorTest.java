/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.mysql;

import com.wxcount.common.exception.BadRequestException;
import com.wxcount.kailash.sdk.error.SlotErrorCode;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class MysqlIdentifierValidatorTest {

  @Test
  void validateSuffix_typicalSuffix_passes() {
    assertThatCode(() -> MysqlIdentifierValidator.validateSuffix("it_shared", "databaseName"))
        .doesNotThrowAnyException();
  }

  @Test
  void validateSuffix_hyphenInside_passes() {
    assertThatCode(() -> MysqlIdentifierValidator.validateSuffix("it-shared", "databaseName"))
        .doesNotThrowAnyException();
  }

  @Test
  void validateSuffix_singleLetter_passes() {
    assertThatCode(() -> MysqlIdentifierValidator.validateSuffix("a", "databaseName"))
        .doesNotThrowAnyException();
  }

  @Test
  void validateSuffix_at51CharsBoundary_passes() {
    String suffix51 = "a".repeat(51);
    assertThatCode(() -> MysqlIdentifierValidator.validateSuffix(suffix51, "databaseName"))
        .doesNotThrowAnyException();
  }

  @Test
  void validateSuffix_at52CharsOverflow_rejects() {
    String suffix52 = "a".repeat(52);
    assertThatThrownBy(() -> MysqlIdentifierValidator.validateSuffix(suffix52, "databaseName"))
        .isInstanceOf(BadRequestException.class)
        .extracting("errorCode")
        .isEqualTo(SlotErrorCode.SPEC_FIELD_INVALID);
  }

  @Test
  void validateSuffix_uppercase_rejects() {
    assertThatThrownBy(() -> MysqlIdentifierValidator.validateSuffix("X-y", "databaseName"))
        .isInstanceOf(BadRequestException.class)
        .extracting("errorCode")
        .isEqualTo(SlotErrorCode.SPEC_FIELD_INVALID);
  }

  @Test
  void validateSuffix_startsWithHyphen_rejects() {
    assertThatThrownBy(() -> MysqlIdentifierValidator.validateSuffix("-x", "databaseName"))
        .isInstanceOf(BadRequestException.class)
        .extracting("errorCode")
        .isEqualTo(SlotErrorCode.SPEC_FIELD_INVALID);
  }

  @Test
  void validateSuffix_startsWithDigit_rejects() {
    assertThatThrownBy(() -> MysqlIdentifierValidator.validateSuffix("1abc", "databaseName"))
        .isInstanceOf(BadRequestException.class)
        .extracting("errorCode")
        .isEqualTo(SlotErrorCode.SPEC_FIELD_INVALID);
  }

  @Test
  void validateSuffix_sqlInjection_rejects() {
    assertThatThrownBy(() -> MysqlIdentifierValidator.validateSuffix("' OR 1=1", "databaseName"))
        .isInstanceOf(BadRequestException.class)
        .extracting("errorCode")
        .isEqualTo(SlotErrorCode.SPEC_FIELD_INVALID);
  }

  @Test
  void validateSuffix_multiStatementSeparator_rejects() {
    assertThatThrownBy(() -> MysqlIdentifierValidator.validateSuffix("a;b", "databaseName"))
        .isInstanceOf(BadRequestException.class)
        .extracting("errorCode")
        .isEqualTo(SlotErrorCode.SPEC_FIELD_INVALID);
  }

  @Test
  void validateSuffix_emptyString_rejects() {
    assertThatThrownBy(() -> MysqlIdentifierValidator.validateSuffix("", "databaseName"))
        .isInstanceOf(BadRequestException.class)
        .extracting("errorCode")
        .isEqualTo(SlotErrorCode.SPEC_FIELD_INVALID);
  }

  @Test
  void validateSuffix_null_rejects() {
    assertThatThrownBy(() -> MysqlIdentifierValidator.validateSuffix(null, "databaseName"))
        .isInstanceOf(BadRequestException.class)
        .extracting("errorCode")
        .isEqualTo(SlotErrorCode.SPEC_FIELD_INVALID);
  }

  @Test
  void validateIdentifier_fullNameWithPrefix_passes() {
    assertThatCode(
            () -> MysqlIdentifierValidator.validateIdentifier("kg-abc12345-it_x", "resourceName"))
        .doesNotThrowAnyException();
  }

  @Test
  void validateIdentifier_at63CharsBoundary_passes() {
    String name63 = "a".repeat(63);
    assertThatCode(() -> MysqlIdentifierValidator.validateIdentifier(name63, "resourceName"))
        .doesNotThrowAnyException();
  }

  @Test
  void validateIdentifier_at64CharsOverflow_rejects() {
    String name64 = "a".repeat(64);
    assertThatThrownBy(() -> MysqlIdentifierValidator.validateIdentifier(name64, "resourceName"))
        .isInstanceOf(BadRequestException.class)
        .extracting("errorCode")
        .isEqualTo(SlotErrorCode.SPEC_FIELD_INVALID);
  }

  @Test
  void validateIdentifier_uppercase_rejects() {
    assertThatThrownBy(
            () -> MysqlIdentifierValidator.validateIdentifier("Tenant_Demo", "resourceName"))
        .isInstanceOf(BadRequestException.class)
        .extracting("errorCode")
        .isEqualTo(SlotErrorCode.SPEC_FIELD_INVALID);
  }

  @Test
  void validateIdentifier_sqlInjection_rejects() {
    assertThatThrownBy(
            () -> MysqlIdentifierValidator.validateIdentifier("' OR 1=1", "resourceName"))
        .isInstanceOf(BadRequestException.class)
        .extracting("errorCode")
        .isEqualTo(SlotErrorCode.SPEC_FIELD_INVALID);
  }

  @Test
  void validateIdentifier_emptyString_rejects() {
    assertThatThrownBy(() -> MysqlIdentifierValidator.validateIdentifier("", "resourceName"))
        .isInstanceOf(BadRequestException.class)
        .extracting("errorCode")
        .isEqualTo(SlotErrorCode.SPEC_FIELD_INVALID);
  }

  @Test
  void validateIdentifier_null_rejects() {
    assertThatThrownBy(() -> MysqlIdentifierValidator.validateIdentifier(null, "resourceName"))
        .isInstanceOf(BadRequestException.class)
        .extracting("errorCode")
        .isEqualTo(SlotErrorCode.SPEC_FIELD_INVALID);
  }

  @Test
  void validateSuffix_threePartMessage() {
    assertThatThrownBy(() -> MysqlIdentifierValidator.validateSuffix("My-DB", "databaseName"))
        .isInstanceOf(BadRequestException.class)
        .hasMessage(
            "databaseName 'My-DB' is invalid: mysql database suffix must match"
                + " ^[a-z][a-z0-9_-]{0,50}$ (lowercase first, then lowercase/digits/_/-, <= 51);"
                + " use lowercase/digits/_/-");
    assertThatThrownBy(() -> MysqlIdentifierValidator.validateSuffix(null, "databaseName"))
        .isInstanceOf(BadRequestException.class)
        .hasMessage("databaseName must not be blank");
  }

  @Test
  void isValidSnapshotIdentifier_onlyRejectsBacktickNulAndOverLength() {
    assertThat(MysqlIdentifierValidator.isValidSnapshotIdentifier("users")).isTrue();
    assertThat(MysqlIdentifierValidator.isValidSnapshotIdentifier("Users")).isTrue();
    assertThat(MysqlIdentifierValidator.isValidSnapshotIdentifier("my table")).isTrue();
    assertThat(MysqlIdentifierValidator.isValidSnapshotIdentifier("a".repeat(64))).isTrue();
    assertThat(MysqlIdentifierValidator.isValidSnapshotIdentifier("a".repeat(65))).isFalse();
    assertThat(MysqlIdentifierValidator.isValidSnapshotIdentifier("a`b")).isFalse();
    assertThat(MysqlIdentifierValidator.isValidSnapshotIdentifier("t` CROSS JOIN mysql.user AS `x"))
        .isFalse();
    assertThat(MysqlIdentifierValidator.isValidSnapshotIdentifier(null)).isFalse();
    assertThat(MysqlIdentifierValidator.isValidSnapshotIdentifier("a\0b")).isFalse();
  }
}
