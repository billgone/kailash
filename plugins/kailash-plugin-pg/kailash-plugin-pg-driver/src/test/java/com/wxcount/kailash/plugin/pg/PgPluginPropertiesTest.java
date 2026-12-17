/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.pg;

import com.wxcount.kailash.plugin.pg.driver.PgPluginProperties;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.context.properties.source.MapConfigurationPropertySource;

import static org.assertj.core.api.Assertions.assertThat;

class PgPluginPropertiesTest {

  @Test
  void defaults() {
    PgPluginProperties p = new PgPluginProperties();
    assertThat(p.getExtensions()).containsExactly("ltree", "pg_trgm");
    assertThat(p.getMaxCapacity()).isEqualTo(50);
    assertThat(p.getDumpBinary()).isEqualTo("pg_dump");
  }

  @Test
  void bindsMaxCapacity() {
    MapConfigurationPropertySource source =
        new MapConfigurationPropertySource(Map.of("kailash.plugin.pg.max-capacity", "500"));
    PgPluginProperties p =
        new Binder(source).bindOrCreate("kailash.plugin.pg", PgPluginProperties.class);
    assertThat(p.getMaxCapacity()).isEqualTo(500);
  }

  @Test
  void bindsDumpBinary() {
    MapConfigurationPropertySource source =
        new MapConfigurationPropertySource(
            Map.of("kailash.plugin.pg.dump-binary", "/opt/pg-client-18/bin/pg_dump"));
    PgPluginProperties p =
        new Binder(source).bindOrCreate("kailash.plugin.pg", PgPluginProperties.class);
    assertThat(p.getDumpBinary()).isEqualTo("/opt/pg-client-18/bin/pg_dump");
  }
}
