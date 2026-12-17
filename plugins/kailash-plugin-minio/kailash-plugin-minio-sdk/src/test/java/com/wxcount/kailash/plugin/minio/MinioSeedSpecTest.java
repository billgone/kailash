/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.minio;

import com.wxcount.common.exception.BadRequestException;
import java.util.List;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class MinioSeedSpecTest {

  @Test
  void category_isMinio() {
    assertThat(new MinioSeedSpec(List.of()).category()).isEqualTo("minio");
  }

  @Test
  void nullEntries_normalizeToEmpty() {
    MinioSeedSpec spec = new MinioSeedSpec(null);
    assertThat(spec.entries()).isEmpty();
    assertThat(spec.isEmpty()).isTrue();
  }

  @Test
  void nonEmptyEntries_isEmptyFalse() {
    MinioSeedSpec spec =
        new MinioSeedSpec(List.of(new MinioSeedSpec.Entry("a.txt", "hi".getBytes(), null)));
    assertThat(spec.entries()).hasSize(1);
    assertThat(spec.isEmpty()).isFalse();
    assertThat(spec.seedEntryCount()).isEqualTo(1);
  }

  @Test
  void entry_nullObjectKey_throws() {
    assertThatThrownBy(() -> new MinioSeedSpec.Entry(null, "x".getBytes(), null))
        .isInstanceOf(BadRequestException.class)
        .hasMessageContaining("objectKey must not be empty");
  }

  @Test
  void entry_emptyObjectKey_throws() {
    assertThatThrownBy(() -> new MinioSeedSpec.Entry("", "x".getBytes(), null))
        .isInstanceOf(BadRequestException.class)
        .hasMessageContaining("objectKey must not be empty");
  }

  @Test
  void entry_nullContent_throws() {
    assertThatThrownBy(() -> new MinioSeedSpec.Entry("a.txt", null, null))
        .isInstanceOf(BadRequestException.class)
        .hasMessageContaining("content must not be null");
  }

  @Test
  void entry_nullContentType_allowed() {

    MinioSeedSpec.Entry entry = new MinioSeedSpec.Entry("a.txt", "x".getBytes(), null);
    assertThat(entry.contentType()).isNull();
    assertThat(entry.objectKey()).isEqualTo("a.txt");
  }
}
