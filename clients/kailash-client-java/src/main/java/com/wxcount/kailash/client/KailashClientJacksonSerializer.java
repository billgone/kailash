/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: MIT
 */
package com.wxcount.kailash.client;

import com.wxcount.common.json.Jackson;
import com.wxcount.common.rest.HttpMessageSerializer;
import com.wxcount.kailash.sdk.spi.SpecModule;
import java.util.Collection;
import java.util.ServiceLoader;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.ObjectMapper;

public final class KailashClientJacksonSerializer implements HttpMessageSerializer {

  public static final KailashClientJacksonSerializer INSTANCE =
      new KailashClientJacksonSerializer();

  private final Jackson jackson;

  private KailashClientJacksonSerializer() {
    this.jackson = new Jackson(buildMapper());
  }

  private static ObjectMapper buildMapper() {
    return buildMapper(
        ServiceLoader.load(SpecModule.class).stream().map(ServiceLoader.Provider::get).toList());
  }

  static ObjectMapper buildMapper(Collection<SpecModule> modules) {

    tools.jackson.databind.json.JsonMapper.Builder builder =
        tools.jackson.databind.json.JsonMapper.builder()
            .disable(DeserializationFeature.FAIL_ON_NULL_FOR_PRIMITIVES)
            .disable(DeserializationFeature.FAIL_ON_INVALID_SUBTYPE);
    for (SpecModule module : modules) {
      if (module.connectionType() != null) {
        builder.registerSubtypes(module.connectionType());
      }
    }
    return builder.build();
  }

  @Override
  public String serialize(Object body) {
    return jackson.str(body);
  }

  @Override
  public <T> T deserialize(String body, Class<T> type) {
    return jackson.from(body, type);
  }

  @Override
  public <T> T deserialize(String body, TypeReference<T> type) {
    return jackson.from(body, type);
  }
}
