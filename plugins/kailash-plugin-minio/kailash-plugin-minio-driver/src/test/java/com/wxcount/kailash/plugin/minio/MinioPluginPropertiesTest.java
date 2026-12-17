/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.minio;

import com.wxcount.kailash.plugin.minio.driver.MinioPluginProperties;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.context.properties.source.MapConfigurationPropertySource;

import static org.assertj.core.api.Assertions.assertThat;

class MinioPluginPropertiesTest {

  @Test
  void defaults() {
    MinioPluginProperties p = new MinioPluginProperties();
    assertThat(p.getSnapshotMaxBytes()).isEqualTo(536870912L);
    assertThat(p.getMaxCapacity()).isEqualTo(100);
  }

  @Test
  void bindsSnapshotMaxBytes() {
    MapConfigurationPropertySource source =
        new MapConfigurationPropertySource(
            Map.of("kailash.plugin.minio.snapshot-max-bytes", "1048576"));
    MinioPluginProperties p =
        new Binder(source).bindOrCreate("kailash.plugin.minio", MinioPluginProperties.class);
    assertThat(p.getSnapshotMaxBytes()).isEqualTo(1048576L);
  }

  @Test
  void bindsMaxCapacity() {
    MapConfigurationPropertySource source =
        new MapConfigurationPropertySource(Map.of("kailash.plugin.minio.max-capacity", "500"));
    MinioPluginProperties p =
        new Binder(source).bindOrCreate("kailash.plugin.minio", MinioPluginProperties.class);
    assertThat(p.getMaxCapacity()).isEqualTo(500);
  }
}
