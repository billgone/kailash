/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.pg.driver;

import com.wxcount.common.exception.InternalErrorException;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PgPluginPropertiesTest {

  @Test
  void poolSizeDefaultsToEight() {
    assertThat(new PgPluginProperties().getPoolSize()).isEqualTo(8);
  }

  @Test
  void poolSizeBelowThreeFailsStartupValidation() {
    PgPluginProperties properties = new PgPluginProperties();
    properties.setPoolSize(2);
    assertThatThrownBy(properties::validate)
        .isInstanceOf(InternalErrorException.class)
        .hasMessageContaining("pool-size must be >= 3");
  }

  @Test
  void workerPoolSizeDefaultsToEightAndSetterOverrides() {
    PgPluginProperties properties = new PgPluginProperties();
    assertThat(properties.getWorkerPoolSize()).isEqualTo(8);
    properties.setWorkerPoolSize(6);
    assertThat(properties.getWorkerPoolSize()).isEqualTo(6);
  }

  @Test
  void nonPositiveWorkerPoolSizeFailsStartupValidation() {
    PgPluginProperties properties = new PgPluginProperties();
    properties.setWorkerPoolSize(0);
    assertThatThrownBy(properties::validate)
        .isInstanceOf(InternalErrorException.class)
        .hasMessageContaining("worker-pool-size must be > 0");
  }

  @Test
  void poolSizeSetterOverrides() {
    PgPluginProperties properties = new PgPluginProperties();
    properties.setPoolSize(16);
    assertThat(properties.getPoolSize()).isEqualTo(16);
  }
}
