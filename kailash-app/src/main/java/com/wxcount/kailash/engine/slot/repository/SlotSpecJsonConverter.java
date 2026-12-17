/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.slot.repository;

import com.wxcount.common.error.SystemErrorCode;
import com.wxcount.common.exception.InternalErrorException;
import com.wxcount.kailash.engine.config.KailashMetaJson;
import com.wxcount.kailash.engine.config.MetaTextEncryptor;
import com.wxcount.kailash.sdk.dto.SlotSpec;
import jakarta.persistence.AttributeConverter;
import jakarta.persistence.Converter;
import tools.jackson.core.JacksonException;

@Converter
public class SlotSpecJsonConverter implements AttributeConverter<SlotSpec, String> {

  @Override
  public String convertToDatabaseColumn(SlotSpec spec) {
    return spec == null
        ? null
        : MetaTextEncryptor.encryptor().encrypt(KailashMetaJson.mapper().writeValueAsString(spec));
  }

  @Override
  public SlotSpec convertToEntityAttribute(String ciphertext) {
    if (ciphertext == null) {
      return null;
    }
    String json = MetaTextEncryptor.encryptor().decrypt(ciphertext);
    try {
      return KailashMetaJson.mapper().readValue(json, SlotSpec.class);
    } catch (JacksonException e) {

      throw new InternalErrorException(
          SystemErrorCode.JSON_PARSE_ERROR,
          "corrupt spec json in ka_slot (subtype unregistered?)",
          e);
    }
  }
}
