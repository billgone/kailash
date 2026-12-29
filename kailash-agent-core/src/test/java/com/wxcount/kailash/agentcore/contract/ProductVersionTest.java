/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.agentcore.contract;

import com.wxcount.common.error.SystemErrorCode;
import com.wxcount.common.exception.InternalErrorException;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ProductVersionTest {

  @Test
  void parsesThreeSegmentVersion() {
    ProductVersion version = ProductVersion.parse("0.11.7");

    assertThat(version).isEqualTo(new ProductVersion(0, 11, 7));
    assertThat(version.hashCode()).isEqualTo(new ProductVersion(0, 11, 7).hashCode());
    assertThat(version.toString()).isEqualTo("0.11.7");
    assertThat(version).isNotEqualTo(new ProductVersion(0, 11, 8));
  }

  @ParameterizedTest
  @NullAndEmptySource
  @ValueSource(
      strings = {
        "1.2",
        "1.2.3.4",
        "011.1.2",
        " 1.2.3",
        "1.2.3 ",
        "+1.2.3",
        "-1.2.3",
        "v1.2.3",
        "1.2.3-rc1",
        "1234567890.0.0"
      })
  void rejectsMalformedVersions(String text) {
    assertThatThrownBy(() -> ProductVersion.parse(text))
        .isInstanceOf(InternalErrorException.class)
        .hasMessageContaining(String.valueOf(text))
        .hasMessageContaining("major.minor.patch")
        .satisfies(
            error ->
                assertThat(((InternalErrorException) error).getErrorCode())
                    .isEqualTo(SystemErrorCode.CONFIGURATION_ERROR));
  }

  @Test
  void comparesNumerically() {
    assertThat(ProductVersion.parse("0.9.9").compareTo(ProductVersion.parse("0.10.0")))
        .isNegative();
    assertThat(ProductVersion.parse("0.11.5").compareTo(ProductVersion.parse("0.11.5"))).isZero();
    assertThat(ProductVersion.parse("0.11.6").compareTo(ProductVersion.parse("0.11.5")))
        .isPositive();
    assertThat(ProductVersion.parse("1.0.0").compareTo(ProductVersion.parse("0.999.999")))
        .isPositive();
    assertThat(ProductVersion.parse("0.11.6").isNewerThan(ProductVersion.parse("0.11.5"))).isTrue();
    assertThat(ProductVersion.parse("0.11.5").isNewerThan(ProductVersion.parse("0.11.5")))
        .isFalse();
  }

  @ParameterizedTest
  @MethodSource("wireFormatBoundaries")
  void wiresPatternMatchesTheParser(String text) {
    assertThat(text).matches(ProductVersion.WIRE_PATTERN);
    assertThat(ProductVersion.parse(text).toString()).isEqualTo(text);
  }

  @ParameterizedTest
  @MethodSource("negativeConstructorSegments")
  void rejectsNegativeConstructorSegments(int major, int minor, int patch) {
    assertThatThrownBy(() -> new ProductVersion(major, minor, patch))
        .isInstanceOf(InternalErrorException.class)
        .hasMessageContaining("non-negative")
        .satisfies(
            error ->
                assertThat(((InternalErrorException) error).getErrorCode())
                    .isEqualTo(SystemErrorCode.ILLEGAL_STATE));
  }

  private static Stream<Arguments> wireFormatBoundaries() {
    return Stream.of(
        Arguments.of("0.0.0"),
        Arguments.of("9.9.9"),
        Arguments.of("10.99.999"),
        Arguments.of("999999999.999999999.999999999"));
  }

  private static Stream<Arguments> negativeConstructorSegments() {
    return Stream.of(Arguments.of(-1, 0, 0), Arguments.of(0, -1, 0), Arguments.of(0, 0, -1));
  }
}
