/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.config;

import com.fasterxml.jackson.annotation.JsonTypeName;
import com.wxcount.common.error.SystemErrorCode;
import com.wxcount.common.exception.BadRequestException;
import com.wxcount.kailash.sdk.dto.SlotSpec;
import com.wxcount.kailash.sdk.spi.SpecModule;
import java.util.List;
import java.util.Optional;
import java.util.ServiceLoader;
import org.springframework.stereotype.Component;

@Component
public class SpecModuleRegistry {

  private final List<SpecModule> modules;

  public SpecModuleRegistry() {
    this(ServiceLoader.load(SpecModule.class).stream().map(ServiceLoader.Provider::get).toList());
  }

  public SpecModuleRegistry(List<SpecModule> modules) {
    this.modules = List.copyOf(modules);
  }

  public List<SpecModule> data() {
    return modules;
  }

  public Optional<SpecModule> byCategory(String category) {
    return modules.stream().filter(m -> typeName(m.slotSpecType()).equals(category)).findFirst();
  }

  public static String typeName(Class<? extends SlotSpec> specType) {
    JsonTypeName anno = specType.getAnnotation(JsonTypeName.class);
    if (anno == null || anno.value().isBlank()) {
      throw new BadRequestException(
          SystemErrorCode.INVALID_ARGUMENT,
          "SpecModule spec class is missing @JsonTypeName: " + specType.getName());
    }
    return anno.value();
  }
}
