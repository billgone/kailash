/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.agent.config;

import com.wxcount.kailash.plugin.es.driver.EsPluginProperties;
import com.wxcount.kailash.plugin.minio.driver.MinioPluginProperties;
import com.wxcount.kailash.plugin.mysql.driver.MysqlPluginProperties;
import com.wxcount.kailash.plugin.pg.driver.PgPluginProperties;
import com.wxcount.kailash.plugin.rabbitmq.driver.RabbitmqPluginProperties;
import com.wxcount.kailash.sdk.slot.CredentialGroupMembership;
import com.wxcount.kailash.sdk.spi.InstanceCatalog;
import com.wxcount.kailash.sdk.spi.SnapshotStore;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

class AgentDriverConfigurationMembershipTest {

  @Test
  void fiveDriverConstructors_acceptCredentialGroupMembership() {
    AgentDriverConfiguration config = new AgentDriverConfiguration();
    InstanceCatalog catalog = mock(InstanceCatalog.class);
    SnapshotStore snapshots = mock(SnapshotStore.class);
    CredentialGroupMembership membership = mock(CredentialGroupMembership.class);

    assertThat(
            config.pgSlotDriver(
                catalog,
                new PgPluginProperties(),
                membership,
                snapshots,
                new SimpleMeterRegistry()))
        .isNotNull();
    assertThat(config.esSlotDriver(catalog, new EsPluginProperties(), membership, snapshots))
        .isNotNull();
    assertThat(config.mysqlSlotDriver(catalog, new MysqlPluginProperties(), membership, snapshots))
        .isNotNull();
    assertThat(config.minioSlotDriver(catalog, new MinioPluginProperties(), membership, snapshots))
        .isNotNull();
    assertThat(
            config.rabbitmqSlotDriver(
                catalog, new RabbitmqPluginProperties(), membership, snapshots))
        .isNotNull();
  }
}
