/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.agent;

import com.wxcount.kailash.agentcore.contract.ProductVersion;
import java.io.IOException;
import java.io.InputStream;
import java.util.Properties;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class AgentBuildVersionTest {

  @Test
  void buildVersionParses() throws IOException {
    Properties buildInfo = new Properties();
    try (InputStream stream =
        getClass().getClassLoader().getResourceAsStream("META-INF/build-info.properties")) {
      assertThat(stream).as("META-INF/build-info.properties 必须由模块构建生成").isNotNull();
      buildInfo.load(stream);
    }

    assertThat(buildInfo.getProperty("build.version")).isNotBlank();
    assertThat(ProductVersion.parse(buildInfo.getProperty("build.version")).toString())
        .isEqualTo(buildInfo.getProperty("build.version"));
  }
}
