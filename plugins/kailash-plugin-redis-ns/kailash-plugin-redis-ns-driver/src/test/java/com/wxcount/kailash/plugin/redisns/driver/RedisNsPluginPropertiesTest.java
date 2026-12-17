/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.redisns.driver;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class RedisNsPluginPropertiesTest {

  @Test
  void defaults() {
    RedisNsPluginProperties properties = new RedisNsPluginProperties();
    assertThat(properties.getSnapshotMaxBytes()).isEqualTo(512L * 1024 * 1024);
    assertThat(properties.getMaxCapacity()).isEqualTo(100);
  }

  @Test
  void setters() {
    RedisNsPluginProperties properties = new RedisNsPluginProperties();
    properties.setSnapshotMaxBytes(1024L);
    properties.setMaxCapacity(16);
    assertThat(properties.getSnapshotMaxBytes()).isEqualTo(1024L);
    assertThat(properties.getMaxCapacity()).isEqualTo(16);
  }
}
