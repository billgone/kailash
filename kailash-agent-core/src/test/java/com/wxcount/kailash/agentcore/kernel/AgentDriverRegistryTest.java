/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.agentcore.kernel;

import com.fasterxml.jackson.annotation.JsonTypeName;
import com.wxcount.common.exception.BadRequestException;
import com.wxcount.common.exception.InternalErrorException;
import com.wxcount.kailash.sdk.driver.SlotDriver;
import com.wxcount.kailash.sdk.dto.ResourceConnection;
import com.wxcount.kailash.sdk.dto.SlotSpec;
import com.wxcount.kailash.sdk.spi.SpecModule;
import java.util.List;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class AgentDriverRegistryTest {

  @Test
  void driverLookupByCategory() {
    SlotDriver pg = driver("postgresql");
    SlotDriver redis = driver("redis");
    AgentDriverRegistry registry = new AgentDriverRegistry(List.of(pg, redis));

    assertThat(registry.tryGet("postgresql")).contains(pg);
    assertThat(registry.tryGet("nosuchcat")).isEmpty();
    assertThat(registry.all()).containsExactlyInAnyOrder(pg, redis);
    assertThat(registry.categories()).containsExactlyInAnyOrder("postgresql", "redis");
  }

  @Test
  void categoryCollisionFailsFast() {
    SlotDriver first = driver("postgresql");
    SlotDriver second = driver("postgresql");

    assertThatThrownBy(() -> new AgentDriverRegistry(List.of(first, second)))
        .isInstanceOf(InternalErrorException.class)
        .hasMessageContaining("category collision")
        .hasMessageContaining("postgresql");
  }

  @Test
  void specModuleLookupByDiscriminatorName() {
    SpecModule module = new AnnotatedSpecModule();
    AgentSpecModules modules = new AgentSpecModules(List.of(module));

    assertThat(modules.byCategory("annotated")).contains(module);
    assertThat(modules.byCategory("nosuch")).isEmpty();
    assertThat(modules.data()).containsExactly(module);
  }

  @Test
  void specTypeWithoutAnnotationRejected() {
    assertThatThrownBy(() -> AgentSpecModules.typeName(PlainSpec.class))
        .isInstanceOf(BadRequestException.class)
        .hasMessageContaining("missing @JsonTypeName");
  }

  @Test
  void serviceLoaderConstructorDiscoversClasspathModules() {

    AgentSpecModules modules = new AgentSpecModules();

    assertThat(modules.data()).isNotNull();
  }

  private static SlotDriver driver(String categoryId) {
    SlotDriver driver = mock(SlotDriver.class);
    when(driver.categoryId()).thenReturn(categoryId);
    return driver;
  }

  @JsonTypeName("annotated")
  static class AnnotatedSpec extends SlotSpec {

    @Override
    public String category() {
      return "annotated";
    }

    @Override
    public String resourceName(String slotId) {
      return "kg-annotated-" + slotId;
    }
  }

  static class AnnotatedSpecModule implements SpecModule {

    @Override
    public Class<? extends SlotSpec> slotSpecType() {
      return AnnotatedSpec.class;
    }

    @Override
    public Class<? extends ResourceConnection> connectionType() {
      return AnnotatedConnection.class;
    }

    @Override
    public java.util.Map<String, String> urlsOf(
        ResourceConnection connection, com.wxcount.kailash.sdk.dto.SlotCredentials credentials) {
      return java.util.Map.of();
    }

    @Override
    public String description() {
      return "annotated test category";
    }

    @Override
    public String usage() {
      return "test";
    }
  }

  @JsonTypeName("annotated")
  static class AnnotatedConnection extends ResourceConnection {

    @Override
    public String category() {
      return "annotated";
    }
  }

  static class PlainSpec extends SlotSpec {

    @Override
    public String category() {
      return "plain";
    }

    @Override
    public String resourceName(String slotId) {
      return "kg-plain-" + slotId;
    }
  }
}
