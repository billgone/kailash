/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.mysql.driver;

import com.wxcount.common.exception.InternalErrorException;
import com.wxcount.kailash.plugin.mysql.InMemorySnapshotStore;
import com.wxcount.kailash.sdk.slot.CredentialGroupStore;
import com.wxcount.kailash.sdk.slot.InMemoryCredentialGroupStore;
import com.wxcount.kailash.sdk.spi.InstanceCatalog;
import com.wxcount.kailash.sdk.spi.SnapshotStore;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class MysqlPluginAutoConfigurationTest {

  @Test
  @SuppressWarnings("unchecked")
  void mysqlSlotDriver_missingGroupStore_throws() {
    MysqlPluginAutoConfiguration config = new MysqlPluginAutoConfiguration();
    InstanceCatalog catalog = mock(InstanceCatalog.class);
    ObjectProvider<CredentialGroupStore> groupStoreProvider = mock(ObjectProvider.class);
    when(groupStoreProvider.getIfAvailable()).thenReturn(null);
    ObjectProvider<SnapshotStore> snapshotStoreProvider = mock(ObjectProvider.class);
    when(snapshotStoreProvider.getIfAvailable()).thenReturn(new InMemorySnapshotStore());

    assertThatThrownBy(
            () ->
                config.mysqlSlotDriver(
                    catalog,
                    new MysqlPluginProperties(),
                    groupStoreProvider,
                    snapshotStoreProvider))
        .isInstanceOf(InternalErrorException.class)
        .hasMessageContaining("CredentialGroupStore bean missing");
  }

  @Test
  @SuppressWarnings("unchecked")
  void mysqlSlotDriver_missingSnapshotStore_throws() {
    MysqlPluginAutoConfiguration config = new MysqlPluginAutoConfiguration();
    InstanceCatalog catalog = mock(InstanceCatalog.class);
    ObjectProvider<CredentialGroupStore> groupStoreProvider = mock(ObjectProvider.class);
    when(groupStoreProvider.getIfAvailable()).thenReturn(new InMemoryCredentialGroupStore());
    ObjectProvider<SnapshotStore> snapshotStoreProvider = mock(ObjectProvider.class);
    when(snapshotStoreProvider.getIfAvailable()).thenReturn(null);

    assertThatThrownBy(
            () ->
                config.mysqlSlotDriver(
                    catalog,
                    new MysqlPluginProperties(),
                    groupStoreProvider,
                    snapshotStoreProvider))
        .isInstanceOf(InternalErrorException.class)
        .hasMessageContaining("SnapshotStore bean missing");
  }

  @Test
  @SuppressWarnings("unchecked")
  void mysqlSlotDriver_storesPresent_buildsDriver() {
    MysqlPluginAutoConfiguration config = new MysqlPluginAutoConfiguration();
    InstanceCatalog catalog = mock(InstanceCatalog.class);
    ObjectProvider<CredentialGroupStore> groupStoreProvider = mock(ObjectProvider.class);
    when(groupStoreProvider.getIfAvailable()).thenReturn(new InMemoryCredentialGroupStore());
    ObjectProvider<SnapshotStore> snapshotStoreProvider = mock(ObjectProvider.class);
    when(snapshotStoreProvider.getIfAvailable()).thenReturn(new InMemorySnapshotStore());

    MysqlSlotDriver built =
        config.mysqlSlotDriver(
            catalog, new MysqlPluginProperties(), groupStoreProvider, snapshotStoreProvider);

    assertThat(built).isNotNull();
    assertThat(built.categoryId()).isEqualTo("mysql");
  }
}
