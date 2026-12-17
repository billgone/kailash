/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.config;

import com.fasterxml.jackson.annotation.JsonTypeName;
import com.wxcount.common.exception.BadRequestException;
import com.wxcount.common.exception.InternalErrorException;
import com.wxcount.kailash.engine.slot.EngineTestSeedSpec;
import com.wxcount.kailash.engine.slot.EngineTestSlotSpec;
import com.wxcount.kailash.sdk.dto.SeedSpec;
import com.wxcount.kailash.sdk.dto.SlotSpec;
import com.wxcount.kailash.sdk.spi.SpecModule;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.jar.JarEntry;
import java.util.jar.JarOutputStream;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.json.JsonMapper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class KailashSpecRegistrarTest {

  static class UnannotatedSlotSpec extends SlotSpec {
    @Override
    public String category() {
      return "unannotated";
    }

    @Override
    public String resourceName(String slotId) {
      return "unannotated-" + slotId;
    }
  }

  @JsonTypeName("dup-category")
  static class DupSlotSpecA extends SlotSpec {
    @Override
    public String category() {
      return "dup-category";
    }

    @Override
    public String resourceName(String slotId) {
      return "dup-a-" + slotId;
    }
  }

  @JsonTypeName("dup-category")
  static class DupSlotSpecB extends SlotSpec {
    @Override
    public String category() {
      return "dup-category";
    }

    @Override
    public String resourceName(String slotId) {
      return "dup-b-" + slotId;
    }
  }

  private static SpecModule specModuleOf(
      Class<? extends SlotSpec> slotSpecType, Class<? extends SeedSpec> seedSpecType) {
    return new SpecModule() {
      @Override
      public Class<? extends SlotSpec> slotSpecType() {
        return slotSpecType;
      }

      @Override
      public Class<? extends com.wxcount.kailash.sdk.dto.ResourceConnection> connectionType() {
        return com.wxcount.kailash.engine.slot.EngineTestConnection.class;
      }

      @Override
      public java.util.Map<String, String> urlsOf(
          com.wxcount.kailash.sdk.dto.ResourceConnection connection,
          com.wxcount.kailash.sdk.dto.SlotCredentials credentials) {
        return java.util.Map.of();
      }

      @Override
      public Class<? extends SeedSpec> seedSpecType() {
        return seedSpecType;
      }

      @Override
      public String description() {
        return "Test fake module: for KailashSpecRegistrar reconciliation UTs, no real resource semantics.";
      }

      @Override
      public String usage() {
        return "Only for the startup reconciliation (name collision / broken contract) UTs; cannot be acquired.";
      }
    };
  }

  @Test
  @DisplayName(
      "reconciliation: two SpecModules with the same @JsonTypeName -> fail-fast (category collision)")
  void reconcile_categoryCollision_failsFast() {
    new ApplicationContextRunner()
        .withUserConfiguration(KailashSpecRegistrar.class)
        .withBean(
            SpecModuleRegistry.class,
            () ->
                new SpecModuleRegistry(
                    List.of(
                        specModuleOf(DupSlotSpecA.class, null),
                        specModuleOf(DupSlotSpecB.class, null))))
        .run(
            context -> {
              assertThat(context).hasFailed();
              Throwable root = context.getStartupFailure();
              while (root.getCause() != null) {
                root = root.getCause();
              }
              assertThat(root)
                  .isInstanceOf(InternalErrorException.class)
                  .hasMessageContaining("category collision")
                  .hasMessageContaining("dup-category");
            });
  }

  @Test
  @DisplayName("reconciliation: spec class missing @JsonTypeName -> fail-fast")
  void reconcile_missingJsonTypeName_failsFast() {
    new ApplicationContextRunner()
        .withUserConfiguration(KailashSpecRegistrar.class)
        .withBean(
            SpecModuleRegistry.class,
            () -> new SpecModuleRegistry(List.of(specModuleOf(UnannotatedSlotSpec.class, null))))
        .run(
            context -> {
              assertThat(context).hasFailed();
              Throwable root = context.getStartupFailure();
              while (root.getCause() != null) {
                root = root.getCause();
              }
              assertThat(root)
                  .isInstanceOf(BadRequestException.class)
                  .hasMessageContaining("missing @JsonTypeName");
            });
  }

  @Test
  @DisplayName("reconciliation: well-formed registrations -> context starts normally")
  void reconcile_wellFormed_allowed() {
    new ApplicationContextRunner()
        .withUserConfiguration(KailashSpecRegistrar.class)
        .withBean(
            SpecModuleRegistry.class,
            () ->
                new SpecModuleRegistry(
                    List.of(specModuleOf(EngineTestSlotSpec.class, EngineTestSeedSpec.class))))
        .run(
            context ->
                assertThat(context).hasNotFailed().hasSingleBean(KailashSpecRegistrar.class));
  }

  private static Path miniJar(Path dir, String g, String a, String v) throws Exception {
    Path jar = dir.resolve(a + "-" + v + ".jar");
    String props = "groupId=" + g + "\nartifactId=" + a + "\nversion=" + v + "\n";
    try (JarOutputStream out = new JarOutputStream(Files.newOutputStream(jar))) {
      out.putNextEntry(new JarEntry("META-INF/maven/" + g + "/" + a + "/pom.properties"));
      out.write(props.getBytes());
      out.closeEntry();
    }
    return jar;
  }

  @Test
  @DisplayName(
      "conflictDetect: same artifact two versions on classpath -> fail-fast (multiple versions)")
  void conflictDetect_conflictingVersions_failsFast(@TempDir Path tmp) throws Exception {
    URL[] urls = {
      miniJar(tmp, "com.example", "lib-a", "1.0").toUri().toURL(),
      miniJar(tmp, "com.example", "lib-a", "2.0").toUri().toURL(),
    };
    assertThatThrownBy(() -> KailashSpecRegistrar.conflictDetect(new URLClassLoader(urls)))
        .isInstanceOf(InternalErrorException.class)
        .hasMessageContaining("multiple versions of the same artifact")
        .hasMessageContaining("com.example:lib-a");
  }

  @Test
  @DisplayName("conflictDetect: clean classpath -> allowed (no throw)")
  void conflictDetect_cleanClasspath_allowed() {

    assertThatCode(
            () ->
                KailashSpecRegistrar.conflictDetect(Thread.currentThread().getContextClassLoader()))
        .doesNotThrowAnyException();
  }

  @Test
  @DisplayName("strict mapper: unknown spec field fails deserialization (clean fields still fine)")
  void customize_unknownSpecField_failsDeserialization() {
    SpecModuleRegistry registry =
        new SpecModuleRegistry(List.of(specModuleOf(EngineTestSlotSpec.class, null)));
    JsonMapper.Builder builder = JsonMapper.builder();
    new KailashSpecRegistrar().kailashSpecSubtypeRegistrar(registry).customize(builder);
    JsonMapper mapper = builder.build();

    EngineTestSlotSpec clean =
        mapper.readValue(
            "{\"category\":\"engine-test\",\"resourceName\":\"r1\",\"timeoutSeconds\":600,"
                + "\"callerApp\":\"kailash-it\",\"callerRun\":\"registrar-ut\"}",
            EngineTestSlotSpec.class);
    assertThat(clean.resourceName()).isEqualTo("r1");

    assertThatThrownBy(
            () ->
                mapper.readValue(
                    "{\"category\":\"engine-test\",\"resourceName\":\"r1\",\"timeoutSeconds\":600,"
                        + "\"callerApp\":\"kailash-it\",\"callerRun\":\"registrar-ut\","
                        + "\"idempotencyKey\":\"k1\"}",
                    EngineTestSlotSpec.class))
        .isInstanceOf(JacksonException.class);
  }
}
