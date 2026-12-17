/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.config;

import com.wxcount.common.exception.InternalErrorException;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class MetaTextEncryptorTest {

  private static String key() {
    return Base64.getEncoder()
        .encodeToString("0123456789abcdef0123456789abcdef".getBytes(StandardCharsets.US_ASCII));
  }

  private static String otherKey() {
    return Base64.getEncoder()
        .encodeToString("fedcba9876543210fedcba9876543210".getBytes(StandardCharsets.US_ASCII));
  }

  @Test
  void roundTrip_preservesText_andUsesVersionedBase64Envelope() {
    MetaTextEncryptor encryptor = new MetaTextEncryptor(key());
    String encrypted = encryptor.encrypt("password-密码");

    assertThat(encrypted).startsWith("v1:");
    byte[] decoded = Base64.getDecoder().decode(encrypted.substring(3));
    assertThat(decoded).hasSizeGreaterThanOrEqualTo(12 + 16);
    assertThat(encryptor.decrypt(encrypted)).isEqualTo("password-密码");
  }

  @Test
  void samePlaintext_producesDifferentNonceAndCiphertext() {
    MetaTextEncryptor encryptor = new MetaTextEncryptor(key());
    String first = encryptor.encrypt("same-secret");
    String second = encryptor.encrypt("same-secret");

    assertThat(first).isNotEqualTo(second);
    assertThat(java.util.Arrays.copyOf(Base64.getDecoder().decode(first.substring(3)), 12))
        .isNotEqualTo(java.util.Arrays.copyOf(Base64.getDecoder().decode(second.substring(3)), 12));
  }

  @Test
  void wrongKey_failsWithoutPlaintext() {
    String encrypted = new MetaTextEncryptor(key()).encrypt("top-secret-value");

    assertThatThrownBy(() -> new MetaTextEncryptor(otherKey()).decrypt(encrypted))
        .isInstanceOf(InternalErrorException.class)
        .hasMessageNotContaining("top-secret-value")
        .hasMessageNotContaining(encrypted);
  }

  @Test
  void corruptedCiphertext_failsWithoutPlaintext() {
    MetaTextEncryptor encryptor = new MetaTextEncryptor(key());
    byte[] bytes = Base64.getDecoder().decode(encryptor.encrypt("top-secret-value").substring(3));
    bytes[bytes.length - 1] ^= 1;
    String corrupted = "v1:" + Base64.getEncoder().encodeToString(bytes);

    assertThatThrownBy(() -> encryptor.decrypt(corrupted))
        .isInstanceOf(InternalErrorException.class)
        .hasMessageNotContaining("top-secret-value")
        .hasMessageNotContaining(corrupted);
  }

  @Test
  void unknownVersion_andMalformedEnvelope_failFast() {
    MetaTextEncryptor encryptor = new MetaTextEncryptor(key());

    assertThatThrownBy(() -> encryptor.decrypt("v2:AAAA"))
        .isInstanceOf(InternalErrorException.class)
        .hasMessageContaining("unsupported");
    assertThatThrownBy(() -> encryptor.decrypt("v1:not-base64"))
        .isInstanceOf(InternalErrorException.class);
    assertThatThrownBy(() -> encryptor.decrypt("v1:AAAA"))
        .isInstanceOf(InternalErrorException.class);
  }

  @Test
  void missing_invalidBase64_andWrongLengthKey_areRejected() {
    assertThatThrownBy(() -> new MetaTextEncryptor(null))
        .isInstanceOf(InternalErrorException.class);
    assertThatThrownBy(() -> new MetaTextEncryptor("")).isInstanceOf(InternalErrorException.class);
    assertThatThrownBy(() -> new MetaTextEncryptor("not-base64!"))
        .isInstanceOf(InternalErrorException.class);
    assertThatThrownBy(
            () -> new MetaTextEncryptor(Base64.getEncoder().encodeToString(new byte[31])))
        .isInstanceOf(InternalErrorException.class);
    assertThatThrownBy(
            () -> new MetaTextEncryptor(Base64.getEncoder().encodeToString(new byte[33])))
        .isInstanceOf(InternalErrorException.class);
  }
}
