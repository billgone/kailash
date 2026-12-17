/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.config;

import com.fasterxml.jackson.annotation.JsonTypeName;
import com.wxcount.kailash.sdk.spi.SpecModule;
import java.net.URL;
import java.security.CodeSource;
import java.util.List;
import java.util.ServiceLoader;
import java.util.Set;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

class SpecModuleSelfDescriptionTest {

  private static final Set<String> FIRST_PARTY =
      Set.of(
          "postgresql",
          "elasticsearch",
          "redis",
          "redis-pinned",
          "redis-ns",
          "hatchet",
          "minio",
          "mysql",
          "chrome",
          "demo",
          "rabbitmq");

  @Test
  void allFirstPartyModulesHaveSelfDescription() {
    List<SpecModule> modules =
        ServiceLoader.load(SpecModule.class).stream()
            .map(ServiceLoader.Provider::get)

            .filter(module -> !isFromTestOutput(module.getClass()))
            .toList();
    Set<String> categories =
        modules.stream()
            .map(module -> module.slotSpecType().getAnnotation(JsonTypeName.class).value())
            .collect(Collectors.toSet());
    assertEquals(
        FIRST_PARTY,
        categories,
        "the ServiceLoader-discovered category set must be exactly the 11 first-party ones");

    for (SpecModule module : modules) {
      String name = module.getClass().getSimpleName();
      assertFalse(module.description().isBlank(), name + ".description() is an empty string");
      assertFalse(module.usage().isBlank(), name + ".usage() is an empty string");
    }
  }

  private static boolean isFromTestOutput(Class<?> moduleClass) {
    CodeSource source = moduleClass.getProtectionDomain().getCodeSource();
    URL location = source == null ? null : source.getLocation();
    return location != null && location.getPath().endsWith("/test-classes/");
  }
}
