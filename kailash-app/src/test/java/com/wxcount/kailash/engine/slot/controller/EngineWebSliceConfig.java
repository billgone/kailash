/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.slot.controller;

import com.wxcount.common.json.Jackson;
import com.wxcount.framework.web.GlobalExceptionHandler;
import com.wxcount.kailash.app.web.UnknownFieldRestAdvice;
import com.wxcount.kailash.engine.slot.EngineTestSeedSpec;
import com.wxcount.kailash.engine.slot.EngineTestSlotSpec;
import org.springframework.boot.SpringBootConfiguration;
import org.springframework.boot.jackson.autoconfigure.JsonMapperBuilderCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import tools.jackson.databind.DeserializationFeature;

@SpringBootConfiguration
@Import({GlobalExceptionHandler.class, UnknownFieldRestAdvice.class})
public class EngineWebSliceConfig {

  @Bean
  Jackson engineWebSliceJackson() {
    return new Jackson();
  }

  @Bean
  JsonMapperBuilderCustomizer engineTestSpecSubtypeRegistrar() {
    return builder -> {
      builder.enable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES);
      builder.registerSubtypes(EngineTestSlotSpec.class, EngineTestSeedSpec.class);
    };
  }
}
