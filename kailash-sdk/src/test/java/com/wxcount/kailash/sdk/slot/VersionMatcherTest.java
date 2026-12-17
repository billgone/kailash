/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.sdk.slot;

import com.wxcount.common.exception.BadRequestException;
import java.util.Arrays;
import java.util.List;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class VersionMatcherTest {

  @Test
  void exactMatchOnlyMatchesExact() {
    assertThat(VersionMatcher.matches(List.of("8"), "8")).isTrue();
    assertThat(VersionMatcher.matches(List.of("8"), "8.0")).isFalse();
    assertThat(VersionMatcher.matches(List.of("8"), "7")).isFalse();
  }

  @Test
  void wildcardMatchesDottedPrefixNotBare() {
    assertThat(VersionMatcher.matches(List.of("8.*"), "8.0")).isTrue();
    assertThat(VersionMatcher.matches(List.of("8.*"), "8.4.7")).isTrue();
    assertThat(VersionMatcher.matches(List.of("8.*"), "8")).isFalse();
  }

  @Test
  void nullVersionAlwaysMatches() {
    assertThat(VersionMatcher.matches(List.of("8.*", "9.*"), null)).isTrue();
  }

  @Test
  void multiPatternAnyMatchWins() {
    assertThat(VersionMatcher.matches(List.of("8.*", "9.*"), "9.1")).isTrue();
    assertThat(VersionMatcher.matches(List.of("8.*", "9.*"), "5.7")).isFalse();
  }

  @Test
  void blankPatternRejected() {
    assertThatThrownBy(() -> VersionMatcher.matches(List.of("  "), "8"))
        .isInstanceOf(BadRequestException.class);

    assertThatThrownBy(() -> VersionMatcher.matches(Arrays.asList((String) null), "8"))
        .isInstanceOf(BadRequestException.class);
  }
}
