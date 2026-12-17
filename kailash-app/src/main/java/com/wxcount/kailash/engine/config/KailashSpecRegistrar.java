/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.config;

import com.wxcount.common.error.SystemErrorCode;
import com.wxcount.common.exception.InternalErrorException;
import com.wxcount.kailash.sdk.spi.SpecModule;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.SmartInitializingSingleton;
import org.springframework.boot.jackson.autoconfigure.JsonMapperBuilderCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import tools.jackson.databind.DeserializationFeature;

@Configuration
@Slf4j
public class KailashSpecRegistrar {

  @Bean
  JsonMapperBuilderCustomizer kailashSpecSubtypeRegistrar(SpecModuleRegistry specs) {
    return builder -> {
      builder.enable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES);
      for (SpecModule module : specs.data()) {
        builder.registerSubtypes(module.slotSpecType());
        builder.registerSubtypes(module.connectionType());
        if (module.seedSpecType() != null) {
          builder.registerSubtypes(module.seedSpecType());
        }
        if (module.payloadType() != null) {
          builder.registerSubtypes(module.payloadType());
        }
      }
    };
  }

  @Bean
  SmartInitializingSingleton kailashPluginReconciler(SpecModuleRegistry specs) {
    return () -> {

      @SuppressWarnings("PMD.UseConcurrentHashMap")
      Map<String, String> seenByCategory = new HashMap<>();
      for (SpecModule module : specs.data()) {
        String name = SpecModuleRegistry.typeName(module.slotSpecType());
        String previous = seenByCategory.putIfAbsent(name, module.getClass().getName());
        if (previous != null) {

          throw configError(
              "kailash plugin category collision: category ["
                  + name
                  + "] is registered by multiple SpecModules ("
                  + previous
                  + " and "
                  + module.getClass().getName()
                  + ")");
        }
      }
      conflictDetect(Thread.currentThread().getContextClassLoader());

      log.info(
          "[kailash] engine control plane started (driver-free): specModules={}",
          seenByCategory.keySet().stream().sorted().toList());
    };
  }

  static void conflictDetect(ClassLoader classLoader) {
    List<String> conflicts = ClasspathVersionConflictDetector.detect(classLoader);
    if (!conflicts.isEmpty()) {
      throw configError(
          "multiple versions of the same artifact on classpath:\n" + String.join("\n", conflicts));
    }
  }

  private static InternalErrorException configError(String message) {
    return new InternalErrorException(SystemErrorCode.CONFIGURATION_ERROR, message);
  }
}
