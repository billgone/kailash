/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.slot.repository;

import com.wxcount.common.error.SystemErrorCode;
import com.wxcount.common.exception.InternalErrorException;
import com.wxcount.kailash.engine.config.KailashMetaJson;
import com.wxcount.kailash.sdk.dto.ResourceConnection;
import jakarta.persistence.AttributeConverter;
import jakarta.persistence.Converter;
import tools.jackson.core.JacksonException;

@Converter
public class ResourceConnectionJsonConverter
    implements AttributeConverter<ResourceConnection, String> {

  @Override
  public String convertToDatabaseColumn(ResourceConnection connection) {
    return connection == null ? null : KailashMetaJson.mapper().writeValueAsString(connection);
  }

  @Override
  public ResourceConnection convertToEntityAttribute(String json) {
    if (json == null) {
      return null;
    }
    try {
      return KailashMetaJson.mapper().readValue(json, ResourceConnection.class);
    } catch (JacksonException e) {

      throw new InternalErrorException(
          SystemErrorCode.ILLEGAL_STATE,
          "corrupt connection json in ka_slot (subtype unregistered?): " + json,
          e);
    }
  }
}
