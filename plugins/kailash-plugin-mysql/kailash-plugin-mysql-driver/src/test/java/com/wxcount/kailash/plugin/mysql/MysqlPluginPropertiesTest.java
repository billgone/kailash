/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.mysql;

import com.wxcount.kailash.plugin.mysql.driver.MysqlPluginProperties;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.context.properties.source.MapConfigurationPropertySource;

import static org.assertj.core.api.Assertions.assertThat;

class MysqlPluginPropertiesTest {

  @Test
  void defaults() {
    MysqlPluginProperties p = new MysqlPluginProperties();
    assertThat(p.getSnapshotMaxBytes()).isEqualTo(536870912L);
    assertThat(p.getMaxCapacity()).isEqualTo(50);

    assertThat(p.getDumpBinary()).isEqualTo("mysqldump");
  }

  @Test
  void bindsDumpBinary() {
    MapConfigurationPropertySource source =
        new MapConfigurationPropertySource(
            Map.of(
                "kailash.plugin.mysql.dump-binary", "/opt/tools/mysql-client/9.7.2/bin/mysqldump"));
    MysqlPluginProperties p =
        new Binder(source).bindOrCreate("kailash.plugin.mysql", MysqlPluginProperties.class);
    assertThat(p.getDumpBinary()).isEqualTo("/opt/tools/mysql-client/9.7.2/bin/mysqldump");
  }

  @Test
  void bindsMaxCapacity() {
    MapConfigurationPropertySource source =
        new MapConfigurationPropertySource(Map.of("kailash.plugin.mysql.max-capacity", "500"));
    MysqlPluginProperties p =
        new Binder(source).bindOrCreate("kailash.plugin.mysql", MysqlPluginProperties.class);
    assertThat(p.getMaxCapacity()).isEqualTo(500);
  }
}
