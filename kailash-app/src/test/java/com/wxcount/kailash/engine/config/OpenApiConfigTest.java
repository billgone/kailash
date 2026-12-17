/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.config;

import com.wxcount.kailash.plugin.demo.DemoSeedSpec;
import com.wxcount.kailash.plugin.demo.DemoSlotSpec;
import com.wxcount.kailash.plugin.demo.DemoSpecModule;
import com.wxcount.kailash.sdk.dto.ResourceConnection;
import com.wxcount.kailash.sdk.dto.SeedPayload;
import com.wxcount.kailash.sdk.dto.SeedSpec;
import com.wxcount.kailash.sdk.dto.ShellSpec;
import com.wxcount.kailash.sdk.dto.SlotSpec;
import com.wxcount.kailash.sdk.spi.SpecModule;
import io.swagger.v3.oas.models.OpenAPI;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class OpenApiConfigTest {

  static final class NoAnnotationConnectionSpecModule implements SpecModule {

    public static final class UnnamedConnection extends ResourceConnection {

      public UnnamedConnection() {
        super(null, null, null);
      }

      @Override
      public String category() {
        return "unnamed";
      }
    }

    @Override
    public Class<? extends SlotSpec> slotSpecType() {
      return DemoSlotSpec.class;
    }

    @Override
    public Class<? extends ResourceConnection> connectionType() {
      return UnnamedConnection.class;
    }

    @Override
    public java.util.Map<String, String> urlsOf(
        ResourceConnection connection, com.wxcount.kailash.sdk.dto.SlotCredentials credentials) {
      return java.util.Map.of();
    }

    @Override
    public Class<? extends SeedSpec> seedSpecType() {
      return DemoSeedSpec.class;
    }

    @Override
    public ShellSpec toShellSpec(SlotSpec spec) {
      throw new UnsupportedOperationException();
    }

    @Override
    public SeedPayload toSeedPayload(SlotSpec spec) {
      throw new UnsupportedOperationException();
    }

    @Override
    public String description() {
      return "stub";
    }

    @Override
    public String usage() {
      return "stub";
    }
  }

  @Test
  @DisplayName("sdkInterfaceTagger: paths == null 早退不抛")
  void sdkInterfaceTagger_nullPaths_noop() {
    OpenApiConfig config = new OpenApiConfig();
    OpenAPI openApi = new OpenAPI();

    config.kailashSdkInterfaceTagger().customise(openApi);

    assertThat(openApi.getPaths()).isNull();
  }

  @Test
  @DisplayName("streamResponseTagger: paths == null 早退不抛")
  void streamResponseTagger_nullPaths_noop() {
    OpenApiConfig config = new OpenApiConfig();
    OpenAPI openApi = new OpenAPI();

    config.kailashStreamResponseTagger().customise(openApi);

    assertThat(openApi.getPaths()).isNull();
  }

  @Test
  @DisplayName("specSubtypeSchemaCustomizer: components == null 早退不抛（防御分支）")
  void specSubtypeSchemaCustomizer_nullComponents_earlyReturn() {
    OpenApiConfig config = new OpenApiConfig();
    OpenAPI openApi = new OpenAPI();
    assertThat(openApi.getComponents()).isNull();

    config
        .kailashSpecSubtypeSchemaCustomizer(new SpecModuleRegistry(List.of(new DemoSpecModule())))
        .customise(openApi);

    assertThat(openApi.getComponents()).isNull();
  }

  @Test
  @DisplayName(
      "specSubtypeSchemaCustomizer: components 有而 schemas 为 null → 惰性初始化；基座 schema 缺失时"
          + " applyPolymorphism 早退（base == null）不抛")
  void specSubtypeSchemaCustomizer_nullSchemas_initializesAndSkipsPolymorphism() {
    OpenApiConfig config = new OpenApiConfig();
    OpenAPI openApi = new OpenAPI();
    openApi.setComponents(new io.swagger.v3.oas.models.Components());

    config
        .kailashSpecSubtypeSchemaCustomizer(new SpecModuleRegistry(List.of(new DemoSpecModule())))
        .customise(openApi);

    assertThat(openApi.getComponents().getSchemas()).isNotNull();
    assertThat(openApi.getComponents().getSchemas()).containsKey("DemoSlotSpec");
  }

  @Test
  @DisplayName("connection 子类缺 @JsonTypeName → IAE fail-fast")
  void specSubtypeSchemaCustomizer_missingJsonTypeName_throws() {
    OpenApiConfig config = new OpenApiConfig();
    OpenAPI openApi = new OpenAPI();
    io.swagger.v3.oas.models.Components components = new io.swagger.v3.oas.models.Components();
    components.setSchemas(new java.util.LinkedHashMap<>());
    openApi.setComponents(components);

    assertThatThrownBy(
            () ->
                config
                    .kailashSpecSubtypeSchemaCustomizer(
                        new SpecModuleRegistry(
                            List.of(new DemoSpecModule(), new NoAnnotationConnectionSpecModule())))
                    .customise(openApi))
        .isInstanceOf(com.wxcount.common.exception.InternalErrorException.class)
        .hasMessageContaining("missing @JsonTypeName");
  }
}
