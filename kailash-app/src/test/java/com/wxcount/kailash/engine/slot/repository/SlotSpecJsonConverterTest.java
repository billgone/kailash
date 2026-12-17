/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.slot.repository;

import com.wxcount.common.exception.InternalErrorException;
import com.wxcount.kailash.engine.config.KailashMetaJson;
import com.wxcount.kailash.engine.config.MetaTextEncryptor;
import com.wxcount.kailash.engine.slot.EngineTestSlotSpec;
import com.wxcount.kailash.sdk.dto.SlotSpec;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class SlotSpecJsonConverterTest {

  @BeforeAll
  static void installMapper() {

    KailashMetaJson.install(
        JsonMapper.builder().registerSubtypes(EngineTestSlotSpec.class).build());
    MetaTextEncryptor.install(
        new MetaTextEncryptor(
            java.util.Base64.getEncoder()
                .encodeToString(
                    "0123456789abcdef0123456789abcdef"
                        .getBytes(java.nio.charset.StandardCharsets.US_ASCII))));
  }

  @Test
  void specRoundTripPreservesSubtypeAndFields() {
    SlotSpecJsonConverter converter = new SlotSpecJsonConverter();
    EngineTestSlotSpec spec = new EngineTestSlotSpec("tenant_x", null);
    spec.setTimeoutSeconds(300);
    String json = converter.convertToDatabaseColumn(spec);
    assertThat(json).startsWith("v1:");
    String plaintext = MetaTextEncryptor.encryptor().decrypt(json);
    assertThat(plaintext).contains("\"category\":\"engine-test\"");
    assertThat(json).doesNotContain("tenant_x");
    SlotSpec back = converter.convertToEntityAttribute(json);
    assertThat(back).isInstanceOf(EngineTestSlotSpec.class);
    assertThat(((EngineTestSlotSpec) back).resourceName("ignored")).isEqualTo("tenant_x");
    assertThat(back.timeoutSeconds()).isEqualTo(300);
  }

  @Test
  void nullSpecAndNullJsonBothMapToNull() {
    SlotSpecJsonConverter converter = new SlotSpecJsonConverter();
    assertThat(converter.convertToDatabaseColumn(null)).isNull();
    assertThat(converter.convertToEntityAttribute(null)).isNull();
  }

  @Test
  void corruptJsonFailsFastInsteadOfReturningNull() {
    SlotSpecJsonConverter converter = new SlotSpecJsonConverter();
    String corruptJson = "{\"category\":\"never-registered\"}";
    String encrypted = MetaTextEncryptor.encryptor().encrypt(corruptJson);
    assertThatThrownBy(() -> converter.convertToEntityAttribute(encrypted))
        .isInstanceOf(InternalErrorException.class)
        .hasMessageContaining("corrupt spec json")
        .hasMessageNotContaining(corruptJson)
        .hasMessageNotContaining(encrypted);
  }

  @Test
  void columnReadBackToleratesUnknownKeys() {
    SlotSpecJsonConverter converter = new SlotSpecJsonConverter();
    String legacyShapedJson =
        "{\"category\":\"engine-test\",\"resourceName\":\"tenant_x\",\"timeoutSeconds\":300,"
            + "\"callerApp\":\"kailash-it\",\"callerRun\":\"legacy\",\"empty\":false,"
            + "\"idempotencyKey\":\"stray\"}";
    String encrypted = MetaTextEncryptor.encryptor().encrypt(legacyShapedJson);
    SlotSpec back = converter.convertToEntityAttribute(encrypted);
    assertThat(back).isInstanceOf(EngineTestSlotSpec.class);
    assertThat(((EngineTestSlotSpec) back).resourceName("ignored")).isEqualTo("tenant_x");
    assertThat(back.timeoutSeconds()).isEqualTo(300);
  }
}
