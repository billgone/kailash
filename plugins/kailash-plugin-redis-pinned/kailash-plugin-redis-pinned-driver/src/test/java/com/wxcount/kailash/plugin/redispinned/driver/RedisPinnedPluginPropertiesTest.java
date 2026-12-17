/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.redispinned.driver;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class RedisPinnedPluginPropertiesTest {

  @Test
  void defaults() {
    RedisPinnedPluginProperties properties = new RedisPinnedPluginProperties();
    assertThat(properties.getSnapshotMaxBytes()).isEqualTo(512L * 1024 * 1024);
  }

  @Test
  void setters() {
    RedisPinnedPluginProperties properties = new RedisPinnedPluginProperties();
    properties.setSnapshotMaxBytes(1024L);
    assertThat(properties.getSnapshotMaxBytes()).isEqualTo(1024L);
  }
}
