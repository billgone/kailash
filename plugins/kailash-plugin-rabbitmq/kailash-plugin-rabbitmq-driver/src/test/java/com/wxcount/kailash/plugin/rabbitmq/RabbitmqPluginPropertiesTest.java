/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.rabbitmq;

import com.wxcount.kailash.plugin.rabbitmq.driver.RabbitmqPluginProperties;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.context.properties.source.MapConfigurationPropertySource;

import static org.assertj.core.api.Assertions.assertThat;

class RabbitmqPluginPropertiesTest {

  @Test
  void defaults() {
    RabbitmqPluginProperties p = new RabbitmqPluginProperties();
    assertThat(p.getMaxCapacity()).isEqualTo(50);
  }

  @Test
  void bindsMaxCapacity() {
    MapConfigurationPropertySource source =
        new MapConfigurationPropertySource(Map.of("kailash.plugin.rabbitmq.max-capacity", "500"));
    RabbitmqPluginProperties p =
        new Binder(source).bindOrCreate("kailash.plugin.rabbitmq", RabbitmqPluginProperties.class);
    assertThat(p.getMaxCapacity()).isEqualTo(500);
  }
}
