/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.mysql.driver;

import com.wxcount.kailash.sdk.dto.InstanceHandle;
import com.wxcount.kailash.sdk.dto.SlotCredentials;
import com.zaxxer.hikari.HikariConfig;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;

class MysqlConnectionRegistryTest {

  private static final String INSTANCE_NAME = "ut-mysql-conn";

  @Test
  void probeJdbcTemplate_singleConnectionPoolParams() {
    InstanceHandle handle = handle(INSTANCE_NAME);
    HikariConfig config = MysqlConnectionRegistry.probePoolConfig(handle);

    assertThat(config.getMaximumPoolSize()).isEqualTo(1);
    assertThat(config.getMinimumIdle()).isEqualTo(0);
    assertThat(config.getIdleTimeout()).isEqualTo(60_000L);
    assertThat(config.getPoolName()).isEqualTo("mysql-" + INSTANCE_NAME + "-probe");

    assertThat(config.getJdbcUrl()).isEqualTo(handle.endpoint());
    assertThat(config.getUsername()).isEqualTo("root");
    assertThat(config.getConnectionTimeout()).isEqualTo(5_000L);
    assertThat(config.getDataSourceProperties())
        .containsEntry("connectTimeout", "5000")
        .containsEntry("socketTimeout", "10000");
  }

  @Test
  void probeAndAdminPools_differOnlyInSize() {
    InstanceHandle handle = handle(INSTANCE_NAME);
    HikariConfig probe = MysqlConnectionRegistry.probePoolConfig(handle);
    HikariConfig admin = MysqlConnectionRegistry.adminPoolConfig(handle);

    assertThat(probe.getMaximumPoolSize()).isEqualTo(1);
    assertThat(admin.getMaximumPoolSize()).isEqualTo(4);

    assertThat(probe.getJdbcUrl()).isEqualTo(admin.getJdbcUrl());
    assertThat(probe.getUsername()).isEqualTo(admin.getUsername());
    assertThat(probe.getConnectionTimeout()).isEqualTo(admin.getConnectionTimeout());
    assertThat(probe.getIdleTimeout()).isEqualTo(admin.getIdleTimeout());
    assertThat(probe.getMinimumIdle()).isEqualTo(admin.getMinimumIdle());
    assertThat(probe.getDataSourceProperties()).isEqualTo(admin.getDataSourceProperties());
  }

  @Test
  void constructor_nullJdbcFactory_throwsNpeNamingJdbcFactory() {
    assertThatThrownBy(() -> new MysqlConnectionRegistry(null, null))
        .isInstanceOf(NullPointerException.class)
        .hasMessage("jdbcFactory");
  }

  @Test
  void constructor_nullProbeJdbcFactory_throwsNpeNamingProbeJdbcFactory() {
    assertThatThrownBy(() -> new MysqlConnectionRegistry(h -> mock(JdbcTemplate.class), null))
        .isInstanceOf(NullPointerException.class)
        .hasMessage("probeJdbcFactory");
  }

  private static InstanceHandle handle(String name) {
    return new InstanceHandle(
        name,
        "mysql",
        "8.4",
        "jdbc:mysql://ut:3306/",
        null,
        new SlotCredentials("root", "rootpass", null),
        Map.of());
  }
}
