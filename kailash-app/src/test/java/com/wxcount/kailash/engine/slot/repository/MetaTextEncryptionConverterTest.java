/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.slot.repository;

import com.wxcount.kailash.engine.agent.repository.OperationEntity;
import com.wxcount.kailash.engine.config.MetaTextEncryptionConverter;
import com.wxcount.kailash.engine.config.MetaTextEncryptor;
import jakarta.persistence.Column;
import jakarta.persistence.Convert;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class MetaTextEncryptionConverterTest {

  @BeforeEach
  void installEncryptor() {
    MetaTextEncryptor.install(
        new MetaTextEncryptor(
            Base64.getEncoder()
                .encodeToString(
                    "0123456789abcdef0123456789abcdef".getBytes(StandardCharsets.US_ASCII))));
  }

  @Test
  void convertsText_andPreservesNull() {
    MetaTextEncryptionConverter converter = new MetaTextEncryptionConverter();
    String encrypted = converter.convertToDatabaseColumn("service-visible-secret");
    assertThat(encrypted).startsWith("v1:").doesNotContain("service-visible-secret");
    assertThat(converter.convertToEntityAttribute(encrypted)).isEqualTo("service-visible-secret");
    assertThat(converter.convertToDatabaseColumn(null)).isNull();
    assertThat(converter.convertToEntityAttribute(null)).isNull();
  }

  @Test
  void allSixSensitiveFieldsUseConverter_butUsernameDoesNot() throws Exception {
    assertConverter(SlotEntity.class, "credentialsPassword");
    assertConverter(SlotEntity.class, "credentialsToken");
    assertConverter(OperationEntity.class, "payload");
    assertConverter(OperationEntity.class, "result");
    assertConverter(CredentialGroupEntity.class, "password");
    assertThat(
            SlotEntity.class.getDeclaredField("credentialsUsername").getAnnotation(Convert.class))
        .isNull();
    assertThat(
            CredentialGroupEntity.class.getDeclaredField("username").getAnnotation(Convert.class))
        .isNull();
  }

  @Test
  void columnDefinitionsAllowEncryptionExpansion() throws Exception {
    assertColumnDefinition(SlotEntity.class, "credentialsPassword", "varchar(1536)");
    assertColumnDefinition(SlotEntity.class, "credentialsToken", "varchar(6144)");
    assertColumnDefinition(SlotEntity.class, "spec", "longtext");
    assertColumnDefinition(OperationEntity.class, "payload", "longtext");
    assertColumnDefinition(OperationEntity.class, "result", "longtext");
    assertColumnDefinition(CredentialGroupEntity.class, "password", "varchar(1536)");
  }

  private static void assertColumnDefinition(Class<?> type, String fieldName, String expected)
      throws Exception {
    Column column = type.getDeclaredField(fieldName).getAnnotation(Column.class);
    assertThat(column).as("%s.%s column", type.getSimpleName(), fieldName).isNotNull();
    assertThat(column.columnDefinition()).isEqualTo(expected);
  }

  private static void assertConverter(Class<?> type, String fieldName) throws Exception {
    Convert convert = type.getDeclaredField(fieldName).getAnnotation(Convert.class);
    assertThat(convert).as("%s.%s converter", type.getSimpleName(), fieldName).isNotNull();
    assertThat(convert.converter()).isEqualTo(MetaTextEncryptionConverter.class);
  }
}
