/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.minio;

import com.wxcount.common.exception.BadRequestException;
import com.wxcount.kailash.sdk.error.SlotErrorCode;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class MinioBucketSuffixValidatorTest {

  @Test
  void validSuffixes_pass() {
    assertThat(MinioBucketSuffixValidator.validate("main", "bucket")).isEqualTo("main");
    assertThat(MinioBucketSuffixValidator.validate("tenant-e2e-kb", "bucket"))
        .isEqualTo("tenant-e2e-kb");
    assertThat(MinioBucketSuffixValidator.validate("a", "bucket")).isEqualTo("a");
    assertThat(MinioBucketSuffixValidator.validate("a1-b2", "bucket")).isEqualTo("a1-b2");
  }

  @Test
  void illegalSuffix_threePartMessage() {
    assertThatThrownBy(() -> MinioBucketSuffixValidator.validate("Tenant_kb", "bucket"))
        .isInstanceOf(BadRequestException.class)
        .hasMessageContaining("bucket 'Tenant_kb' is invalid:")
        .hasMessageContaining("use lowercase/digits/hyphens")
        .extracting("errorCode")
        .isEqualTo(SlotErrorCode.SPEC_FIELD_INVALID);
    assertThatThrownBy(() -> MinioBucketSuffixValidator.validate(null, "bucket"))
        .isInstanceOf(BadRequestException.class)
        .hasMessage("bucket must not be blank");
  }

  @Test
  void invalidSuffixes_failFast() {
    assertThatThrownBy(() -> MinioBucketSuffixValidator.validate("Tenant_kb", "bucket"))
        .isInstanceOf(BadRequestException.class);
    assertThatThrownBy(() -> MinioBucketSuffixValidator.validate("-ab", "bucket"))
        .isInstanceOf(BadRequestException.class);
    assertThatThrownBy(() -> MinioBucketSuffixValidator.validate("ab-", "bucket"))
        .isInstanceOf(BadRequestException.class);
    assertThatThrownBy(() -> MinioBucketSuffixValidator.validate("", "bucket"))
        .isInstanceOf(BadRequestException.class);
    assertThatThrownBy(() -> MinioBucketSuffixValidator.validate(null, "bucket"))
        .isInstanceOf(BadRequestException.class);

    assertThatThrownBy(() -> MinioBucketSuffixValidator.validate("a".repeat(52), "bucket"))
        .isInstanceOf(BadRequestException.class)
        .hasMessageContaining("51");
  }
}
