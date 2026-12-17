/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.config;

import com.wxcount.common.error.SystemErrorCode;
import com.wxcount.common.exception.InternalErrorException;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.Objects;
import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;

public final class MetaTextEncryptor {

  private static final String ENVIRONMENT_KEY = "KAILASH_META_ENCRYPTION_KEY";
  private static final String PREFIX = "v1:";
  private static final int KEY_BYTES = 32;
  private static final int NONCE_BYTES = 12;
  private static final int TAG_BITS = 128;
  private static final SecureRandom SECURE_RANDOM = new SecureRandom();

  @SuppressWarnings("PMD.AvoidUsingVolatile")
  private static volatile MetaTextEncryptor holder;

  private final byte[] key;

  public static MetaTextEncryptor fromEnvironment() {
    return new MetaTextEncryptor(System.getenv(ENVIRONMENT_KEY));
  }

  public MetaTextEncryptor(String encodedKey) {
    if (encodedKey == null || encodedKey.isBlank()) {
      throw new InternalErrorException(
          SystemErrorCode.CONFIGURATION_ERROR,
          ENVIRONMENT_KEY + " is required (Base64-encoded 32 bytes)");
    }
    final byte[] decoded;
    try {
      decoded = Base64.getDecoder().decode(encodedKey);
    } catch (IllegalArgumentException e) {
      throw new InternalErrorException(
          SystemErrorCode.CONFIGURATION_ERROR, ENVIRONMENT_KEY + " must be valid Base64", e);
    }
    if (decoded.length != KEY_BYTES) {
      throw new InternalErrorException(
          SystemErrorCode.CONFIGURATION_ERROR,
          ENVIRONMENT_KEY + " must decode to exactly 32 bytes, got " + decoded.length);
    }
    this.key = decoded;
  }

  public static void install(MetaTextEncryptor encryptor) {
    holder = encryptor;
  }

  public static MetaTextEncryptor encryptor() {
    MetaTextEncryptor installed = holder;
    if (installed == null) {
      throw new InternalErrorException(
          SystemErrorCode.ILLEGAL_STATE,
          "MetaTextEncryptor not installed - engine meta encryption initializer bean missing");
    }
    return installed;
  }

  public String encrypt(String plaintext) {
    Objects.requireNonNull(plaintext, "plaintext");
    try {
      byte[] nonce = new byte[NONCE_BYTES];
      SECURE_RANDOM.nextBytes(nonce);
      Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
      cipher.init(
          Cipher.ENCRYPT_MODE,
          new SecretKeySpec(key, "AES"),
          new GCMParameterSpec(TAG_BITS, nonce));
      byte[] encrypted = cipher.doFinal(plaintext.getBytes(StandardCharsets.UTF_8));
      byte[] envelope = new byte[nonce.length + encrypted.length];
      System.arraycopy(nonce, 0, envelope, 0, nonce.length);
      System.arraycopy(encrypted, 0, envelope, nonce.length, encrypted.length);
      return PREFIX + Base64.getEncoder().encodeToString(envelope);
    } catch (GeneralSecurityException e) {
      throw new InternalErrorException(
          SystemErrorCode.INTERNAL_ERROR, "meta secret encryption failed", e);
    }
  }

  public String decrypt(String ciphertext) {
    Objects.requireNonNull(ciphertext, "ciphertext");
    if (!ciphertext.startsWith(PREFIX)) {
      throw new InternalErrorException(
          SystemErrorCode.ILLEGAL_STATE, "unsupported meta secret ciphertext version");
    }
    final byte[] envelope;
    try {
      envelope = Base64.getDecoder().decode(ciphertext.substring(PREFIX.length()));
    } catch (IllegalArgumentException e) {
      throw new InternalErrorException(
          SystemErrorCode.ILLEGAL_STATE, "malformed meta secret ciphertext", e);
    }
    if (envelope.length < NONCE_BYTES + Short.BYTES) {
      throw new InternalErrorException(
          SystemErrorCode.ILLEGAL_STATE, "malformed meta secret ciphertext");
    }
    try {
      byte[] nonce = new byte[NONCE_BYTES];
      System.arraycopy(envelope, 0, nonce, 0, NONCE_BYTES);
      Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
      cipher.init(
          Cipher.DECRYPT_MODE,
          new SecretKeySpec(key, "AES"),
          new GCMParameterSpec(TAG_BITS, nonce));
      return new String(
          cipher.doFinal(envelope, NONCE_BYTES, envelope.length - NONCE_BYTES),
          StandardCharsets.UTF_8);
    } catch (GeneralSecurityException e) {
      throw new InternalErrorException(
          SystemErrorCode.ILLEGAL_STATE, "meta secret authentication failed", e);
    }
  }
}
