/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.chrome;

import com.wxcount.kailash.plugin.chrome.driver.ChromePluginProperties;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.context.properties.source.MapConfigurationPropertySource;

import static org.assertj.core.api.Assertions.assertThat;

class ChromePluginPropertiesTest {

  @Test
  void defaults() {
    ChromePluginProperties p = new ChromePluginProperties();
    assertThat(p.getPublicBaseUrl()).isEqualTo("http://localhost:18080");
    assertThat(p.getTunnelHost()).isEqualTo("kailash-tunnel");
    assertThat(p.getMaxCapacity()).isEqualTo(50);
  }

  @Test
  void bindsMaxCapacity() {
    MapConfigurationPropertySource source =
        new MapConfigurationPropertySource(Map.of("kailash.plugin.chrome.max-capacity", "500"));
    ChromePluginProperties p =
        new Binder(source).bindOrCreate("kailash.plugin.chrome", ChromePluginProperties.class);
    assertThat(p.getMaxCapacity()).isEqualTo(500);
  }
}
