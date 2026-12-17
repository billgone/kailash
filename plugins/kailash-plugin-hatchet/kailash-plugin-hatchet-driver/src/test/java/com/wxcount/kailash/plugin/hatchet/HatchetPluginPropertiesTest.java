/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.hatchet;

import com.wxcount.kailash.plugin.hatchet.driver.HatchetPluginProperties;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.context.properties.source.MapConfigurationPropertySource;

import static org.assertj.core.api.Assertions.assertThat;

class HatchetPluginPropertiesTest {

  @Test
  void defaults() {
    HatchetPluginProperties p = new HatchetPluginProperties();
    assertThat(p.getMaxCapacity()).isEqualTo(20);
  }

  @Test
  void bindsMaxCapacity() {
    MapConfigurationPropertySource source =
        new MapConfigurationPropertySource(Map.of("kailash.plugin.hatchet.max-capacity", "500"));
    HatchetPluginProperties p =
        new Binder(source).bindOrCreate("kailash.plugin.hatchet", HatchetPluginProperties.class);
    assertThat(p.getMaxCapacity()).isEqualTo(500);
  }
}
