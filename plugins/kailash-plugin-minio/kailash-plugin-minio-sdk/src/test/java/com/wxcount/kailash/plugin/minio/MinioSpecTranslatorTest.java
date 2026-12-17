/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.minio;

import com.wxcount.common.exception.BadRequestException;
import com.wxcount.kailash.sdk.dto.ShellSpec;
import java.nio.charset.StandardCharsets;
import java.util.List;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class MinioSpecTranslatorTest {

  @Test
  void shellParams_mapFieldByField_suffixValidated() {
    MinioSlotSpec spec = new MinioSlotSpec("it-bucket", new MinioSeedSpec(List.of()));
    ShellSpec shell = MinioSpecTranslator.toShellSpec(spec);
    assertThat(shell.suffix()).isEqualTo("it-bucket");
    assertThat(shell.createSchemaPrivilege()).isNull();
  }

  @Test
  void illegalBucket_rejectedBySpecConstructor_validatorFrontLine() {

    assertThatThrownBy(() -> new MinioSlotSpec("BAD_BUCKET", new MinioSeedSpec(List.of())))
        .isInstanceOf(BadRequestException.class)
        .hasMessageContaining("bucket");
  }

  @Test
  void seedPayload_carriesEntries() {
    var entry =
        new MinioSeedSpec.Entry("k.txt", "v".getBytes(StandardCharsets.UTF_8), "text/plain");
    MinioSlotSpec spec = new MinioSlotSpec("b", new MinioSeedSpec(List.of(entry)));
    MinioSeedPayload payload = MinioSpecTranslator.toSeedPayload(spec);
    assertThat(payload).isNotNull();
    assertThat(payload.entries()).containsExactly(entry);
  }

  @Test
  void seedPayload_emptyEntries_returnsNull() {
    MinioSlotSpec spec = new MinioSlotSpec("b", new MinioSeedSpec(List.of()));
    assertThat(MinioSpecTranslator.toSeedPayload(spec)).isNull();
  }
}
