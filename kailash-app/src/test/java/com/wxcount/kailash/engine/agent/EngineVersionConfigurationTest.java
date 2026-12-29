/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.agent;

import com.wxcount.kailash.agentcore.contract.ProductVersion;
import java.io.IOException;
import java.util.Properties;
import org.junit.jupiter.api.Test;
import org.springframework.boot.info.BuildProperties;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.core.io.ClassPathResource;
import org.springframework.core.io.support.PropertiesLoaderUtils;

import static org.assertj.core.api.Assertions.assertThat;

class EngineVersionConfigurationTest {

  @Test
  void realBuildVersionParses() throws IOException {
    Properties buildInfo =
        PropertiesLoaderUtils.loadProperties(
            new ClassPathResource("META-INF/build-info.properties"));

    assertThat(buildInfo.getProperty("build.version")).isNotBlank();
    assertThat(ProductVersion.parse(buildInfo.getProperty("build.version"))).isNotNull();
  }

  @Test
  void contextExposesEngineVersion() {
    new ApplicationContextRunner()
        .withUserConfiguration(EngineVersionConfiguration.class)
        .withBean(BuildProperties.class, () -> buildProperties("1.2.3"))
        .run(
            context -> {
              assertThat(context).hasNotFailed();
              assertThat(context.getBeansOfType(ProductVersion.class))
                  .hasSize(1)
                  .containsValue(new ProductVersion(1, 2, 3));
            });
  }

  @Test
  void unparseableVersionFailsStartup() {
    new ApplicationContextRunner()
        .withUserConfiguration(EngineVersionConfiguration.class)
        .withBean(BuildProperties.class, () -> buildProperties("0.12.0-rc1"))
        .run(
            context -> {
              assertThat(context).hasFailed();
              assertThat(rootCauseOf(context.getStartupFailure()))
                  .hasMessageContaining("0.12.0-rc1");
            });
  }

  private static BuildProperties buildProperties(String version) {
    Properties properties = new Properties();
    properties.setProperty("version", version);
    return new BuildProperties(properties);
  }

  private static Throwable rootCauseOf(Throwable failure) {
    Throwable root = failure;
    while (root.getCause() != null) {
      root = root.getCause();
    }
    return root;
  }
}
