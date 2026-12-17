/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.redis;

import com.wxcount.kailash.plugin.redis.driver.RedisPluginProperties;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.context.properties.source.MapConfigurationPropertySource;

import static org.assertj.core.api.Assertions.assertThat;

class RedisPluginPropertiesTest {

  @Test
  void defaults() {
    RedisPluginProperties p = new RedisPluginProperties();
    assertThat(p.getSnapshotMaxBytes()).isEqualTo(536870912L);
  }

  @Test
  void bindsSnapshotMaxBytes() {
    MapConfigurationPropertySource source =
        new MapConfigurationPropertySource(
            Map.of("kailash.plugin.redis.snapshot-max-bytes", "1048576"));
    RedisPluginProperties p =
        new Binder(source).bindOrCreate("kailash.plugin.redis", RedisPluginProperties.class);
    assertThat(p.getSnapshotMaxBytes()).isEqualTo(1048576L);
  }
}
