/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.es;

import com.wxcount.kailash.plugin.es.driver.EsPluginProperties;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.context.properties.source.MapConfigurationPropertySource;

import static org.assertj.core.api.Assertions.assertThat;

class EsPluginPropertiesTest {

  @Test
  void defaults() {
    EsPluginProperties p = new EsPluginProperties();
    assertThat(p.getMaxCapacity()).isEqualTo(50);
    assertThat(p.getSnapshotMaxBytes()).isEqualTo(536870912L);
  }

  @Test
  void bindsSnapshotMaxBytes() {
    MapConfigurationPropertySource source =
        new MapConfigurationPropertySource(
            Map.of("kailash.plugin.elasticsearch.snapshot-max-bytes", "1048576"));
    EsPluginProperties p =
        new Binder(source).bindOrCreate("kailash.plugin.elasticsearch", EsPluginProperties.class);
    assertThat(p.getSnapshotMaxBytes()).isEqualTo(1048576L);
  }

  @Test
  void bindsMaxCapacity() {
    MapConfigurationPropertySource source =
        new MapConfigurationPropertySource(
            Map.of("kailash.plugin.elasticsearch.max-capacity", "500"));
    EsPluginProperties p =
        new Binder(source).bindOrCreate("kailash.plugin.elasticsearch", EsPluginProperties.class);
    assertThat(p.getMaxCapacity()).isEqualTo(500);
  }
}
