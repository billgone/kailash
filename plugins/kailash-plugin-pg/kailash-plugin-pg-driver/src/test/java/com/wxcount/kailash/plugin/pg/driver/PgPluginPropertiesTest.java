/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.pg.driver;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class PgPluginPropertiesTest {

  @Test
  void poolSizeDefaultsToFour() {
    assertThat(new PgPluginProperties().getPoolSize()).isEqualTo(4);
  }

  @Test
  void poolSizeSetterOverrides() {
    PgPluginProperties properties = new PgPluginProperties();
    properties.setPoolSize(16);
    assertThat(properties.getPoolSize()).isEqualTo(16);
  }
}
