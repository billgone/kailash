/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.config;

import jakarta.persistence.Converter;

@Converter
public class MetaTextEncryptionConverter
    implements jakarta.persistence.AttributeConverter<String, String> {

  @Override
  public String convertToDatabaseColumn(String plaintext) {
    return plaintext == null ? null : MetaTextEncryptor.encryptor().encrypt(plaintext);
  }

  @Override
  public String convertToEntityAttribute(String ciphertext) {
    return ciphertext == null ? null : MetaTextEncryptor.encryptor().decrypt(ciphertext);
  }
}
